package com.tacz.guns.mixin.client.iris;

import net.fabricmc.loader.api.FabricLoader;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Set;

/** Applies TACZ Iris-internal mixins only when Iris is actually loaded. */
public final class IrisCompatMixinPlugin implements IMixinConfigPlugin {
    private static final Logger LOGGER = LoggerFactory.getLogger("tacz");
    private static final String IRIS_PROGRAM = "/net/irisshaders/iris/pipeline/programs/ExtendedShader.class";
    private static boolean loggedDecision;

    @Override
    public void onLoad(String mixinPackage) {
        LOGGER.info("[TACZ Scope] Iris compat mixin config loaded: package={}, irisLoaded={}",
                mixinPackage, FabricLoader.getInstance().isModLoaded("iris"));
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        boolean apply = FabricLoader.getInstance().isModLoaded("iris");
        if (!loggedDecision) {
            loggedDecision = true;
            LOGGER.info("[TACZ Scope] Iris compat mixin decision: apply={}, firstMixin={}, firstTarget={}",
                    apply, mixinClassName, targetClassName);
        }
        if (apply && mixinClassName.endsWith(".IrisWorldShaderMixin")) {
            // 不能在这里加载 Iris 的类，只读它的文件。
            try (InputStream file = getClass().getResourceAsStream(IRIS_PROGRAM)) {
                return file != null && hasBothHooks(file);
            } catch (IOException e) {
                return false;
            }
        }
        return apply;
    }

    /**
     * {@link IrisWorldShaderMixin} 要挂的两处调用和要读的字段是不是都在。老 Iris 都没有。
     *
     * <p>必须两处都在才装：只加了代码、没绑贴图的话，Iris 会拿枪自己的贴图当掩码，把枪裁得乱七八糟，还不报错。</p>
     */
    static boolean hasBothHooks(InputStream irisProgram) throws IOException {
        ClassNode type = new ClassNode();
        new ClassReader(irisProgram).accept(type, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        boolean patches = false;
        boolean finishes = false;
        for (MethodNode method : type.methods) {
            if (!"<init>".equals(method.name)) {
                continue;
            }
            for (AbstractInsnNode instruction : method.instructions) {
                if (instruction instanceof MethodInsnNode call) {
                    String target = call.owner + "." + call.name + call.desc;
                    patches |= target.equals("net/irisshaders/iris/pipeline/transform/WorldShaderTransformer.patchMatrices(Ljava/util/Map;Z)Ljava/util/Map;");
                    finishes |= target.equals("net/irisshaders/iris/samplers/ProgramSamplers.finish()V");
                }
            }
        }
        return patches && finishes && type.fields.stream().anyMatch(field -> field.name.equals("drawResources") && field.desc.equals("Ljava/util/Map;"));
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
    }

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }
}
