package io.github.kltyton.xaeroearth.client.chunkmap;

import org.joml.FrustumIntersection;

/** Immutable, camera-relative frustum shared by the map's background readers. */
public final class MapFootprint {
    public final long left, top, right, bottom;
    public final double x, z;
    private final float low, high;
    private final MapCamera camera;
    private final FrustumIntersection frustum;

    public MapFootprint(MapCamera camera, long left, long top, long right, long bottom, double floor, double ceiling) {
        this.camera = camera;
        this.left = left;
        this.top = top;
        this.right = right;
        this.bottom = bottom;
        x = camera.x();
        z = camera.z();
        low = (float) (floor - camera.y());
        high = (float) (ceiling - camera.y());
        frustum = new FrustumIntersection(camera.viewportProjectionMatrix().mul(camera.viewMatrix()));
    }

    public boolean visible(long wx, long wz, int span) {
        return wx < right && wz < bottom && wx + span > left && wz + span > top
                && frustum.testAab((float) (wx - x), low, (float) (wz - z),
                        (float) (wx + span - x), high, (float) (wz + span - z));
    }

    public boolean sameView(MapFootprint other) {
        return other != null && left == other.left && top == other.top && right == other.right
                && bottom == other.bottom && camera.equals(other.camera) && low == other.low && high == other.high;
    }

    // A frustum is convex. When the entire horizontal slice lies inside, every
    // candidate tile already intersects the view and a new traversal is unnecessary.
    boolean covers(long minX, long minZ, long maxX, long maxZ) {
        if (minX < left || minZ < top || maxX > right || maxZ > bottom) return false;
        float x0 = (float) (minX - x), x1 = (float) (maxX - x);
        float z0 = (float) (minZ - z), z1 = (float) (maxZ - z);
        float y = Math.max(low, Math.min(high, 0));
        return frustum.testPoint(x0, y, z0) && frustum.testPoint(x1, y, z0)
                && frustum.testPoint(x0, y, z1) && frustum.testPoint(x1, y, z1);
    }

    public double scale() { return camera.pixelsPerBlock(); }

    public boolean region(int rx, int rz) { return visible(rx * 512L, rz * 512L, 512); }
}
