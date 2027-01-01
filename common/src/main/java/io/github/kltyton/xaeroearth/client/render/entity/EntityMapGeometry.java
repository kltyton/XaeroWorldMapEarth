package io.github.kltyton.xaeroearth.client.render.entity;

import io.github.kltyton.xaeroearth.client.chunkmap.MapCamera;
import org.joml.FrustumIntersection;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Camera geometry shared by entity-buffer and submit-node renderers. */
final class EntityMapGeometry {
    private EntityMapGeometry() { }

    static boolean visible(MapCamera camera, float x, float y, float z, float width, float height) {
        float radius = width * 0.5F;
        return new FrustumIntersection(camera.projectionMatrix().mul(camera.viewMatrix())).testAab(
                x - radius, y, z - radius, x + radius, y + height + 0.35F, z + radius);
    }

    static boolean containsEye(MapCamera camera, double eyeX, double eyeY, double eyeZ,
            double x, double y, double z, float width, float height) {
        float radius = width * 0.5F;
        return camera.mode().equals("street") && eyeX >= x - radius && eyeX <= x + radius
                && eyeZ >= z - radius && eyeZ <= z + radius && eyeY >= y && eyeY <= y + height;
    }

    // Keep the skin, hat, fog distance and depth range in GUI units even at world scale.
    static Matrix4f badgeProjection(MapCamera camera, boolean zeroToOne, boolean reverse) {
        float halfWidth = camera.width() * 0.5f, halfHeight = camera.height() * 0.5f;
        return new Matrix4f().ortho(-halfWidth, halfWidth, -halfHeight, halfHeight,
                reverse ? 128 : 1, reverse ? 1 : 128, zeroToOne);
    }

    static Vector3f badge(MapCamera camera, double x, double y, double z) {
        var point = camera.project(x, y, z);
        if (!Float.isFinite(point.x) || !Float.isFinite(point.y)) return null;
        var projection = camera.projectionMatrix();
        float w = camera.mode().equals("street") ? -camera.viewMatrix()
                .transformPosition((float) (x - camera.x()), (float) (y - camera.y()), (float) (z - camera.z()), new Vector3f()).z : 1;
        if (!(w > 0)) return null;
        double pixels = Math.hypot(projection.m00() * camera.width(), projection.m01() * camera.height()) / (2 * w);
        return point.set(point.x - camera.width() * 0.5f, camera.height() * 0.5f - point.y,
                (float) Math.max(32, Math.min(48, pixels)));
    }
}
