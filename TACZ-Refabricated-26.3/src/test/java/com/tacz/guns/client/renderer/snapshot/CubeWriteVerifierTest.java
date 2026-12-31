package com.tacz.guns.client.renderer.snapshot;

import com.google.gson.Gson;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import com.tacz.guns.client.model.FunctionalBedrockPart;
import com.tacz.guns.client.model.IMirrorGeometry;
import com.tacz.guns.client.model.bedrock.BedrockCube;
import com.tacz.guns.client.model.bedrock.BedrockCubeBox;
import com.tacz.guns.client.model.bedrock.BedrockCubePerFace;
import com.tacz.guns.client.model.bedrock.BedrockPart;
import com.tacz.guns.client.render.FastPaths;
import com.tacz.guns.client.resource.pojo.model.FaceUVsItem;
import net.minecraft.world.item.ItemDisplayContext;
import org.joml.Quaternionf;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 新的顶点写法必须和旧写法逐字节相同，而且比对本身真的抓得到错。 */
class CubeWriteVerifierTest {
    private static final String[] FACES = {"up", "down", "north", "south", "east", "west"};
    private final Random random = new Random(20261225);

    @AfterEach
    void restore() {
        FastPaths.cubes = true;
        FastPaths.vertices = true;
        FastPaths.snapshot = true;
    }

    @Test
    void randomCubesWriteTheSameBytes() {
        for (int i = 0; i < 8000; i++) {
            FastPaths.vertices = i % 2 == 0;
            List<BedrockCube> cubes = List.of(box(), perFace(63), perFace(random.nextInt(64)), perFace(0), box());
            PoseStack.Pose pose = pose(i);
            int light = random.nextInt(), overlay = random.nextInt();
            float r = color(), g = color(), b = color(), a = color();
            assertNull(CubeWriteVerifier.verify(c -> cubes.forEach(cube -> cube.compile(pose, c, light, overlay, r, g, b, a))), "round " + i);
        }
        assertTrue(CubeWriteVerifier.summary().contains("quads=") && !CubeWriteVerifier.summary().contains("quads=0 "));
    }

    /** 整把枪：新旧快照加新旧顶点写法，随机的零件树写出的字节必须相同。每棵树连做三次，中间改角度和动画。 */
    @Test
    void randomPartTreesGiveTheSameBytes() {
        for (int i = 0; i < 1500; i++) {
            List<BedrockPart> parts = new ArrayList<>();
            BedrockPart root = tree(3, parts);
            PoseStack rootPose = new PoseStack();
            rootPose.last().set(pose(i % 2 == 0 ? 4 : i));
            for (int again = 0; again < 3; again++) {
                assertNull(CubeWriteVerifier.verifySnapshot(() -> snapshot(root, rootPose)), "tree " + i + " pass " + again);
                BedrockPart moved = parts.get(random.nextInt(parts.size()));
                moved.zRot = random.nextInt(3) == 0 ? 0 : at();
                moved.xRot = at();
                moved.additionalQuaternion.rotateY(at());
                moved.visible = random.nextInt(4) != 0;
            }
        }
    }

    /** 同一个模型一帧里被两个人用，姿势不同：先做的快照不能被后面的改动带着走。 */
    @Test
    void snapshotsOfOneModelKeepTheirOwnPose() {
        BedrockPart root = tree(3, new ArrayList<>());
        root.cubes.add(perFace(63));
        BedrockPart animated = new BedrockPart("animated");
        animated.cubes.add(perFace(63));
        root.children.add(animated);
        PoseStack first = new PoseStack(), second = new PoseStack();
        first.last().set(pose(4));
        second.last().set(pose(9));
        animated.additionalQuaternion.rotationX(0.3F);
        List<Byte> expectedFirst = bytes(snapshot(root, first));
        BedrockRenderSnapshot a = snapshot(root, first);
        animated.additionalQuaternion.rotationX(1.1F);
        List<Byte> expectedSecond = bytes(snapshot(root, second));
        BedrockRenderSnapshot b = snapshot(root, second);
        animated.additionalQuaternion.identity();
        first.translate(5, 5, 5);
        root.visible = false;
        assertEquals(expectedFirst, bytes(a));
        assertEquals(expectedSecond, bytes(b));
        assertNotEquals(expectedFirst, expectedSecond);
    }

    /** 故意弄坏缓存的旋转，要被抓到。 */
    @Test
    void wrongCachedRotationIsCaught() throws Exception {
        BedrockPart root = new BedrockPart("root"), cube = new BedrockPart(null);
        cube.cubes.add(perFace(63));
        cube.zRot = 0.4F;
        root.children.add(cube);
        PoseStack rootPose = new PoseStack();
        rootPose.last().set(pose(4));
        assertNull(CubeWriteVerifier.verifySnapshot(() -> snapshot(root, rootPose)));
        Field turn = BedrockPart.class.getDeclaredField("zTurn");
        turn.setAccessible(true);
        ((Quaternionf) turn.get(cube)).rotateZ(0.01F);
        assertNotNull(CubeWriteVerifier.verifySnapshot(() -> snapshot(root, rootPose)));
        // 不经过快照的调用处（激光、瞄准镜、枪口）由矩阵比对抓到
        long before = failures();
        FastPaths.verifyCubes = true;
        try {
            root.translateAndRotateAndScale(rootPose);
            assertEquals(before, failures());
            cube.translateAndRotateAndScale(rootPose);
            assertEquals(before + 1, failures());
        } finally {
            FastPaths.verifyCubes = false;
        }
    }

    private static long failures() {
        String summary = CubeWriteVerifier.summary();
        return Long.parseLong(summary.replaceAll(".*failures=(\\d+).*", "$1"));
    }

    private static BedrockRenderSnapshot snapshot(BedrockPart root, PoseStack pose) {
        return BedrockRenderSnapshot.captureSubtree(root, pose, ItemDisplayContext.FIXED, 0x500060, 0xA0000, 1, 0.5F, 0.25F, 1);
    }

    /** 去掉填充字节，剩下的都要相同。 */
    private static List<Byte> bytes(BedrockRenderSnapshot snapshot) {
        List<Byte> out = new ArrayList<>();
        try (ByteBufferBuilder memory = new ByteBufferBuilder(1 << 16)) {
            BufferBuilder builder = new BufferBuilder(memory, PrimitiveTopology.QUADS, DefaultVertexFormat.ENTITY);
            snapshot.write(builder);
            try (MeshData mesh = builder.buildOrThrow()) {
                ByteBuffer data = mesh.vertexBuffer();
                for (int i = 0; i < data.remaining(); i++) {
                    if (i % 36 != 35) {
                        out.add(data.get(i));
                    }
                }
            }
        }
        return out;
    }

    /** 名字、层数、隐藏、发光、镜像和「每帧改自己是否可见」的功能节点都随机。 */
    private BedrockPart tree(int depth, List<BedrockPart> all) {
        BedrockPart part;
        if (random.nextInt(5) == 0) {
            boolean show = random.nextBoolean();
            BedrockPart mirrored = new BedrockPart("mirrored");
            mirrored.cubes.add(box());
            boolean mirror = random.nextBoolean();
            part = new FunctionalBedrockPart(p -> {
                p.visible = show;
                return mirror ? (IMirrorGeometry) () -> mirrored : null;
            }, "functional");
        } else {
            part = new BedrockPart(random.nextBoolean() ? "bone" : null);
        }
        all.add(part);
        part.visible = random.nextInt(8) != 0;
        part.illuminated = random.nextInt(6) == 0;
        if (random.nextBoolean()) {
            part.setPos(at(), at(), random.nextBoolean() ? 0 : at());
        }
        if (random.nextInt(4) == 0) {
            part.offsetY = at();
        }
        part.zRot = random.nextInt(3) == 0 ? at() : 0;
        part.yRot = random.nextInt(3) == 0 ? at() : 0;
        part.xRot = random.nextInt(3) == 0 ? at() : 0;
        if (random.nextInt(4) == 0) {
            part.additionalQuaternion.rotationXYZ(at(), at(), at());
        }
        if (random.nextInt(5) == 0) {
            part.xScale = random.nextInt(3) - 1;
            part.yScale = part.zScale = random.nextBoolean() ? 1 : 0.5F;
        }
        for (int i = random.nextInt(3); i > 0; i--) {
            part.cubes.add(random.nextBoolean() ? box() : perFace(random.nextInt(64)));
        }
        for (int i = depth == 0 ? 0 : random.nextInt(4); i > 0; i--) {
            part.children.add(tree(depth - 1, all));
        }
        return part;
    }

    /** 不是 BufferBuilder 的接收方（别的模组包了一层时）走接口默认方法，收到的调用必须等价。 */
    @Test
    void otherConsumersReceiveTheSameValues() {
        for (int i = 0; i < 500; i++) {
            BedrockCube cube = i % 2 == 0 ? box() : perFace(63);
            PoseStack.Pose pose = pose(i);
            int light = random.nextInt(), overlay = random.nextInt();
            float r = color(), g = color(), b = color(), a = color();
            FastPaths.cubes = false;
            List<String> expected = record(cube, pose, light, overlay, r, g, b, a);
            FastPaths.cubes = true;
            assertEquals(expected, record(cube, pose, light, overlay, r, g, b, a));
        }
    }

    /** 直接写内存和普通的 addVertex 交替用在同一个缓冲上，中间还要扩容：每个字节、顶点数都不变。换成别的格式或图元也一样。 */
    @Test
    void directWritesMixWithOrdinaryVertices() {
        for (int i = 0; i < 600; i++) {
            List<BedrockCube> cubes = List.of(box(), perFace(random.nextInt(64)), perFace(0), box(), perFace(63));
            PoseStack.Pose pose = pose(i);
            VertexFormat format = i % 4 == 0 ? DefaultVertexFormat.BLOCK : i % 4 == 1 ? DefaultVertexFormat.POSITION_TEX_COLOR : DefaultVertexFormat.ENTITY;
            PrimitiveTopology topology = i % 8 == 7 ? PrimitiveTopology.LINES : PrimitiveTopology.QUADS;
            int ordinary = random.nextInt(32);
            Consumer<BufferBuilder> writer = builder -> {
                for (int c = 0; c < cubes.size(); c++) {
                    if ((ordinary & 1 << c) != 0) {
                        builder.addVertex(1, 2, c).setColor(0x12345678).setUv(3, 4).setOverlay(5).setLight(6).setNormal(0, 1, 0);
                    }
                    cubes.get(c).compile(pose, builder, 0xF000F0, 0xA0000, 1, 0.5F, 0.25F, 1);
                }
            };
            FastPaths.vertices = false;
            byte[] expected = build(format, topology, writer);
            FastPaths.vertices = true;
            assertArrayEquals(expected, build(format, topology, writer), "round " + i);
        }
    }

    /** 装到顶点上限：最后一个放得下的立方体照常写，再来一个要和原版一样报错。 */
    @Test
    void theVertexLimitIsTheSame() {
        BedrockCube cube = perFace(63);
        List<String> messages = new ArrayList<>();
        for (boolean direct : new boolean[]{false, true}) {
            FastPaths.vertices = direct;
            try (ByteBufferBuilder memory = new ByteBufferBuilder(64)) {
                BufferBuilder builder = new BufferBuilder(memory, PrimitiveTopology.QUADS, DefaultVertexFormat.ENTITY);
                builder.vertices = 0xFFFFFF - 24;
                cube.compile(pose(4), builder, 0, 0, 1, 1, 1, 1);
                assertEquals(0xFFFFFF, builder.vertices);
                messages.add(assertThrows(IllegalStateException.class, () -> cube.compile(pose(4), builder, 0, 0, 1, 1, 1, 1)).getMessage());
            }
        }
        assertEquals(messages.get(0), messages.get(1));
        assertTrue(messages.get(0).contains("too many vertices"), messages.get(0));
    }

    /** 比对时真的走到了直接写内存的那条路，关掉开关就一次也不走。 */
    @Test
    void theComparisonReachesTheDirectPath() {
        FastPaths.verifyCubes = true;
        try {
            for (boolean direct : new boolean[]{true, false}) {
                FastPaths.vertices = direct;
                String before = CubeWriteVerifier.summary();
                assertNull(check(perFace(63), pose(4)));
                String after = CubeWriteVerifier.summary();
                String moved = direct ? "directCubes" : "addVertexCubes", still = direct ? "addVertexCubes" : "directCubes";
                assertEquals(number(before, moved) + 1, number(after, moved));
                assertEquals(number(before, still), number(after, still));
            }
        } finally {
            FastPaths.verifyCubes = false;
        }
    }

    private static long number(String summary, String name) {
        return Long.parseLong(summary.replaceAll(".*" + name + "=(\\d+).*", "$1"));
    }

    /** 前一个顶点没写完、或者缓冲已经收尾时，直接写和 addVertex 一样要报错，不能悄悄写坏。 */
    @Test
    void directWritesRejectABrokenBuffer() {
        BedrockCube cube = perFace(63);
        for (boolean direct : new boolean[]{false, true}) {
            FastPaths.vertices = direct;
            assertThrows(IllegalStateException.class, () -> build(DefaultVertexFormat.ENTITY, PrimitiveTopology.QUADS, builder -> {
                builder.addVertex(1, 2, 3).setColor(-1);
                cube.compile(pose(4), builder, 0, 0, 1, 1, 1, 1);
            }));
            assertThrows(IllegalStateException.class, () -> build(DefaultVertexFormat.ENTITY, PrimitiveTopology.QUADS, builder -> {
                cube.compile(pose(4), builder, 0, 0, 1, 1, 1, 1);
                builder.build().close();
                cube.compile(pose(4), builder, 0, 0, 1, 1, 1, 1);
            }));
        }
    }

    /** 从很小的缓冲开始，好让它中途扩容。填充字节清零。 */
    private static byte[] build(VertexFormat format, PrimitiveTopology topology, Consumer<BufferBuilder> writer) {
        try (ByteBufferBuilder memory = new ByteBufferBuilder(64)) {
            BufferBuilder builder = new BufferBuilder(memory, topology, format);
            writer.accept(builder);
            try (MeshData mesh = builder.buildOrThrow()) {
                byte[] out = new byte[mesh.vertexBuffer().remaining()];
                mesh.vertexBuffer().get(out);
                assertEquals(out.length, mesh.drawState().vertexCount() * format.getVertexSize());
                for (int i = 35; format == DefaultVertexFormat.ENTITY && i < out.length; i += 36) {
                    out[i] = 0;
                }
                return out;
            }
        }
    }

    @Test
    void modelWithoutAnyTexturedFaceWritesNothing() {
        BedrockCube cube = perFace(0);
        PoseStack.Pose pose = pose(5);
        List<String> calls = record(cube, pose, 0, 0, 1, 1, 1, 1);
        assertEquals(List.of(), calls);
        assertNull(CubeWriteVerifier.verify(c -> cube.compile(pose, c, 0, 0, 1, 1, 1, 1)));
    }

    /** 故意弄坏新写法的数据：坐标、贴图坐标、法线各改一处，少一个面，多一个面，都要被抓到。 */
    @Test
    void damageIsCaught() throws Exception {
        PoseStack.Pose pose = pose(5);
        int face = 3 + 4 * 5;
        for (int index : new int[]{0, 3, 4, 5, 6, 7, face + 1, 5 * face + 22}) {
            BedrockCube cube = perFace(63);
            assertNull(check(cube, pose));
            float[] mesh = mesh(cube);
            assertEquals(6 * face, mesh.length);
            boolean normal = index % face < 3;
            // 法线写进缓冲时会截到 -1 到 1，所以往 0 的方向改
            mesh[index] = normal ? 0.5F - Math.abs(mesh[index]) : Math.nextUp(mesh[index]) + (index % face < 6 ? 0.001F : 0);
            assertNotNull(check(cube, pose), "changed value " + index);
        }
        BedrockCube cube = perFace(63);
        check(cube, pose);
        setMesh(cube, Arrays.copyOf(mesh(cube), 5 * face));
        assertNotNull(check(cube, pose), "missing face");
        cube = perFace(63);
        check(cube, pose);
        float[] longer = Arrays.copyOf(mesh(cube), 7 * face);
        System.arraycopy(longer, 0, longer, 6 * face, face);
        setMesh(cube, longer);
        assertNotNull(check(cube, pose), "extra face");
    }

    private static String check(BedrockCube cube, PoseStack.Pose pose) {
        return CubeWriteVerifier.verify(c -> cube.compile(pose, c, 0xF000F0, 0xA0000, 1, 1, 1, 1));
    }

    private static Field meshField(BedrockCube cube) throws Exception {
        Field field = cube.getClass().getDeclaredField("mesh");
        field.setAccessible(true);
        return field;
    }

    private static float[] mesh(BedrockCube cube) throws Exception {
        return (float[]) meshField(cube).get(cube);
    }

    private static void setMesh(BedrockCube cube, float[] mesh) throws Exception {
        meshField(cube).set(cube, mesh);
    }

    /** 每个顶点记成一行：位置、颜色字节、贴图坐标、叠加、光照、法线。四点重合的面去掉。 */
    private static List<String> record(BedrockCube cube, PoseStack.Pose pose, int light, int overlay, float r, float g, float b, float a) {
        List<String> vertices = new ArrayList<>();
        VertexConsumer consumer = (VertexConsumer) Proxy.newProxyInstance(CubeWriteVerifierTest.class.getClassLoader(), new Class<?>[]{VertexConsumer.class}, (self, method, args) -> {
            if (method.isDefault()) {
                return java.lang.reflect.InvocationHandler.invokeDefault(self, method, args);
            }
            Object[] values = args;
            if (method.getName().equals("addVertex")) {
                vertices.add("");
            } else if (method.getName().equals("setColor") && args.length == 1) {
                int c = (int) args[0];
                values = new Object[]{c >> 16 & 255, c >> 8 & 255, c & 255, c >>> 24};
            } else if (method.getName().equals("setColor")) {
                values = Arrays.stream(args).map(v -> (int) v & 255).toArray();
            }
            vertices.set(vertices.size() - 1, vertices.getLast() + method.getName() + Arrays.toString(values));
            return self;
        });
        cube.compile(pose, consumer, light, overlay, r, g, b, a);
        List<String> kept = new ArrayList<>();
        for (int i = 0; i < vertices.size(); i += 4) {
            List<String> quad = vertices.subList(i, i + 4);
            if (quad.stream().map(v -> v.substring(0, v.indexOf(']'))).distinct().count() > 1) {
                kept.addAll(quad);
            }
        }
        return kept;
    }

    private BedrockCube box() {
        return new BedrockCubeBox(random.nextInt(64), random.nextInt(64), at(), at(), at(), random.nextInt(9), random.nextInt(9), random.nextInt(9), 0.01F * random.nextInt(3), random.nextBoolean(), 128, 64);
    }

    private BedrockCube perFace(int faces) {
        List<String> json = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            if ((faces & 1 << i) != 0) {
                json.add("\"" + FACES[i] + "\":{\"uv\":[" + at() + "," + at() + "],\"uv_size\":[" + (1 + random.nextInt(9)) + "," + -(1 + random.nextInt(9)) + "]}");
            }
        }
        return new BedrockCubePerFace(at(), at(), at(), 1 + random.nextFloat() * 5, 1 + random.nextFloat() * 5, 1 + random.nextFloat() * 5, 0, 256, 256,
                new Gson().fromJson("{" + String.join(",", json) + "}", FaceUVsItem.class));
    }

    /** 单位矩阵、只平移、缩成一点、镜像、普通的旋转加缩放轮流来。 */
    private PoseStack.Pose pose(int i) {
        PoseStack stack = new PoseStack();
        if (i % 5 > 0) {
            stack.translate(at(), at(), at());
        }
        if (i % 5 > 1) {
            float s = i % 5 == 2 ? 0 : i % 5 == 3 ? -1 : 0.6F;
            stack.last().pose().rotateXYZ(at(), at(), at()).scale(s, Math.abs(s), 1.3F * Math.abs(s));
            stack.last().normal().rotateXYZ(at(), at(), at());
        }
        return stack.last();
    }

    private float at() {
        return random.nextFloat() * 40 - 20;
    }

    /** 多数在 0 到 1 之间，也有超出范围的。 */
    private float color() {
        return random.nextInt(4) == 0 ? random.nextFloat() * 6 - 3 : random.nextInt(3) == 0 ? 1 : random.nextFloat();
    }
}
