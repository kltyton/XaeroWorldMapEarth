package io.github.kltyton.xaeroearth.client.render.map;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import io.github.kltyton.kltytonui.chunkmap.KuiMapDepthTarget;
import io.github.kltyton.kltytonui.chunkmap.KuiMapGlProgram;
import io.github.kltyton.kltytonui.chunkmap.KuiMapRenderState;
import io.github.kltyton.xaeroearth.client.chunkmap.MapCamera;
import com.mojang.blaze3d.pipeline.TextureTarget;
import net.minecraft.client.Minecraft;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL33;

/** Depth of field for the terrain and entities only. Never sample an attached color buffer. */
public final class MapFocusRenderer implements AutoCloseable {
    private KuiMapGlProgram program;
    private int triangle;
    private TextureTarget scratch;

    public void draw(RenderTarget target, KuiMapDepthTarget depth, MapCamera camera) {
        if (scratch == null || scratch.width != target.width || scratch.height != target.height) {
            try (var state = new KuiMapRenderState(null)) {
                if (scratch != null) scratch.destroyBuffers();
                scratch = new TextureTarget(target.width, target.height, false, Minecraft.ON_OSX);
            }
        }
        try (var state = new KuiMapRenderState(target, depth)) {
            int mapDepth = GL30.glGetFramebufferAttachmentParameteri(GL30.GL_DRAW_FRAMEBUFFER, GL30.GL_DEPTH_ATTACHMENT,
                    GL30.GL_FRAMEBUFFER_ATTACHMENT_OBJECT_NAME);
            if (program == null) {
                program = new KuiMapGlProgram("xaeroearth", "map_focus");
                triangle = GL30.glGenVertexArrays();
            }
            int read = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
            GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, scratch.frameBufferId);
            int active = GlStateManager._getActiveTexture();
            GlStateManager._activeTexture(GL13.GL_TEXTURE0);
            int prevTex0 = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            int prevSampler0 = GL11.glGetInteger(GL33.GL_SAMPLER_BINDING);
            GlStateManager._activeTexture(GL13.GL_TEXTURE1);
            int prevTex1 = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            int prevSampler1 = GL11.glGetInteger(GL33.GL_SAMPLER_BINDING);
            try {
                RenderSystem.disableDepthTest();
                RenderSystem.depthMask(false);
                RenderSystem.disableCull();
                RenderSystem.disableBlend();
                program.bind();
                program.matrix("ViewFromClip", camera.projectionMatrix().invert());
                program.vector("Lens", camera.mode().equals("street") ? 0 : camera.eyeOffset().length(),
                        (float) (camera.viewHeight() / camera.pixelsPerBlock()), 1, 0);
                GlStateManager._activeTexture(GL13.GL_TEXTURE0);
                GL33.glBindSampler(0, 0);
                GlStateManager._bindTexture(mapDepth);
                program.sampler("TerrainDepth", 0);
                GlStateManager._activeTexture(GL13.GL_TEXTURE1);
                GL33.glBindSampler(1, 0);
                GlStateManager._bindTexture(target.getColorTextureId());
                program.sampler("SceneColor", 1);
                GlStateManager._glBindVertexArray(triangle);
                GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);
                GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, scratch.frameBufferId);
                GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, target.frameBufferId);
                GL30.glBlitFramebuffer(0, 0, target.width, target.height, 0, 0, target.width, target.height,
                        GL11.GL_COLOR_BUFFER_BIT, GL11.GL_NEAREST);
            } finally {
                GlStateManager._activeTexture(GL13.GL_TEXTURE1);
                GlStateManager._bindTexture(prevTex1);
                GL33.glBindSampler(1, prevSampler1);
                GlStateManager._activeTexture(GL13.GL_TEXTURE0);
                GlStateManager._bindTexture(prevTex0);
                GL33.glBindSampler(0, prevSampler0);
                GlStateManager._activeTexture(active);
                GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, read);
                // The depth scope restores the original attachments on the target framebuffer.
                GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, target.frameBufferId);
            }
        }
    }

    @Override public void close() {
        if (scratch != null) { scratch.destroyBuffers(); scratch = null; }
        if (program == null) return;
        program.close();
        GL30.glDeleteVertexArrays(triangle);
        program = null;
    }
}
