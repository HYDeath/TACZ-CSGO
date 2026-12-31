package com.tacz.guns.csgo.client.hud;

import org.joml.Matrix4fc;
import org.joml.Vector4f;

/**
 * Where a place in the world is in the window, and where its marker stands when the place is out of view.
 *
 * <p>The direction is taken before the division by the depth, so it stays the same when the place
 * leaves the view at the side and goes on behind the player. Behind, it turns towards the lower edge:
 * straight behind has no left or right, and without this the marker would jump from one side to the other.
 */
public final class Waypoint {
    /** How strongly a place behind the player pulls down. Only 63 degrees above straight behind has no direction then. */
    private static final float BEHIND = 2.0f;

    /** Centre of the icon in pixels of the window. */
    public float x;
    public float y;
    /** How far from the middle of the window it stands. */
    public float out;
    /** Pixels between the marker and the real place, 0 when it stands there. */
    public float missing;
    /** Unit vector from the middle towards the place, y downwards. */
    public float dx = 0.0f;
    public float dy = 1.0f;

    private final Vector4f clip = new Vector4f();

    /**
     * For what is only shown where it really is.
     *
     * @return false when the place is behind the player or beside the window; otherwise {@link #x}, {@link #y} and {@link #out} are set
     */
    public boolean direct(Matrix4fc view, float offsetX, float offsetY, float offsetZ, int width, int height) {
        clip.set(offsetX, offsetY, offsetZ, 1.0f).mul(view);
        if (clip.w <= 0.05f || Math.abs(clip.x) > clip.w || Math.abs(clip.y) > clip.w) return false;
        x = (clip.x / clip.w + 1.0f) * width / 2.0f;
        y = (1.0f - clip.y / clip.w) * height / 2.0f;
        out = (float) Math.hypot(x - width / 2.0f, y - height / 2.0f);
        return true;
    }

    /**
     * @param view    turns the world around the camera into what is on the screen: projection times rotation
     * @param offsetX the place relative to the camera
     */
    public void point(Matrix4fc view, float offsetX, float offsetY, float offsetZ, int width, int height, FreeEdge edge) {
        clip.set(offsetX, offsetY, offsetZ, 1.0f).mul(view);
        float ahead = clip.w;
        float sideways = clip.x * width / 2.0f;
        float down = -clip.y * height / 2.0f;
        if (ahead < 0.0f) {
            // As strong as the zoom, or looking through a scope would change the direction.
            float zoom = (float) Math.sqrt(view.m01() * view.m01() + view.m11() * view.m11() + view.m21() * view.m21());
            down -= BEHIND * zoom * ahead * height / 2.0f;
        }
        float length = (float) Math.hypot(sideways, down);
        if (length > 1.0e-4f) {
            dx = sideways / length;
            dy = down / length;
        }
        float far = ahead > 1.0e-4f ? length / ahead : Float.MAX_VALUE;
        out = Math.min(far, edge.in(dx, dy));
        missing = far - out;
        x = width / 2.0f + dx * out;
        y = height / 2.0f + dy * out;
    }
}
