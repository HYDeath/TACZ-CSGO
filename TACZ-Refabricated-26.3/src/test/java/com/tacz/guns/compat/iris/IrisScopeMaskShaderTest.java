package com.tacz.guns.compat.iris;

import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.renderpearl.util.TextureViewAndSampler;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IrisScopeMaskShaderTest {
    private enum Stage {VERTEX, FRAGMENT}

    private static final String SHADER = "#version 330 core\nuniform sampler2D gtexture;\nuniform sampler2D unused;\nout vec4 color;\n"
            + "float half_of(float a) { return a / 2.0; }\nvoid main() {\ncolor = texture(gtexture, vec2(half_of(1.0)));\n}\n";

    @Test
    void addsOnlyTheHoleAndKeepsTheRest() {
        String patched = IrisScopeMaskShader.inject(SHADER);
        int main = patched.indexOf("void main()");
        assertTrue(patched.indexOf("uniform sampler2D " + IrisScopeMaskShader.MASK) < main);
        assertTrue(patched.indexOf("uniform sampler2D " + IrisScopeMaskShader.KEEP_INSIDE) < main);
        assertTrue(patched.startsWith("#version 330 core\n"));
        assertTrue(patched.indexOf("discard") > main && patched.indexOf("discard") < patched.indexOf("color = "));
        int declarations = patched.indexOf("\nuniform sampler2D " + IrisScopeMaskShader.MASK);
        int body = patched.indexOf("{", main) + 1;
        String without = patched.substring(0, declarations) + patched.substring(main, body) + patched.substring(patched.indexOf("\ncolor = "));
        assertEquals(SHADER, without);
        assertEquals(count(SHADER, '{') + count(patched.substring(body, patched.indexOf("\ncolor = ")), '{'), count(patched, '{'));
        assertEquals(count(patched, '{'), count(patched, '}'));
    }

    @Test
    void findsMainInEveryForm() {
        assertTrue(IrisScopeMaskShader.inject("void main(void)\n{\n}").contains("discard"));
        assertTrue(IrisScopeMaskShader.inject("void  main ( ) {}").contains("discard"));
        assertNull(IrisScopeMaskShader.inject("void main();"));
        assertNull(IrisScopeMaskShader.inject("void mainly() {}"));
    }

    @Test
    void countsOnlyTexturesThatAreUsed() {
        assertEquals(1, IrisScopeMaskShader.countSamplers(SHADER));
        assertEquals(3, IrisScopeMaskShader.countSamplers(IrisScopeMaskShader.inject(SHADER)));
        assertEquals(5, IrisScopeMaskShader.countSamplers("uniform highp isampler2D a; uniform sampler2DShadow b[4]; f(a); f(b[0]);"));
        assertEquals(6, IrisScopeMaskShader.countSamplers("uniform sampler2D a, b [2],\n c, unused; uniform sampler3D d, e; f(a, b, c, d, e);"));
    }

    @Test
    void leavesWorldProgramsAndUnknownIrisAlone() {
        Map<Stage, String> sources = Map.of(Stage.FRAGMENT, SHADER);
        assertSame(sources, IrisScopeMaskShader.patch("terrain_cutout", sources));
        assertSame(sources, IrisScopeMaskShader.patch("hand_cutout", sources)); // 测试里没有 Iris
        assertTrue(IrisScopeMaskShader.isHandProgram("hand_cutout"));
        assertTrue(IrisScopeMaskShader.isHandProgram("hand_water_diffuse"));
        assertFalse(IrisScopeMaskShader.isHandProgram("entities_cutout"));
        assertFalse(IrisScopeMaskShader.isHandProgram(null));
    }

    /** 窗口大小一变，掩码会在一帧中间重建；拿着关掉的那张去画，Iris 会让游戏退出。 */
    @Test
    void aClosedMaskCountsAsNone() {
        assertTrue(IrisScopeMaskShader.usable(mask(false, false)));
        assertFalse(IrisScopeMaskShader.usable(mask(true, false)));
        assertFalse(IrisScopeMaskShader.usable(mask(false, true)));
        assertFalse(IrisScopeMaskShader.usable(null));
        assertFalse(IrisScopeMaskShader.usable("not a texture"));
    }

    private static TextureViewAndSampler mask(boolean viewClosed, boolean textureClosed) {
        GpuTexture texture = fake(GpuTexture.class, Map.of("isClosed", textureClosed));
        return new TextureViewAndSampler(fake(GpuTextureView.class, Map.of("isClosed", viewClosed, "texture", texture)), null);
    }

    private static <T> T fake(Class<T> type, Map<String, Object> answers) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (self, method, arguments) -> answers.get(method.getName())));
    }

    private static long count(String text, char c) {
        return text.chars().filter(x -> x == c).count();
    }
}
