package com.tacz.guns.client.model.bedrock;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.spongepowered.asm.mixin.transformer.meta.MixinMerged;

import java.lang.invoke.MethodHandles;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 写出的字节在 CubeWriteVerifierTest 里比；这里只看什么时候直接写内存，以及写完后缓冲的状态。 */
class BedrockCubeWriterTest {
    private static final int FACE = 23;

    @Test
    void writesDirectlyOnlyIntoPlainEntityQuads() {
        try (ByteBufferBuilder memory = new ByteBufferBuilder(4096)) {
            BufferBuilder entity = builder(memory, PrimitiveTopology.QUADS, DefaultVertexFormat.ENTITY);
            assertTrue(BedrockCubeWriter.canWriteDirect(entity, new float[6 * FACE]), "the fast path is not used at all");
            assertFalse(BedrockCubeWriter.canWriteDirect(entity, new float[0]));
            assertFalse(BedrockCubeWriter.canWriteDirect(entity, new float[6 * FACE + 7]), "would write outside the reserved memory");
            assertFalse(BedrockCubeWriter.canWriteDirect(builder(memory, PrimitiveTopology.LINES, DefaultVertexFormat.ENTITY), new float[FACE]));
            assertFalse(BedrockCubeWriter.canWriteDirect(builder(memory, PrimitiveTopology.QUADS, DefaultVertexFormat.BLOCK), new float[FACE]));
            entity.vertices = 0xFFFFFF - 4;
            assertTrue(BedrockCubeWriter.canWriteDirect(entity, new float[FACE]));
            entity.vertices++;
            assertFalse(BedrockCubeWriter.canWriteDirect(entity, new float[FACE]), "over the vertex limit");
        }
    }

    @Test
    void leavesTheBuilderAtTheLastVertex() {
        try (ByteBufferBuilder memory = new ByteBufferBuilder(4096)) {
            BufferBuilder entity = builder(memory, PrimitiveTopology.QUADS, DefaultVertexFormat.ENTITY);
            BedrockCubeWriter.write(new float[2 * FACE], new PoseStack().last(), entity, 0, 0, 1, 1, 1, 1);
            long last = entity.vertexPointer;
            assertEquals(8, entity.vertices);
            entity.addVertex(0, 0, 0, -1, 0, 0, 0, 0, 0, 1, 0);
            assertEquals(last + 36, entity.vertexPointer);
        }
    }

    /** 数据坏了要报错，而且不能碰到申请的内存外面。 */
    @Test
    void damagedMeshThrows() {
        try (ByteBufferBuilder memory = new ByteBufferBuilder(4096)) {
            BufferBuilder entity = builder(memory, PrimitiveTopology.QUADS, DefaultVertexFormat.ENTITY);
            assertThrows(ArrayIndexOutOfBoundsException.class, () -> BedrockCubeWriter.write(new float[FACE + 7], new PoseStack().last(), entity, 0, 0, 1, 1, 1, 1));
        }
    }

    /** 别的模组改过顶点缓冲时要认得出来：加了方法、改了方法，或者只加了接口。 */
    @Test
    void recognisesABufferChangedByAnotherMod() throws Exception {
        assertNull(BedrockCubeWriter.changedBy(BufferBuilder.class));
        assertEquals("other.mod.BufferBuilderMixin", BedrockCubeWriter.changedBy(classWithMergedMethod("other.mod.BufferBuilderMixin")));
        assertNull(BedrockCubeWriter.changedBy(classWithMergedMethod("net.irisshaders.iris.mixin.vertices.MixinBufferBuilder")));
        assertEquals(Runnable.class.getName(), BedrockCubeWriter.changedBy(WithInterface.class));
    }

    /** 第一次使用前的自检：正常时通过，两种写法差一点点就不通过。 */
    @Test
    void theSelfCheckNoticesADifference() {
        assertTrue(BedrockCubeWriter.isTrusted());
        float[] good = new float[2 * FACE], bad = new float[2 * FACE];
        for (int i = 0; i < good.length; i++) {
            good[i] = bad[i] = i * 0.01F;
        }
        assertTrue(BedrockCubeWriter.writesTheSame(good, good));
        bad[FACE + 5] += 0.001F;
        assertFalse(BedrockCubeWriter.writesTheSame(bad, good));
        assertFalse(BedrockCubeWriter.writesTheSame(new float[FACE], good));
    }

    /** mixin 的标记不能写在源码里，只能在字节码里加，和 mixin 自己做的一样。 */
    private static Class<?> classWithMergedMethod(String mixin) throws IllegalAccessException {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V21, Opcodes.ACC_ABSTRACT, "com/tacz/guns/client/model/bedrock/Injected" + mixin.length(), null, "java/lang/Object", null);
        MethodVisitor method = writer.visitMethod(Opcodes.ACC_ABSTRACT, "handler", "()V", null, null);
        AnnotationVisitor merged = method.visitAnnotation(Type.getDescriptor(MixinMerged.class), true);
        merged.visit("mixin", mixin);
        merged.visit("priority", 1000);
        merged.visitEnd();
        method.visitEnd();
        writer.visitEnd();
        return MethodHandles.lookup().defineClass(writer.toByteArray());
    }

    private abstract static class WithInterface implements VertexConsumer, Runnable {
    }

    private static BufferBuilder builder(ByteBufferBuilder memory, PrimitiveTopology topology, VertexFormat format) {
        return new BufferBuilder(memory, topology, format);
    }
}
