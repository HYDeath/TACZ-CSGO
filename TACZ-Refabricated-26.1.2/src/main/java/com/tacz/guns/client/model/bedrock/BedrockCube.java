package com.tacz.guns.client.model.bedrock;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

public interface BedrockCube {
    void compile(PoseStack.Pose pose, VertexConsumer consumer, int light, int overlay, float red, float green, float blue, float alpha);

    /**
     * 只读访问构成本立方体的六个面。两个实现（{@code BedrockCubeBox} 与
     * {@code BedrockCubePerFace}）都持有同构的 {@code BedrockPolygon[6]}，仅 UV 来源不同，
     * 几何顶点算法一致。瞄具掩码的逐 cube 尺寸过滤需要读取顶点几何，因此放在接口上，
     * 不用 {@code instanceof} 区分实现（默认枪包的目镜 cube 全是 {@code BedrockCubePerFace}）。
     */
    BedrockPolygon[] getPolygons();
}
