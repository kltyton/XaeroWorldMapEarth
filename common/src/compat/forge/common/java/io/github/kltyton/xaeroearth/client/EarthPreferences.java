package io.github.kltyton.xaeroearth.client;

import io.github.kltyton.xaeroearth.client.chunkmap.TerrainWindow;
import io.github.kltyton.xaeroearth.client.ui.NativeMapInput;

import net.minecraftforge.common.ForgeConfigSpec;

public final class EarthPreferences {
    public static final ForgeConfigSpec SPEC;
    public static final ForgeConfigSpec.BooleanValue ENABLED;
    public static final ForgeConfigSpec.BooleanValue MODEL_INDICATORS;
    public static final ForgeConfigSpec.EnumValue<View> VIEW;
    public static final ForgeConfigSpec.IntValue ISOMETRIC_DETAIL_DISTANCE;
    public static final ForgeConfigSpec.BooleanValue FAST_TERRAIN;
    public static final ForgeConfigSpec.BooleanValue LIVE_ENTITIES;
    public static final ForgeConfigSpec.BooleanValue MINIATURE_FOCUS;
    public static final ForgeConfigSpec.BooleanValue SHADER_PACK;
    public static final ForgeConfigSpec.BooleanValue AUTOMATIC_SAVED_TERRAIN;
    public static final ForgeConfigSpec.BooleanValue SEED_TERRAIN_PREVIEW;
    public static final ForgeConfigSpec.BooleanValue UNEXPLORED_FOG;

    public static final ForgeConfigSpec.BooleanValue MINIMAP_3D;
    public static final ForgeConfigSpec.DoubleValue MINIMAP_ZOOM;
    public static final ForgeConfigSpec.DoubleValue ISOMETRIC_YAW;
    public static final ForgeConfigSpec.DoubleValue ISOMETRIC_PITCH;
    public static final ForgeConfigSpec.DoubleValue TOP_YAW;

    public enum View { ISOMETRIC, TOP, STREET }

    static {
        ForgeConfigSpec.Builder builder = new ForgeConfigSpec.Builder();
        ENABLED = builder.comment("Apply the Ore-McUI theme to Xaero's existing map interface.")
                .define("enabled", true);
        MODEL_INDICATORS = builder.comment("Show actual locally loaded entity models for map actor and tracked-player indicators.")
                .define("modelIndicators", true);
        VIEW = builder.comment("Map camera: ISOMETRIC, TOP or STREET.")
                .defineEnum("view", View.ISOMETRIC);
        ISOMETRIC_DETAIL_DISTANCE = builder.comment("Maximum detailed terrain radius in blocks around the active map focus. Distant mapped terrain remains visible.")
                .defineInRange("isometricDetailDistance", TerrainWindow.DEFAULT_RADIUS, 64, TerrainWindow.MAX_RADIUS);
        FAST_TERRAIN = builder.comment("Use smaller high-detail terrain bounds and lower resolution far terrain in Earth.")
                .define("fastTerrain", false);
        LIVE_ENTITIES = builder.define("liveEntities", false);
        MINIATURE_FOCUS = builder.define("miniatureFocus", false);
        SHADER_PACK = builder.comment("Use a compatible Iris/Oculus shader pack for Earth map terrain.")
                .define("mapShaderPack", false);
        AUTOMATIC_SAVED_TERRAIN = builder.comment("Show already generated local terrain automatically on the world map. Never generates new chunks.")
                .define("automaticSavedTerrain", true);
        SEED_TERRAIN_PREVIEW = builder.comment("Approximate unknown Overworld terrain from the local seed on the world map.")
                .define("seedTerrainPreview", true);
        UNEXPLORED_FOG = builder.comment("Show a cloud layer in blank areas of the Earth map.").define("unexploredFog", true);
        MINIMAP_3D = builder.comment("Render the Earth terrain in Xaero's Minimap.")
                .define("minimap3d", true);
        MINIMAP_ZOOM = builder.comment("Earth magnification relative to Xaero's original minimap range.")
                .defineInRange("minimapZoom", 1.0, 0.063, 50.0);
        ISOMETRIC_YAW = builder.comment("Isometric camera yaw in degrees.")
                .defineInRange("isometricYaw", NativeMapInput.DEFAULT_ISOMETRIC_YAW, -180.0, 180.0);
        ISOMETRIC_PITCH = builder.comment("Isometric camera depression below the horizon in degrees.")
                .defineInRange("isometricPitch", NativeMapInput.DEFAULT_ISOMETRIC_PITCH, 1.0, 90.0);
        TOP_YAW = builder.comment("Top-down camera yaw in degrees.").defineInRange("topYaw", 0.0, -180.0, 180.0);
        SPEC = builder.build();
    }

    public static void save() { SPEC.save(); }

    private EarthPreferences() {}
}
