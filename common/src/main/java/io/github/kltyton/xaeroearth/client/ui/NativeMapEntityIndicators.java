package io.github.kltyton.xaeroearth.client.ui;

import io.github.kltyton.xaeroearth.client.render.entity.EntityPreview;
import io.github.kltyton.xaeroearth.client.render.entity.MapEntityLayer;
import com.mojang.blaze3d.pipeline.RenderTarget;
import io.github.kltyton.xaeroearth.client.EarthClient;
import io.github.kltyton.xaeroearth.client.EarthPreferences;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.joml.FrustumIntersection;
import java.util.ArrayList;
import xaero.map.WorldMap;
import xaero.map.common.config.option.WorldMapProfiledConfigOptions;
import xaero.map.element.render.ElementRenderInfo;
import xaero.map.element.render.ElementRenderLocation;
import xaero.map.gui.GuiMap;
import xaero.map.radar.tracker.PlayerTrackerMapElement;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Replaces eligible original marker textures with models in the map's world coordinates. */
public final class NativeMapEntityIndicators {
    private static Frame<?> frame;

    private NativeMapEntityIndicators() {
    }

    public static <G> void begin(GuiMap map, G graphics, float partialTicks) {
        frame = null;
        Minecraft minecraft = Minecraft.getInstance();
        if ((!EarthPreferences.MODEL_INDICATORS.get() || GuiMap.hiddenUI) && !EarthPreferences.LIVE_ENTITIES.get()
                || !EarthClient.themed(map)
                || minecraft.level == null || map.getMapProcessor() == null
                || map.getMapProcessor().getWorld() != minecraft.level
                || map.getMapProcessor().getMapWorld() == null
                || !minecraft.level.dimension().equals(map.getMapProcessor().getMapWorld().getCurrentDimensionId())) return;
        frame = new Frame<>(map, graphics, minecraft.level, partialTicks);
    }

    public static boolean replaceActor(GuiMap map, Entity actor) {
        Frame<?> current = activeFrame();
        if (current == null || current.map != map || !loaded(current, actor)
                || !WorldMap.INSTANCE.getConfigs().getClientConfigManager().getEffective(WorldMapProfiledConfigOptions.ARROW)) return false;
        if (current.actorId != null && current.actorId.equals(actor.getUUID())) return true;
        var position = actor.getPosition(current.partialTicks);
        EntityPreview.Model model = capture(current, actor, position.x, position.y, position.z);
        if (model == null) return false;
        current.models.put(actor.getUUID(), model);
        current.actorId = actor.getUUID();
        // The native near arrow uses Xaero's flat projection. Even when the model is
        // outside the 3D frustum, retaining that arrow can place a red fragment over
        // unrelated terrain; the 3D model is the authoritative in-map indicator.
        return true;
    }

    /** Preserve Xaero's distant-player indication when the model is outside the 3D view. */
    public static boolean replaceFarActor(GuiMap map, Entity actor) {
        if (!replaceActor(map, actor)) return false;
        Frame<?> current = activeFrame();
        return current != null && MapEntityLayer.visible(NativeMapTerrain.camera(), current.models.get(current.actorId));
    }

    public static boolean replaceTracked(PlayerTrackerMapElement<?> marker, ElementRenderInfo info) {
        Frame<?> current = activeFrame();
        if (current == null || info.location != ElementRenderLocation.WORLD_MAP
                || !current.level.dimension().equals(info.mapDimension)
                || !current.level.dimension().equals(marker.getDimension())) return false;
        Entity entity = current.level.getPlayerByUUID(marker.getPlayerId());
        if (!loaded(current, entity)) return false;
        if (entity.getUUID().equals(current.actorId)) return true;
        EntityPreview.Model model = capture(current, entity, marker.getX(), marker.getY(), marker.getZ());
        if (model == null) return false;
        current.models.put(entity.getUUID(), model);
        return true;
    }

    public static void captureRadar(Entity entity, ElementRenderInfo info) {
        Frame<?> current = activeFrame();
        if (current == null || info.location != ElementRenderLocation.WORLD_MAP
                || !current.level.dimension().equals(info.mapDimension) || !loaded(current, entity)) return;
        var position = entity.getPosition(current.partialTicks);
        EntityPreview.Model model = capture(current, entity, position.x, position.y, position.z);
        if (model != null) current.models.put(entity.getUUID(), model);
    }

    private static EntityPreview.Model capture(Frame<?> current, Entity entity, double x, double y, double z) {
        return EntityPreview.capture(entity, current.partialTicks, x, y, z);
    }

    private static boolean loaded(Frame<?> current, Entity entity) {
        return entity != null && EntityIndicatorPlatform.level(entity) == current.level && !entity.isRemoved()
                && current.level.getEntity(entity.getId()) == entity;
    }

    private static Frame<?> activeFrame() {
        Frame<?> current = frame;
        if (current == null || NativeMapSkin.currentScreen() != current.map
                || Minecraft.getInstance().level != current.level || !EarthPreferences.MODEL_INDICATORS.get()
                || !EarthClient.themed(current.map) || GuiMap.hiddenUI || !NativeMapTerrain.active()) return null;
        return current;
    }

    static void drawLive(GuiMap map) {
        Frame<?> current = frame;
        if (current == null || current.map != map || current.liveDrawn || !EarthPreferences.LIVE_ENTITIES.get()
                || !EarthClient.themed(map) || !NativeMapTerrain.active()) return;
        current.liveDrawn = true;
        var mc = Minecraft.getInstance();
        var server = mc.getSingleplayerServer();
        // Public sessions only receive markers already approved by Xaero's radar.
        if (mc.level != current.level || mc.player == null || server == null || server.isPublished()
                || server.isStopped() || map.getMapProcessor().isCurrentMapLocked()
                || map.getMapProcessor().isConsideringNetherFairPlay()) return;
        var camera = NativeMapTerrain.camera();
        if (camera == null || !camera.mode().equals("street")
                && camera.pixelsPerBlock() * mc.getWindow().getGuiScale() < 0.5) return;
        var frustum = new FrustumIntersection(camera.projectionMatrix().mul(camera.viewMatrix()));
        var live = new ArrayList<EntityPreview.Model>();
        for (var entity : current.level.entitiesForRendering()) {
            if (!(entity instanceof LivingEntity) || entity == mc.player || entity.isRemoved() || entity.isSpectator()
                    || entity.isInvisibleTo(mc.player) || current.models.containsKey(entity.getUUID())) continue;
            var pos = entity.getPosition(current.partialTicks);
            float x = (float) (pos.x - camera.x()), y = (float) (pos.y - camera.y()), z = (float) (pos.z - camera.z());
            float w = entity.getBbWidth() * 0.5f;
            if (!frustum.testAab(x - w, y, z - w, x + w, y + entity.getBbHeight(), z + w)) continue;
            var model = capture(current, entity, pos.x, pos.y, pos.z);
            if (model != null) live.add(model);
        }
        if (!live.isEmpty()) EntityIndicatorPlatform.drawModels(camera, live, EntityIndicatorPlatform.mainTarget());
    }

    public static void draw(GuiMap map, Entity actor, RenderTarget target) {
        if (!EarthClient.themed(map) || !NativeMapTerrain.active()
                || target != EntityIndicatorPlatform.mainTarget()) return;
        Frame<?> current = activeFrame();
        try {
            replaceActor(map, actor);
            if (current != null && current.map == map && !current.models.isEmpty()) {
                EntityIndicatorPlatform.drawModels(NativeMapTerrain.camera(), current.models.values(), target);
            }
        } finally {
            NativeMapTerrain.finishTerrain(map);
        }
        if (current != null && current.map == map && !current.models.isEmpty()) {
            MapEntityLayer.drawIndicators(NativeMapTerrain.camera(), current.models.values(), target);
        }
        NativeMapElementLayer.composite(target);
    }

    public static <G> void end(GuiMap map, G graphics) {
        if (frame != null && frame.map == map && frame.graphics == graphics) frame = null;
    }

    public static void close() {
        frame = null;
        MapEntityLayer.close();
        NativeMapElementLayer.close();
    }

    private static final class Frame<G> {
        private final GuiMap map;
        private final G graphics;
        private final ClientLevel level;
        private final float partialTicks;
        private final Map<UUID, EntityPreview.Model> models = new LinkedHashMap<>();
        private UUID actorId;
        private boolean liveDrawn;

        private Frame(GuiMap map, G graphics, ClientLevel level, float partialTicks) {
            this.map = map;
            this.graphics = graphics;
            this.level = level;
            this.partialTicks = partialTicks;
        }
    }
}
