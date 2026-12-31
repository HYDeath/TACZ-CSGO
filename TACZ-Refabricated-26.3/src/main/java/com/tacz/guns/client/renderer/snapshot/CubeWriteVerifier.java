package com.tacz.guns.client.renderer.snapshot;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.tacz.guns.GunMod;
import com.tacz.guns.client.render.FastPaths;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * 查错用（{@code -Dtacz.verifycubes=1}）：同一份几何用旧做法和新做法各做一遍，逐字节比对；零件矩阵也逐个比。
 *
 * <p>允许的差别只有一种：旧写法多写的、四个顶点落在同一点的面。每个顶点最后 1 个字节是填充位，
 * 游戏自己从不写它，内容是随机的，所以不比。</p>
 */
public final class CubeWriteVerifier {
    private static final int PADDING = DefaultVertexFormat.ENTITY.getVertexSize() - 1;
    private static final int MAX_LOGGED = 20;

    private static long checks, poses, quads, skipped, failures, directCubes, addVertexCubes;

    private CubeWriteVerifier() {
    }

    /** 测试工具读这个。 */
    public static String summary() {
        return "checks=" + checks + " poses=" + poses + " quads=" + quads + " skippedPointQuads=" + skipped + " failures=" + failures
                + " directCubes=" + directCubes + " addVertexCubes=" + addVertexCubes;
    }

    /** 新写法每写一个立方体记一次：直接写内存，还是退回 addVertex。证明比对真的走到了直接写的那条路。 */
    public static void countCube(boolean direct) {
        if (direct) {
            directCubes++;
        } else {
            addVertexCubes++;
        }
    }

    /** 只比顶点写法。@return 第一处不同，或者 null */
    static String verify(Consumer<VertexConsumer> writer) {
        boolean snapshot = FastPaths.snapshot;
        return verify("cubes", writer, snapshot, snapshot);
    }

    /** 比整把枪：旧的快照加旧的顶点写法，对新的快照加新的顶点写法。@return 第一处不同，或者 null */
    static String verifySnapshot(Supplier<BedrockRenderSnapshot> capture) {
        Consumer<VertexConsumer> writer = consumer -> capture.get().writeCubes(consumer, cube -> true);
        return verify("snapshot", writer, false, true);
    }

    private static String verify(String what, Consumer<VertexConsumer> writer, boolean oldSnapshot, boolean newSnapshot) {
        boolean cubesNow = FastPaths.cubes, snapshotNow = FastPaths.snapshot;
        try (ByteBufferBuilder oldMemory = new ByteBufferBuilder(1 << 16); ByteBufferBuilder newMemory = new ByteBufferBuilder(1 << 16)) {
            FastPaths.cubes = false;
            FastPaths.snapshot = oldSnapshot;
            MeshData expected = write(oldMemory, writer);
            FastPaths.cubes = true;
            FastPaths.snapshot = newSnapshot;
            MeshData actual = write(newMemory, writer);
            String problem = compare(bytes(expected), bytes(actual), expected == null ? PADDING + 1 : expected.drawState().format().getVertexSize());
            checks++;
            report(what, problem);
            if (expected != null) {
                expected.close();
            }
            if (actual != null) {
                actual.close();
            }
            return problem;
        } finally {
            FastPaths.cubes = cubesNow;
            FastPaths.snapshot = snapshotNow;
        }
    }

    /** 比一个零件的矩阵；0 和 -0 算相同，无穷大和无效值也要一样。 */
    public static void verifyPose(String part, PoseStack.Pose expected, PoseStack.Pose actual) {
        poses++;
        float[] e = numbers(expected), a = numbers(actual);
        for (int i = 0; i < e.length; i++) {
            if (e[i] != a[i] && !(Float.isNaN(e[i]) && Float.isNaN(a[i]))) {
                report("pose of " + part, "number " + i + " is " + a[i] + ", old way " + e[i]);
                return;
            }
        }
    }

    private static float[] numbers(PoseStack.Pose pose) {
        float[] out = new float[25];
        pose.pose().get(out, 0);
        pose.normal().get(out, 16);
        return out;
    }

    private static void report(String what, String problem) {
        if (problem != null && failures++ < MAX_LOGGED) {
            GunMod.LOGGER.error("[verifycubes] {}: {}", what, problem);
        }
    }

    private static MeshData write(ByteBufferBuilder memory, Consumer<VertexConsumer> writer) {
        BufferBuilder builder = new BufferBuilder(memory, PrimitiveTopology.QUADS, DefaultVertexFormat.ENTITY);
        writer.accept(builder);
        return builder.build();
    }

    private static ByteBuffer bytes(MeshData mesh) {
        return (mesh == null ? ByteBuffer.allocate(0) : mesh.vertexBuffer().duplicate()).order(ByteOrder.nativeOrder());
    }

    /** @return 第一处不同，或者 null */
    static String compare(ByteBuffer expected, ByteBuffer actual, int vertexSize) {
        int quadSize = 4 * vertexSize;
        int e = expected.position(), a = actual.position();
        for (; e < expected.limit(); e += quadSize) {
            int different = a < actual.limit() ? firstDifference(expected, e, actual, a, vertexSize) : 0;
            if (different < 0) {
                a += quadSize;
                quads++;
            } else if (isSinglePoint(expected, e, vertexSize)) {
                skipped++;
            } else {
                return "quad at old byte " + e + ", new byte " + a + " of " + actual.limit() + ": first difference in vertex "
                        + different / vertexSize + " byte " + different % vertexSize;
            }
        }
        return a == actual.limit() ? null : "new path wrote " + (actual.limit() - a) + " extra bytes";
    }

    private static int firstDifference(ByteBuffer expected, int e, ByteBuffer actual, int a, int vertexSize) {
        for (int i = 0; i < 4 * vertexSize; i++) {
            if (i % vertexSize != PADDING && expected.get(e + i) != actual.get(a + i)) {
                return i;
            }
        }
        return -1;
    }

    private static boolean isSinglePoint(ByteBuffer buffer, int quad, int vertexSize) {
        for (int i = vertexSize; i < 4 * vertexSize; i++) {
            if (i % vertexSize < 12 && buffer.get(quad + i) != buffer.get(quad + i % vertexSize)) {
                return false;
            }
        }
        return true;
    }
}
