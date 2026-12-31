package com.tacz.guns.compat.iris;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.renderpearl.util.TextureViewAndSampler;
import com.tacz.guns.GunMod;
import com.tacz.guns.config.client.RenderConfig;
import net.minecraft.client.renderer.texture.AbstractTexture;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL20C;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 开着光影时，在镜片的位置把瞄具「挖空」——给重写过着色器部分的 Iris（1.12.3 实测）用。
 *
 * <p>更早的 Iris 走 {@code IrisShaderCreatorMixin} 和 {@link IrisScopeMaskState} 那条路，它们挂的方法在新 Iris 里
 * 已经没有了，两条路不会同时生效。</p>
 *
 * <p>新 Iris 的每个程序都按名字取本次绘制绑定的贴图，OpenGL 和 Vulkan 是同一套代码。所以这里只加两张贴图，
 * 不加 uniform：没有绑定时给它一张 1×1 的白图，着色器看到大小是 1 就什么都不做。</p>
 * <ul>
 *   <li>{@link #MASK}：目镜掩码。瞄具的专用管线都会绑它，绑了就要裁。</li>
 *   <li>{@link #KEEP_INSIDE}：只有准星和镜内文字会绑它。绑了是「只留镜内」，没绑是「只留镜外」。</li>
 * </ul>
 */
public final class IrisScopeMaskShader {
    static final String MASK = "tacz_ScopeMaskSampler";
    static final String KEEP_INSIDE = "tacz_ScopeKeepInsideSampler";
    /** OpenGL 规定每个着色器至少能用这么多张贴图，苹果电脑就是这个数。 */
    private static final int MIN_TEXTURE_UNITS = 16;
    private static final Pattern MAIN = Pattern.compile("\\bvoid\\s+main\\s*\\(\\s*(?:void\\s*)?\\)\\s*\\{");
    private static final Pattern SAMPLER = Pattern.compile("\\buniform\\s+(?:\\w+\\s+)*?[iu]?sampler\\w+\\s+([^;]+);");
    private static final Pattern NAME = Pattern.compile("(\\w+)\\s*(?:\\[\\s*(\\d+)\\s*])?");

    private static final String DECLARATIONS = """

            uniform sampler2D tacz_ScopeMaskSampler;
            uniform sampler2D tacz_ScopeKeepInsideSampler;
            """;
    /** 判断镜内镜外的算法和 {@code scope_body.fsh}、{@code IrisShaderCreatorMixin} 里的一样，包括开镜时从中间张开的过渡。 */
    private static final String BRANCH = """

                if (textureSize(tacz_ScopeMaskSampler, 0).x > 1) {
                    vec2 tacz_size = vec2(textureSize(tacz_ScopeMaskSampler, 0));
                    vec2 tacz_uv = gl_FragCoord.xy / tacz_size;
                    vec2 tacz_mask = texture(tacz_ScopeMaskSampler, tacz_uv).rg;
                    bool tacz_inside = tacz_mask.r > 0.5;
                    if (tacz_inside && tacz_mask.g < 0.999) {
                        float tacz_covered = 0.0;
                        for (int tacz_r = 1; tacz_r <= 3; tacz_r++) {
                            for (int tacz_i = 0; tacz_i < 8; tacz_i++) {
                                float tacz_a = 6.2831853 * float(tacz_i) / 8.0;
                                vec2 tacz_off = vec2(cos(tacz_a), sin(tacz_a)) * (0.055 * float(tacz_r) / 3.0);
                                tacz_off.x *= tacz_size.y / tacz_size.x;
                                tacz_covered += texture(tacz_ScopeMaskSampler, tacz_uv + tacz_off).r > 0.5 ? 1.0 : 0.0;
                            }
                        }
                        tacz_inside = tacz_covered / 24.0 >= 1.0 - tacz_mask.g;
                    }
                    if (tacz_inside != (textureSize(tacz_ScopeKeepInsideSampler, 0).x > 1)) {
                        discard;
                    }
                }
            """;

    /** 每个原因只说一次，不刷屏。 */
    private static final Set<String> WARNED = new HashSet<>();
    private static volatile boolean clipsSomewhere;
    @Nullable
    private static Handles handles;
    private static boolean handlesResolved;

    private IrisScopeMaskShader() {
    }

    /**
     * 给手部程序的片元着色器加上挖洞的代码，别的程序原样返回。
     *
     * @param sources Iris 的「阶段 → 源码」表；不改传进来的这张表
     */
    public static <K> Map<K, String> patch(String program, Map<K, String> sources) {
        if (!isHandProgram(program) || IrisScopeMaskState.injectionPolicy() == RenderConfig.IrisScopeMaskInjection.OFF) {
            return sources;
        }
        for (Map.Entry<K, String> entry : sources.entrySet()) {
            if (!(entry.getKey() instanceof Enum<?> stage) || !"FRAGMENT".equals(stage.name())) {
                continue;
            }
            Handles iris = handles();
            if (iris == null) {
                return sources;
            }
            int used = countSamplers(entry.getValue());
            if (used + 2 > textureUnits(iris)) {
                warnOnce("units " + program, "[TACZ Scope] Iris program {} already uses {} textures, so there is no room for the "
                        + "scope mask; scopes stay solid inside with this shader pack.", program, used);
                return sources;
            }
            String patched = inject(entry.getValue());
            if (patched == null) {
                warnOnce("main " + program, "[TACZ Scope] Found no main() in the Iris program {}; scopes stay solid inside with it.", program);
                return sources;
            }
            Map<K, String> result = new HashMap<>(sources);
            result.put(entry.getKey(), patched);
            if (!clipsSomewhere) {
                GunMod.LOGGER.info("[TACZ Scope] Iris hand programs now cut out the lens (first: {}).", program);
            }
            clipsSomewhere = true;
            return result;
        }
        return sources;
    }

    /**
     * 告诉 Iris 那两张贴图从哪里来。没有加过代码的程序里没有这两个名字，Iris 会忽略。
     *
     * @param shader   Iris 的 {@code ExtendedShader}
     * @param samplers 它某一遍的 {@code ProgramSamplers}
     * @param bound    本次绘制绑定的「名字 → 贴图」表
     */
    public static void bind(Object shader, Object samplers, Supplier<Map<String, Object>> bound) {
        Handles iris = handles();
        if (iris == null) {
            return;
        }
        try {
            Object pipeline = iris.parent.get(shader);
            AbstractTexture white = (AbstractTexture) iris.whitePixel.invoke(pipeline);
            iris.add(samplers, MASK, bound, "ScopeMaskSampler", white);
            iris.add(samplers, KEEP_INSIDE, bound, "ScopeMaskMode2Sampler", white);
        } catch (ReflectiveOperationException e) {
            // 代码已经加进去了、贴图却给不了：不能装作没事，否则 Iris 会拿枪的贴图当掩码。
            throw new IllegalStateException("could not hand the scope mask to Iris", e);
        }
    }

    /** 老 Iris 那条路加过代码时也来报一声，见 {@link #warnIfNothingClips}。 */
    public static void noteClips() {
        clipsSomewhere = true;
    }

    /** 开着光影、掩码也画了，却没有一个程序会挖洞：多半是 Iris 又改了内部结构。以前这种情况一声不响，镜片全黑。 */
    public static void warnIfNothingClips() {
        if (!clipsSomewhere && WARNED.isEmpty() && IrisCompat.isUsingRenderPack() // 说过更具体的原因就不再说
                && IrisScopeMaskState.injectionPolicy() != RenderConfig.IrisScopeMaskInjection.OFF) {
            warnOnce("nothing", "[TACZ Scope] A shader pack is on, but no Iris hand program cuts out the lens. "
                    + "Scopes will look solid inside. Reload the shader pack if you just changed IrisScopeMaskInjection; "
                    + "otherwise this Iris version is built differently inside.");
        }
    }

    static boolean isHandProgram(@Nullable String program) {
        return program != null && program.toLowerCase(Locale.ROOT).contains("hand");
    }

    /** @return 加好的源码；找不到 {@code main} 时是 {@code null} */
    @Nullable
    static String inject(String source) {
        Matcher main = MAIN.matcher(source);
        if (!main.find()) {
            return null;
        }
        return source.substring(0, main.start()) + DECLARATIONS + source.substring(main.start(), main.end())
                + BRANCH + source.substring(main.end());
    }

    /** 真正用到的贴图数。只声明、不使用的不占位置。 */
    static int countSamplers(String source) {
        int count = 0;
        Matcher declared = SAMPLER.matcher(source);
        while (declared.find()) {
            for (String one : declared.group(1).split(",")) { // 一行可以声明好几张
                Matcher name = NAME.matcher(one);
                if (!name.find()) {
                    continue;
                }
                Matcher uses = Pattern.compile("\\b" + name.group(1) + "\\b").matcher(source);
                if (uses.find() && uses.find()) {
                    count += name.group(2) == null ? 1 : Integer.parseInt(name.group(2));
                }
            }
        }
        return count;
    }

    /**
     * 绑了贴图，而且还能用。窗口大小一变，掩码会在这一帧画到一半时重建，手里那张就已经关掉了；
     * Iris 见到关掉的贴图会抛异常，整个游戏退出。这一帧当作没绑，镜片少挖一帧，下一帧就好。
     */
    static boolean usable(@Nullable Object bound) {
        return bound instanceof TextureViewAndSampler t && !t.view().isClosed() && !t.view().texture().isClosed();
    }

    private static int textureUnits(Handles iris) {
        try {
            if (!(Boolean) iris.isOpenGL.invoke(null)) {
                return Integer.MAX_VALUE; // Vulkan 下 Iris 把贴图放进一个大数组，没有这个限制
            }
        } catch (ReflectiveOperationException e) {
            return MIN_TEXTURE_UNITS;
        }
        // 不在渲染线程上没有 OpenGL 环境，问一句就会让整个游戏退出。
        return RenderSystem.isOnRenderThread() ? GL11C.glGetInteger(GL20C.GL_MAX_TEXTURE_IMAGE_UNITS) : MIN_TEXTURE_UNITS;
    }

    private static synchronized void warnOnce(String key, String message, Object... arguments) {
        if (WARNED.add(key)) {
            GunMod.LOGGER.warn(message, arguments);
        }
    }

    @Nullable
    private static synchronized Handles handles() {
        if (!handlesResolved) {
            handlesResolved = true;
            try {
                handles = new Handles();
            } catch (ReflectiveOperationException | LinkageError e) {
                GunMod.LOGGER.warn("[TACZ Scope] This Iris version is built differently inside; scopes will look solid inside "
                        + "with a shader pack on.", e);
            }
        }
        return handles;
    }

    /** 用到的 Iris 内部成员。少一个就整条路不用，不会只装一半。 */
    private static final class Handles {
        private final Field parent;
        private final Method whitePixel;
        private final Method isOpenGL;
        private final Method addSampler;
        private final Constructor<?> binding;
        private final Object nearest;

        private Handles() throws ReflectiveOperationException {
            Class<?> texture = Class.forName("net.irisshaders.iris.gl.sampler.SamplerHolder$TextureBinding");
            parent = Class.forName("net.irisshaders.iris.pipeline.programs.ExtendedShader").getDeclaredField("parent");
            parent.setAccessible(true);
            whitePixel = parent.getType().getMethod("getWhitePixel");
            isOpenGL = Class.forName("net.irisshaders.iris.pipeline.GraphicsBackend").getMethod("isOpenGL");
            addSampler = Class.forName("net.irisshaders.iris.samplers.ProgramSamplers")
                    .getMethod("addDrawTextureSampler", texture, boolean.class, String[].class);
            binding = texture.getConstructor(Object.class, Supplier.class, Supplier.class, Supplier.class);
            nearest = Class.forName("net.irisshaders.iris.gl.sampler.GlSampler").getField("NEAREST").get(null);
        }

        private void add(Object samplers, String name, Supplier<Map<String, Object>> bound, String from, AbstractTexture white)
                throws ReflectiveOperationException {
            Supplier<GpuTextureView> view = () -> usable(bound.get().get(from)) ? ((TextureViewAndSampler) bound.get().get(from)).view() : white.getTextureView();
            Supplier<GpuSampler> sampler = () -> usable(bound.get().get(from)) ? ((TextureViewAndSampler) bound.get().get(from)).sampler() : null;
            Supplier<Object> fallback = () -> nearest;
            addSampler.invoke(samplers, binding.newInstance("tacz/" + from, view, fallback, sampler), false, new String[]{name});
        }
    }
}
