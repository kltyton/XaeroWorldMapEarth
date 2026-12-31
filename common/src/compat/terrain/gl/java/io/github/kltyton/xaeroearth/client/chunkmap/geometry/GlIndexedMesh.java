package io.github.kltyton.xaeroearth.client.chunkmap.geometry;

/** A zero handle identifies an unmodified triangle mesh owned by KUI or another renderer. */
public interface GlIndexedMesh {
    int earth$quadIndices();
    void earth$quadIndices(int buffer);
}
