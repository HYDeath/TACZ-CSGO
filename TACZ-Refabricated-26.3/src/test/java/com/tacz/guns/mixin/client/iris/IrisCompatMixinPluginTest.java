package com.tacz.guns.mixin.client.iris;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.io.ByteArrayInputStream;
import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IrisCompatMixinPluginTest {
    @Test
    void needsBothCallsAndTheField() throws IOException {
        assertTrue(fits(true, true, true));
        assertFalse(fits(true, false, true)); // 只会加代码、不会绑贴图：枪会被裁坏
        assertFalse(fits(false, true, true));
        assertFalse(fits(true, true, false));
        assertFalse(fits(false, false, false)); // 老 Iris
    }

    private static boolean fits(boolean patches, boolean finishes, boolean field) throws IOException {
        ClassWriter type = new ClassWriter(0);
        type.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "Program", null, "java/lang/Object", null);
        if (field) {
            type.visitField(Opcodes.ACC_PRIVATE, "drawResources", "Ljava/util/Map;", null, null).visitEnd();
        }
        MethodVisitor code = type.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        code.visitCode();
        if (patches) {
            code.visitMethodInsn(Opcodes.INVOKESTATIC, "net/irisshaders/iris/pipeline/transform/WorldShaderTransformer", "patchMatrices",
                    "(Ljava/util/Map;Z)Ljava/util/Map;", false);
        }
        if (finishes) {
            code.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "net/irisshaders/iris/samplers/ProgramSamplers", "finish", "()V", false);
        }
        code.visitInsn(Opcodes.RETURN);
        code.visitMaxs(3, 1);
        code.visitEnd();
        type.visitEnd();
        return IrisCompatMixinPlugin.hasBothHooks(new ByteArrayInputStream(type.toByteArray()));
    }
}
