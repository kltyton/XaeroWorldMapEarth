package io.github.kltyton.xaeroearth.client.render.entity;

import com.mojang.blaze3d.ProjectionType;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import io.github.kltyton.xaeroearth.client.chunkmap.MapCamera;
import io.github.kltyton.xaeroearth.client.integration.create.ContraptionBlockRender;
import io.github.kltyton.kltytonui.render.OutputTargets;
import java.util.Collection;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.EntityModelSet;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.object.skull.SkullModel;
import net.minecraft.client.renderer.blockentity.SkullBlockRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.ProjectionMatrixBuffer;
import net.minecraft.client.renderer.fog.FogRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.util.LightCoordsUtil;
import org.joml.Matrix4f;
import org.joml.FrustumIntersection;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Draws world-sized entity models into the current map's native render target. */
public final class MapEntityLayer {
    private static ProjectionMatrixBuffer projectionBuffer;
    private static FogRenderer fog;
    private static EntityModelSet headModels;
    private static SkullModel headWithHat, headWithoutHat;
    private static GpuTexture indicatorDepth;
    private static GpuTextureView indicatorDepthView;
    private static GpuTextureView indicatorColorView;

    private MapEntityLayer() { }

    public static boolean visible(MapCamera camera, EntityPreview.Model model) {
        var offset = Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(model.state()).getRenderOffset(model.state());
        float x = (float) (model.x() + offset.x() - camera.x());
        float y = (float) (model.y() + offset.y() - camera.y());
        float z = (float) (model.z() + offset.z() - camera.z());
        return EntityMapGeometry.visible(camera, x, y, z, model.state().boundingBoxWidth, model.state().boundingBoxHeight);
    }

    public static void draw(MapCamera camera, Collection<EntityPreview.Model> models, RenderTarget target) {
        drawModels(camera, models, target);
        drawIndicators(camera, models, target);
    }

    public static void drawModels(MapCamera camera, Collection<EntityPreview.Model> models, RenderTarget target) {
        drawPass(camera, models, target, false, java.util.List.of());
    }

    public static void drawContraptionBlocks(MapCamera camera, RenderTarget target, Collection<ContraptionBlockRender> blocks) {
        drawPass(camera, java.util.List.of(), target, false, blocks);
    }

    public static void drawIndicators(MapCamera camera, Collection<EntityPreview.Model> models, RenderTarget target) {
        if (models.stream().noneMatch(model -> model.state() instanceof AvatarRenderState)) return;
        if (indicatorColorView == null || indicatorColorView.texture() != target.getColorTexture()
                || indicatorDepth.getWidth(0) != target.width || indicatorDepth.getHeight(0) != target.height) {
            if (indicatorColorView != null) indicatorColorView.close();
            if (indicatorDepthView != null) indicatorDepthView.close();
            if (indicatorDepth != null) indicatorDepth.close();
            indicatorDepth = RenderSystem.getDevice().createTexture("KUI map indicator depth",
                    GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_COPY_DST,
                    com.mojang.blaze3d.textures.TextureFormat.DEPTH32, target.width, target.height, 1, 1);
            indicatorDepthView = RenderSystem.getDevice().createTextureView(indicatorDepth);
            // Keep depth-dependent framebuffer caches within the indicator's lifetime.
            indicatorColorView = RenderSystem.getDevice().createTextureView(target.getColorTexture());
        }
        RenderSystem.getDevice().createCommandEncoder().clearDepthTexture(indicatorDepth, 1);
        drawPass(camera, models, target, true, java.util.List.of());
    }

    private static void drawPass(MapCamera camera, Collection<EntityPreview.Model> models, RenderTarget target,
                                 boolean indicatorsOnly, Collection<ContraptionBlockRender> blocks) {
        if (models.isEmpty() && blocks.isEmpty()) return;
        Minecraft minecraft = Minecraft.getInstance();
        var previousProjection = RenderSystem.getProjectionMatrixBuffer();
        var previousProjectionType = RenderSystem.getProjectionType();
        var previousLights = RenderSystem.getShaderLights();
        var previousFog = RenderSystem.getShaderFog();
        var previousTarget = OutputTargets.rawCurrentTarget();
        var previousColor = RenderSystem.outputColorTextureOverride;
        var previousDepth = RenderSystem.outputDepthTextureOverride;
        var modelView = RenderSystem.getModelViewStack();
        modelView.pushMatrix();
        try {
            if (projectionBuffer == null) projectionBuffer = new ProjectionMatrixBuffer("kltytonui-map-entities");
            if (fog == null) fog = new FogRenderer();
            Matrix4f view = camera.viewMatrix();
            boolean zeroToOne = RenderSystem.getDevice().isZZeroToOne();
            Matrix4f projection = indicatorsOnly ? EntityMapGeometry.badgeProjection(camera, zeroToOne, false)
                    : camera.nativeForwardProjectionMatrix(zeroToOne);
            RenderSystem.setProjectionMatrix(projectionBuffer.getBuffer(projection),
                    !indicatorsOnly && camera.mode().equals("street") ? ProjectionType.PERSPECTIVE : ProjectionType.ORTHOGRAPHIC);
            modelView.identity();
            RenderSystem.setShaderFog(fog.getBuffer(FogRenderer.FogMode.NONE));
            minecraft.gameRenderer.getLighting().setupFor(Lighting.Entry.LEVEL);
            OutputTargets.setCurrent(target);
            RenderSystem.outputColorTextureOverride = indicatorsOnly ? indicatorColorView : target.getColorTextureView();
            RenderSystem.outputDepthTextureOverride = indicatorsOnly ? indicatorDepthView : target.getDepthTextureView();

            Vector3f eye = camera.eyeOffset();
            Quaternionf orientation = new Matrix4f(view).invert().getNormalizedRotation(new Quaternionf());
            CameraRenderState cameraState = new CameraRenderState();
            cameraState.initialized = true;
            cameraState.pos = new Vec3(camera.x() + eye.x, camera.y() + eye.y, camera.z() + eye.z);
            cameraState.orientation.set(orientation);
            cameraState.projectionMatrix.set(projection);
            cameraState.viewRotationMatrix.set(view).setTranslation(0, 0, 0);
            Vector3f forward = new Vector3f(eye).normalize().negate();
            cameraState.xRot = (float) Math.toDegrees(Math.atan2(-forward.y, Math.hypot(forward.x, forward.z)));
            cameraState.yRot = (float) Math.toDegrees(Math.atan2(-forward.x, forward.z));
            var nodes = minecraft.gameRenderer.getSubmitNodeStorage();
            var bufferSource = minecraft.renderBuffers().bufferSource();
            var dispatcher = minecraft.getEntityRenderDispatcher();
            for (var block : blocks) {
                var renderer = minecraft.getBlockEntityRenderDispatcher().getRenderer(block.entity());
                if (renderer == null) continue;
                PoseStack pose = new PoseStack();
                pose.mulPose(view);
                var origin = block.origin();
                pose.translate(origin.x - camera.x(), origin.y - camera.y(), origin.z - camera.z());
                pose.mulPose(block.rotation());
                var pos = block.entity().getBlockPos();
                pose.translate(pos.getX(), pos.getY(), pos.getZ());
                var state = renderer.createRenderState();
                renderer.extractRenderState(block.entity(), state, block.tick(), block.localEye(cameraState.pos), null);
                state.lightCoords = block.packedLight(minecraft.level);
                renderer.submit(state, pose, nodes, cameraState);
            }
            for (EntityPreview.Model model : models) {
                if (!visible(camera, model)) continue;
                if (EntityMapGeometry.containsEye(camera, cameraState.pos.x, cameraState.pos.y, cameraState.pos.z, model.x(), model.y(), model.z(), model.state().boundingBoxWidth, model.state().boundingBoxHeight)) continue;
                PoseStack pose = new PoseStack();
                if (!indicatorsOnly) pose.mulPose(view);
                double dx = model.x() - camera.x(), dy = model.y() - camera.y(), dz = model.z() - camera.z();
                model.state().distanceToCameraSq = cameraState.pos.distanceToSqr(model.x(), model.y(), model.z());
                if (!indicatorsOnly) {
                    dispatcher.submit(model.state(), cameraState, dx, dy, dz, pose, nodes);
                    continue;
                }
                if (!(model.state() instanceof AvatarRenderState avatar)) continue;
                var renderOffset = dispatcher.getRenderer(model.state()).getRenderOffset(model.state());
                double headX = model.x() + renderOffset.x(), headZ = model.z() + renderOffset.z();
                double headY = model.y() + renderOffset.y() + model.state().boundingBoxHeight + 0.35;
                var badge = EntityMapGeometry.badge(camera, headX, headY, headZ);
                if (badge == null) continue;
                float headScale = badge.z;
                pose.translate(badge.x, badge.y, -64);
                pose.mulPose(Axis.YP.rotationDegrees(180));
                pose.mulPose(Axis.XP.rotationDegrees(-15));
                pose.scale(-headScale, -headScale, headScale);
                SkullBlockRenderer.submitSkull(0, pose, nodes, LightCoordsUtil.FULL_BRIGHT, playerHead(minecraft, avatar.showHat),
                        SkullBlockRenderer.getPlayerSkinRenderType(avatar.skin.body().texturePath()), 0, null);
            }
            minecraft.gameRenderer.getFeatureRenderDispatcher().renderAllFeatures();
            bufferSource.endBatch();
        } finally {
            minecraft.gameRenderer.getLighting().setupFor(Lighting.Entry.ENTITY_IN_UI);
            RenderSystem.outputColorTextureOverride = previousColor;
            RenderSystem.outputDepthTextureOverride = previousDepth;
            OutputTargets.setCurrent(previousTarget);
            RenderSystem.setShaderFog(previousFog);
            RenderSystem.setShaderLights(previousLights);
            RenderSystem.setProjectionMatrix(previousProjection, previousProjectionType);
            modelView.popMatrix();
        }
    }

    public static void close() {
        if (indicatorColorView != null) { indicatorColorView.close(); indicatorColorView = null; }
        if (indicatorDepthView != null) { indicatorDepthView.close(); indicatorDepthView = null; }
        if (indicatorDepth != null) { indicatorDepth.close(); indicatorDepth = null; }
        if (projectionBuffer != null) { projectionBuffer.close(); projectionBuffer = null; }
        if (fog != null) { fog.close(); fog = null; }
        headModels = null; headWithHat = headWithoutHat = null;
    }

    private static SkullModel playerHead(Minecraft minecraft, boolean showHat) {
        EntityModelSet current = minecraft.getEntityModels();
        if (headModels != current) {
            headModels = current;
            headWithHat = new SkullModel(current.bakeLayer(ModelLayers.PLAYER_HEAD));
            headWithoutHat = new SkullModel(current.bakeLayer(ModelLayers.PLAYER_HEAD));
            headWithoutHat.root().getChild("head").getChild("hat").visible = false;
        }
        return showHat ? headWithHat : headWithoutHat;
    }
}
