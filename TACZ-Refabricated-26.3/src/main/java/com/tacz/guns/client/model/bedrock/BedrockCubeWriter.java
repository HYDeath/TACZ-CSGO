package com.tacz.guns.client.model.bedrock;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.tacz.guns.GunMod;
import com.tacz.guns.client.render.FastPaths;
import com.tacz.guns.client.renderer.snapshot.CubeWriteVerifier;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.system.MemoryUtil;
import org.spongepowered.asm.mixin.transformer.meta.MixinMerged;

import java.lang.reflect.Method;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.Set;

/**
 * 立方体顶点写出（第一人称 / 世界里的枪械、配件都走这里，性能剖析里的头号 TACZ 热点）。
 *
 * <p>和旧写法写出的字节相同，省在三处：立方体先摊平成一个数组，写的时候不产生对象；颜色每个立方体
 * 只算一次；目标是普通的实体顶点缓冲时直接写内存（{@link #writeDirect}），否则用 {@link VertexConsumer}
 * 一次写完整个顶点的方法。</p>
 */
final class BedrockCubeWriter {
    /** 每个顶点：x、y、z（已除以 16）、u、v。 */
    private static final int VERTEX = 5;
    /** 每个面：法线 3 个数，加 4 个顶点。 */
    private static final int FACE = 3 + 4 * VERTEX;

    /** 实体格式一个顶点的字节数；排列见 {@link #writeDirect}。 */
    private static final int ENTITY_BYTES = 36;
    /** {@code BufferBuilder} 自己的上限。 */
    private static final int MAX_VERTICES = 0xFFFFFF;
    private static final boolean LITTLE_ENDIAN = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN;
    /**
     * 读过字节码、确认和直接写不冲突的改动（Sodium 0.9.4、Iris 1.12.3，都是 26.3 版）。Sodium 只加了自己的整块写入，做法和
     * {@link #writeDirect} 一样。Iris 每处都先看格式有没有换成它的宽格式，换了以后 {@link #canWriteDirect} 就不成立。
     */
    private static final Set<String> KNOWN = Set.of(
            "net.caffeinemc.mods.sodium.mixin.core.render.immediate.consumer.BufferBuilderMixin",
            "net.caffeinemc.mods.sodium.mixin.features.render.immediate.buffer_builder.intrinsics.BufferBuilderMixin",
            "net.caffeinemc.mods.sodium.api.vertex.buffer.VertexBufferWriter",
            "net.caffeinemc.mods.sodium.client.render.vertex.buffer.BufferBuilderExtension",
            "net.irisshaders.iris.mixin.vertices.MixinBufferBuilder",
            "net.irisshaders.iris.vertices.BlockSensitiveBufferBuilder");
    /** 自检用的两个面，数字随便取，各不相同就行。 */
    private static final float[] SAMPLE = new float[2 * FACE];

    static {
        for (int i = 0; i < SAMPLE.length; i++) {
            SAMPLE[i] = 0.37F - 0.029F * i;
        }
    }

    private static Boolean trusted;

    private BedrockCubeWriter() {
    }

    /** 四个点完全重合的面画不出任何东西（枪包里没贴图的面都是这样），不放进来。 */
    static float[] flatten(BedrockPolygon[] polygons) {
        float[] mesh = new float[polygons.length * FACE];
        int i = 0;
        for (BedrockPolygon polygon : polygons) {
            if (isSinglePoint(polygon)) {
                continue;
            }
            mesh[i++] = polygon.normal.x();
            mesh[i++] = polygon.normal.y();
            mesh[i++] = polygon.normal.z();
            for (BedrockVertex vertex : polygon.vertices) {
                mesh[i++] = vertex.pos.x() / 16.0F;
                mesh[i++] = vertex.pos.y() / 16.0F;
                mesh[i++] = vertex.pos.z() / 16.0F;
                mesh[i++] = vertex.u;
                mesh[i++] = vertex.v;
            }
        }
        return Arrays.copyOf(mesh, i);
    }

    private static boolean isSinglePoint(BedrockPolygon polygon) {
        Vector3f first = polygon.vertices[0].pos;
        for (BedrockVertex vertex : polygon.vertices) {
            if (vertex.pos.x() != first.x() || vertex.pos.y() != first.y() || vertex.pos.z() != first.z()) {
                return false;
            }
        }
        return true;
    }

    /** 和 {@link VertexConsumer#setColor(float, float, float, float)} 写出的四个字节相同：先截断成整数，再取低 8 位。 */
    static int packColor(float red, float green, float blue, float alpha) {
        return ((int) (alpha * 255.0F) & 255) << 24 | ((int) (red * 255.0F) & 255) << 16
                | ((int) (green * 255.0F) & 255) << 8 | (int) (blue * 255.0F) & 255;
    }

    /** 与 JOML 内部使用的同一个 fma；下面的计算顺序和 Vector4f.mul(Matrix4f)、Vector3f.mul(Matrix3f) 一样，结果逐位相同。 */
    private static float fma(float a, float b, float c) {
        return org.joml.Math.fma(a, b, c);
    }

    static void write(float[] mesh, PoseStack.Pose pose, VertexConsumer consumer,
                      int light, int overlay, float red, float green, float blue, float alpha) {
        final int color = packColor(red, green, blue, alpha);
        final boolean direct = FastPaths.vertices && consumer.getClass() == BufferBuilder.class
                && canWriteDirect((BufferBuilder) consumer, mesh) && isTrusted();
        if (FastPaths.verifyCubes) {
            CubeWriteVerifier.countCube(direct);
        }
        if (direct) {
            writeDirect(mesh, pose, (BufferBuilder) consumer, light, overlay, ARGB.toABGR(color));
        } else {
            writeEach(mesh, pose, consumer, light, overlay, color);
        }
    }

    private static void writeEach(float[] mesh, PoseStack.Pose pose, VertexConsumer consumer, int light, int overlay, int color) {
        Matrix4f m = pose.pose();
        Matrix3f n = pose.normal();
        final float m00 = m.m00(), m01 = m.m01(), m02 = m.m02();
        final float m10 = m.m10(), m11 = m.m11(), m12 = m.m12();
        final float m20 = m.m20(), m21 = m.m21(), m22 = m.m22();
        final float m30 = m.m30(), m31 = m.m31(), m32 = m.m32();
        final float n00 = n.m00(), n01 = n.m01(), n02 = n.m02();
        final float n10 = n.m10(), n11 = n.m11(), n12 = n.m12();
        final float n20 = n.m20(), n21 = n.m21(), n22 = n.m22();

        for (int face = 0; face < mesh.length; face += FACE) {
            final float px = mesh[face], py = mesh[face + 1], pz = mesh[face + 2];
            // 法线只变换这一次，直接写裸值（见 BedrockCubeBox#compile 里关于 setNormal(Pose,…) 的注释）
            final float nx = fma(n00, px, fma(n10, py, n20 * pz));
            final float ny = fma(n01, px, fma(n11, py, n21 * pz));
            final float nz = fma(n02, px, fma(n12, py, n22 * pz));
            for (int i = face + 3; i < face + FACE; i += VERTEX) {
                final float x = mesh[i], y = mesh[i + 1], z = mesh[i + 2];
                consumer.addVertex(
                        fma(m00, x, fma(m10, y, fma(m20, z, m30))),
                        fma(m01, x, fma(m11, y, fma(m21, z, m31))),
                        fma(m02, x, fma(m12, y, fma(m22, z, m32))),
                        color, mesh[i + 3], mesh[i + 4], overlay, light, nx, ny, nz);
            }
        }
    }

    /** 能不能放心直接写。第一次要用时查一次，结果不再变。 */
    static boolean isTrusted() {
        if (trusted == null) {
            String problem = changedBy(BufferBuilder.class);
            if (problem == null && !writesTheSame(SAMPLE, SAMPLE)) {
                problem = "something that makes direct writes differ from addVertex";
            }
            if (problem != null) {
                GunMod.LOGGER.info("BufferBuilder is changed by {}, gun vertices are written through addVertex", problem);
            }
            trusted = problem == null;
        }
        return trusted;
    }

    /**
     * 别的模组用 mixin 改过顶点缓冲时，可能要在写顶点时多做点事，直接写内存会绕过去，所以宁可慢一点走 {@code addVertex}。
     * mixin 加进来的方法都带 {@link MixinMerged}，只加访问器的看接口。{@link #KNOWN} 里的除外。
     *
     * @return 谁改的，或者 null
     */
    static String changedBy(Class<?> buffer) {
        try {
            for (Method method : buffer.getDeclaredMethods()) {
                MixinMerged merged = method.getAnnotation(MixinMerged.class);
                if (merged != null && !KNOWN.contains(merged.mixin())) {
                    return merged.mixin();
                }
            }
            for (Class<?> type : buffer.getInterfaces()) {
                if (type != VertexConsumer.class && !KNOWN.contains(type.getName())) {
                    return type.getName();
                }
            }
            return null;
        } catch (Throwable unreadable) {
            return unreadable.toString();
        }
    }

    /** 当场各写一遍再比：{@link #KNOWN} 里的模组以后换了做法，也能在花屏之前发现。 */
    static boolean writesTheSame(float[] direct, float[] ordinary) {
        try {
            byte[] expected = sample(ordinary, false);
            return expected.length > 0 && Arrays.equals(expected, sample(direct, true));
        } catch (RuntimeException broken) {
            return false;
        }
    }

    /** 两个立方体，前后和中间各夹一个普通顶点；缓冲从很小开始，中途会扩容。 */
    private static byte[] sample(float[] mesh, boolean direct) {
        PoseStack.Pose pose = new PoseStack().last();
        pose.translate(1.0F, 2.0F, 3.0F);
        try (ByteBufferBuilder memory = new ByteBufferBuilder(64)) {
            BufferBuilder builder = new BufferBuilder(memory, PrimitiveTopology.QUADS, DefaultVertexFormat.ENTITY);
            if (!canWriteDirect(builder, mesh)) {
                return new byte[0];
            }
            for (int i = 0; i < 3; i++) {
                builder.addVertex(i, 0.5F, -i, 0x80402010, 0.25F, 0.75F, 655360, 15728880, 0.0F, 1.0F, 0.0F);
                if (i < 2 && direct) {
                    writeDirect(mesh, pose, builder, 15728640, 655360, 0x12345678);
                } else if (i < 2) {
                    writeEach(mesh, pose, builder, 15728640, 655360, ARGB.toABGR(0x12345678));
                }
            }
            try (MeshData data = builder.buildOrThrow()) {
                byte[] bytes = new byte[data.vertexBuffer().remaining()];
                data.vertexBuffer().get(bytes);
                for (int i = ENTITY_BYTES - 1; i < bytes.length; i += ENTITY_BYTES) {
                    bytes[i] = 0; // 填充位，谁都不写
                }
                return bytes;
            }
        }
    }

    /**
     * {@code entityFormat} 为真时，原版 {@code BufferBuilder#addVertex} 自己也按 {@link #writeDirect} 的排列写死。
     * Iris 会把格式换成更宽的，那时它是假，走 {@code addVertex}。数据不是整数个面时也不能直接写，否则会写到申请的内存外面。
     */
    static boolean canWriteDirect(BufferBuilder builder, float[] mesh) {
        return builder.entityFormat && builder.vertexSize == ENTITY_BYTES && LITTLE_ENDIAN
                && builder.primitiveTopology == PrimitiveTopology.QUADS
                && mesh.length != 0 && mesh.length % FACE == 0 && builder.vertices + mesh.length / FACE * 4 <= MAX_VERTICES;
    }

    /**
     * 一次要下整个立方体的内存再写，写完后 {@code builder} 的状态和逐个调用 {@code addVertex} 一样。
     *
     * <p>为什么不逐个调用：{@code addVertex} 是方块和实体共用的。进世界时先建了大量方块，JIT 就只给方块那条分支做内联，
     * 实体这条每个顶点要多出近十次真正的函数调用；是否碰上全看这次启动时的编译顺序，碰上时 21 把枪每帧慢一倍多。</p>
     */
    private static void writeDirect(float[] mesh, PoseStack.Pose pose, BufferBuilder builder, int light, int overlay, int abgr) {
        final int count = mesh.length / FACE * 4;
        builder.ensureBuilding();
        builder.endLastVertex();
        long at = builder.buffer.reserve(count * ENTITY_BYTES);
        builder.vertices += count;
        builder.vertexPointer = at + (long) (count - 1) * ENTITY_BYTES;

        Matrix4f m = pose.pose();
        Matrix3f n = pose.normal();
        final float m00 = m.m00(), m01 = m.m01(), m02 = m.m02();
        final float m10 = m.m10(), m11 = m.m11(), m12 = m.m12();
        final float m20 = m.m20(), m21 = m.m21(), m22 = m.m22();
        final float m30 = m.m30(), m31 = m.m31(), m32 = m.m32();
        final float n00 = n.m00(), n01 = n.m01(), n02 = n.m02();
        final float n10 = n.m10(), n11 = n.m11(), n12 = n.m12();
        final float n20 = n.m20(), n21 = n.m21(), n22 = n.m22();

        for (int face = 0; face < mesh.length; face += FACE) {
            final float px = mesh[face], py = mesh[face + 1], pz = mesh[face + 2];
            final short normalXY = (short) (packNormal(fma(n00, px, fma(n10, py, n20 * pz)))
                    | packNormal(fma(n01, px, fma(n11, py, n21 * pz))) << 8);
            final byte normalZ = (byte) packNormal(fma(n02, px, fma(n12, py, n22 * pz)));
            for (int i = face + 3; i < face + FACE; i += VERTEX) {
                final float x = mesh[i], y = mesh[i + 1], z = mesh[i + 2];
                MemoryUtil.memPutFloat(at, fma(m00, x, fma(m10, y, fma(m20, z, m30))));
                MemoryUtil.memPutFloat(at + 4, fma(m01, x, fma(m11, y, fma(m21, z, m31))));
                MemoryUtil.memPutFloat(at + 8, fma(m02, x, fma(m12, y, fma(m22, z, m32))));
                MemoryUtil.memPutInt(at + 12, abgr);
                MemoryUtil.memPutFloat(at + 16, mesh[i + 3]);
                MemoryUtil.memPutFloat(at + 20, mesh[i + 4]);
                MemoryUtil.memPutInt(at + 24, overlay);
                MemoryUtil.memPutInt(at + 28, light);
                MemoryUtil.memPutShort(at + 32, normalXY);
                MemoryUtil.memPutByte(at + 34, normalZ);
                at += ENTITY_BYTES; // 最后 1 个字节是填充位，原版也不写
            }
        }
    }

    /** 和 {@code BufferBuilder#normalIntValue} 相同。 */
    private static int packNormal(float value) {
        return (int) (Mth.clamp(value, -1.0F, 1.0F) * 127.0F) & 255;
    }
}
