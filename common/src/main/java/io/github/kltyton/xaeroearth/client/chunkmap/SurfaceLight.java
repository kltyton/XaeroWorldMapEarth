package io.github.kltyton.xaeroearth.client.chunkmap;

import net.minecraft.client.Minecraft;

/** Direction and weather for relief beyond the pack's block meshes. No per-tile time invalidation. */
record SurfaceLight(float east, float up, float rain, float enabled,
                    float viewX, float viewY, float viewZ, float waves) {
    private static final SurfaceLight NONE = new SurfaceLight(0, 1, 0, 0, 0, 1, 0, 0);

    static SurfaceLight of(MapCamera camera, boolean pack) {
        var level = Minecraft.getInstance().level;
        if (!pack || camera.minimap() || level == null || !level.dimensionType().hasSkyLight()) return NONE;
        long ticks = TerrainPlatform.skyTime(level);
        double phase = Math.floorMod(ticks - 6000, 24000) / 24000.0;
        double angle = (2 * phase + 0.5 - Math.cos(phase * Math.PI) * 0.5) * (2 * Math.PI / 3);
        double up = Math.cos(angle);
        // The sun rises in the east (+X). The moon is opposite it.
        double east = -Math.sin(angle);
        var eye = camera.eyeOffset();
        float scale = 1.0f / Math.max(eye.length(), 1e-8f);
        float waves = (level.getGameTime() & 4095L) * (float) (Math.PI * 2 / 4096);
        return new SurfaceLight((float) (up < 0 ? -east : east), (float) Math.abs(up),
                Math.max(level.getRainLevel(1), level.getThunderLevel(1)), 1,
                eye.x * scale, eye.y * scale, eye.z * scale, waves);
    }
}
