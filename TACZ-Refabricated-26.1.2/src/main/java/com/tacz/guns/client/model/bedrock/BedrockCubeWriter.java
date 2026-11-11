package com.tacz.guns.client.model.bedrock;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;


/**
 * 立方体顶点写出（第一人称/世界里枪械、配件、持枪人物都走这里，性能剖析里的头号 TACZ 热点）。
 *
 * <p>旧写法每个多边形 new 一个 {@link Vector3f}、每个顶点 new 一个 {@code Vector4f}，
 * 一把枪一帧就是几万个短命对象。这里把矩阵元素读到局部变量，用与 JOML
 * {@code Vector4f.mul(Matrix4f)} / {@code Vector3f.mul(Matrix3f)} 完全相同的 fma 顺序计算，
 * 结果逐位一致，只是不再分配对象。</p>
 */
final class BedrockCubeWriter {
    private static final float INV_16 = 1.0F / 16.0F;

    private BedrockCubeWriter() {
    }

    /** 与 JOML 内部使用的同一个 fma，保证和 Vector4f.mul / Vector3f.mul 逐位一致。 */
    private static float fma(float a, float b, float c) {
        return org.joml.Math.fma(a, b, c);
    }

    static void write(BedrockPolygon[] polygons, PoseStack.Pose pose, VertexConsumer consumer,
                      int light, int overlay, float red, float green, float blue, float alpha) {
        Matrix4f m = pose.pose();
        Matrix3f n = pose.normal();
        final float m00 = m.m00(), m01 = m.m01(), m02 = m.m02();
        final float m10 = m.m10(), m11 = m.m11(), m12 = m.m12();
        final float m20 = m.m20(), m21 = m.m21(), m22 = m.m22();
        final float m30 = m.m30(), m31 = m.m31(), m32 = m.m32();
        final float n00 = n.m00(), n01 = n.m01(), n02 = n.m02();
        final float n10 = n.m10(), n11 = n.m11(), n12 = n.m12();
        final float n20 = n.m20(), n21 = n.m21(), n22 = n.m22();

        for (BedrockPolygon polygon : polygons) {
            Vector3f pn = polygon.normal;
            final float px = pn.x(), py = pn.y(), pz = pn.z();
            final float nx = fma(n00, px, fma(n10, py, n20 * pz));
            final float ny = fma(n01, px, fma(n11, py, n21 * pz));
            final float nz = fma(n02, px, fma(n12, py, n22 * pz));

            for (BedrockVertex vertex : polygon.vertices) {
                Vector3f pos = vertex.pos;
                // x / 16 与 x * 0.0625 对 float 完全等价（2 的幂），省掉除法
                final float x = pos.x() * INV_16;
                final float y = pos.y() * INV_16;
                final float z = pos.z() * INV_16;
                final float tx = fma(m00, x, fma(m10, y, fma(m20, z, m30)));
                final float ty = fma(m01, x, fma(m11, y, fma(m21, z, m31)));
                final float tz = fma(m02, x, fma(m12, y, fma(m22, z, m32)));
                consumer.addVertex(tx, ty, tz)
                        .setColor(red, green, blue, alpha)
                        .setUv(vertex.u, vertex.v)
                        .setOverlay(overlay)
                        .setLight(light)
                        .setNormal(nx, ny, nz);
            }
        }
    }
}
