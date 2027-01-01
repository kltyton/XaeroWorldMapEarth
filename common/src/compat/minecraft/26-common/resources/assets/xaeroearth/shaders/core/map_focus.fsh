#version 330
layout(std140) uniform MapFocusParameters {
    mat4 ViewFromClip;
    vec4 Lens;
};
uniform sampler2D SceneColor;
uniform sampler2D TerrainDepth;
in vec2 uv;
out vec4 fragColor;

float viewDepth(float z) {
    vec4 p = ViewFromClip * vec4(0.0, 0.0, mix(z * 2.0 - 1.0, z, Lens.w), 1.0);
    return -p.z / max(1e-9, p.w);
}

void main() {
    vec2 size = vec2(textureSize(SceneColor, 0));
    vec2 halfPixel = 0.5 / size;
    vec4 original = texture(SceneColor, uv);
    float z = texture(TerrainDepth, uv).r;
    if (z == Lens.z) { fragColor = original; return; }
    float d = viewDepth(z);
    float amount;
    float tolerance;
    if (Lens.x > 0.0) {
        float span = max(Lens.y, 1.0);
        // Keep the focus plane fixed at the orbit pivot as villagers or foliage cross the frame.
        float offset = max(abs(d - Lens.x) / span, abs(uv.y - 0.5) * 0.86);
        amount = smoothstep(0.085, 0.44, offset);
        tolerance = span * 0.09;
    } else {
        float center = texture(TerrainDepth, vec2(0.5)).r;
        float focus = center == Lens.z ? 24.0 : viewDepth(center);
        amount = smoothstep(0.10, 0.85, abs(1.0 - focus / max(0.05, d)));
        tolerance = max(0.5, d * 0.3);
    }
    float radius = min(14.0, size.y * 0.0095) * amount;
    if (radius < 0.65) { fragColor = original; return; }
    vec4 total = original;
    float weight = 1.0;
    vec2 direction = vec2(1, 0);
    for (int i = 0; i < 24; ++i) {
        direction = mat2(-0.737369, 0.675490, -0.675490, -0.737369) * direction;
        vec2 p = clamp(uv + direction * (radius * sqrt((float(i) + 0.5) / 24.0)) / size, halfPixel, 1.0 - halfPixel);
        float sampleZ = texture(TerrainDepth, p).r;
        float w = sampleZ == Lens.z ? 0.0 : 1.0 - smoothstep(tolerance, tolerance * 2.0, d - viewDepth(sampleZ));
        total += w * texture(SceneColor, p);
        weight += w;
    }
    fragColor = total / weight;
}
