package io.github.kltyton.xaeroearth.client.chunkmap;

import io.github.kltyton.xaeroearth.client.EarthPreferences;

/** Uses projected block size and distance from the map focus to select terrain detail. */
public final class TerrainDetail {
    private TerrainDetail() {}

    public static double radius(double pixelsPerBlock, double viewportRadius) {
        return radius(pixelsPerBlock, viewportRadius, 0.0625, 0.1875);
    }

    /** Only the large map uses a filtered surface when blocks fall below a physical pixel. */
    public static double mapRadius(double scale, double viewportRadius, double guiScale) {
        // Cover the entire configured radius once a face spans a physical pixel.
        // Below that, give the focus a small model envelope while the surface fills in.
        double t = Math.max(0, Math.min(1, (scale * guiScale - 0.29) / 0.60));
        return radius(scale, viewportRadius, 0.0, 0.25) * t * t * (3 - 2 * t);
    }

    public static double drawRadius(MapCamera camera, double guiScale) {
        return camera.minimap() || camera.mode().equals("street")
                ? radius(camera.pixelsPerBlock(), Double.POSITIVE_INFINITY)
                : mapRadius(camera.pixelsPerBlock(), Double.POSITIVE_INFINITY, guiScale);
    }

    /** Permit provisional cached models only near the focus while their inputs are checked. */
    public static double provisionalRadius(double pixelsPerBlock, double viewportRadius) {
        return radius(pixelsPerBlock, viewportRadius, 0.125, 0.375);
    }

    private static double radius(double pixelsPerBlock, double viewportRadius, double minimumScale, double range) {
        double detail = Math.max(0, Math.min(1, (pixelsPerBlock - minimumScale) / range));
        int configured = EarthPreferences.ISOMETRIC_DETAIL_DISTANCE.get();
        int limit = fast() ? Math.min(configured, 192) : configured;
        return Math.min(viewportRadius, limit * detail);
    }

    public static boolean fast() { return EarthPreferences.FAST_TERRAIN.get(); }

    public static boolean intersects(double focusX, double focusZ, double radius, double x, double z, int size) {
        if (radius <= 0) return false;
        double dx = Math.max(0, Math.max(x - focusX, focusX - x - size));
        double dz = Math.max(0, Math.max(z - focusZ, focusZ - z - size));
        return dx * dx + dz * dz <= radius * radius;
    }

    public static int mappedLevel(double pixelsPerBlock, double distance, double radius) {
        double cell = Math.max(1, Math.max(0.75 / pixelsPerBlock, 2 * distance / Math.max(16, radius)));
        return Math.min(3, Math.getExponent(cell));
    }

    public static double captureScale(double pixelsPerBlock) {
        double base = Math.scalb(1.0, Math.getExponent(pixelsPerBlock));
        return pixelsPerBlock >= base * 1.5 ? base * 1.5 : base;
    }
}
