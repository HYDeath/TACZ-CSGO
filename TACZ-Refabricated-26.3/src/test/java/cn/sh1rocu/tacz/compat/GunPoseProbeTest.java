package cn.sh1rocu.tacz.compat;

import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GunPoseProbeTest {
    private static final float EPS = 1.0e-4f;

    @Test
    void relativePoseIsIndependentOfCamera() {
        // reference = camera * body; stage pose = camera * body * local. The probe must recover "local"
        // for any camera, which is what makes the local player's log comparable with an observer's.
        Matrix4f body = new Matrix4f().translate(0.3f, 1.2f, -0.4f).rotateY(0.7f).scale(0.9375f);
        Matrix4f local = new Matrix4f().translate(-0.05f, -0.6f, 0.12f).rotateX((float) Math.toRadians(-90)).scale(-1, -1, 1);
        Matrix4f cameraA = new Matrix4f().rotateX(0.3f).translate(5, -2, 9);
        Matrix4f cameraB = new Matrix4f().rotateY(-2.1f).rotateZ(0.4f).translate(-40, 7, 3);

        Matrix4f a = GunPoseProbe.relative(new Matrix4f(cameraA).mul(body).invert(), new Matrix4f(cameraA).mul(body).mul(local));
        Matrix4f b = GunPoseProbe.relative(new Matrix4f(cameraB).mul(body).invert(), new Matrix4f(cameraB).mul(body).mul(local));

        assertTrue(a.equals(local, EPS), "camera A: " + a);
        assertTrue(b.equals(local, EPS), "camera B: " + b);
    }

    @Test
    void describeReportsOriginAxesScaleAndMirroring() {
        Matrix4f m = new Matrix4f().translate(1, 2, 3).scale(-1, -1, 1);
        String text = GunPoseProbe.describe(m, "reference");
        assertTrue(text.contains("space=reference"), text);
        assertTrue(text.contains("origin=(1.0000,2.0000,3.0000)"), text);
        assertTrue(text.contains("xDir=(-1.000,0.000,0.000)"), text);
        assertTrue(text.contains("yDir=(0.000,-1.000,0.000)"), text);
        assertTrue(text.contains("scale=(1.0000,1.0000,1.0000)"), text);
        // scale(-1,-1,1) is a 180° rotation, not a mirror: determinant stays +1.
        assertTrue(text.contains("det=1.0000"), text);
    }

    @Test
    void describeShowsNonUniformScale() {
        String text = GunPoseProbe.describe(new Matrix4f().scale(0.5f, 2f, 1.25f), "view");
        assertTrue(text.contains("scale=(0.5000,2.0000,1.2500)"), text);
        assertEquals(new Vector3f(), new Matrix4f().getTranslation(new Vector3f()));
    }
}
