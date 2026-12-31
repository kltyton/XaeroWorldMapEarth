#version 330
uniform sampler2D SurfaceColor;
uniform sampler2D SurfaceHeight;
uniform sampler2D Coverage;
layout(std140) uniform SurfaceParams { vec4 Grid; vec4 CoverageRegion; vec4 SurfaceOrigin; vec4 SurfaceExtra; vec4 SunLight; };
in vec3 localPosition;
flat in ivec2 outlineCell;
in float outlineDepth;
out vec4 fragColor;
vec4 litCell(ivec2 cell) {
    vec4 color = texelFetch(SurfaceColor, cell, 0);
    int lightRow = textureSize(SurfaceHeight, 0).y - int(Grid.y);
    vec4 encoded = texelFetch(SurfaceHeight, cell + ivec2(0, lightRow), 0);
    float blockLight = encoded.r;
    if (SurfaceExtra.x > 0.5) {
        uvec4 bytes = uvec4(round(encoded * 255.0));
        blockLight = uintBitsToFloat(bytes.r | (bytes.g << 8u) | (bytes.b << 16u) | (bytes.a << 24u));
    }
    // Xaero's mapped surface provides block light. An exposed sample uses full sky light.
    float light = mix(blockLight, 1.0, clamp(Grid.w, 0.0, 1.0));
    color.rgb = floor(color.rgb * light * 255.0 + 0.5) / 255.0;
    return color;
}
vec4 litSurface(vec2 uv) {
    ivec2 last = ivec2(Grid.xy) - 1;
    vec2 position = uv * Grid.xy - 0.5;
    ivec2 base = ivec2(floor(position));
    vec2 part = fract(position);
    vec4 a = litCell(clamp(base, ivec2(0), last));
    vec4 b = litCell(clamp(base + ivec2(1, 0), ivec2(0), last));
    vec4 c = litCell(clamp(base + ivec2(0, 1), ivec2(0), last));
    vec4 d = litCell(clamp(base + ivec2(1, 1), ivec2(0), last));
    return mix(mix(a, b, part.x), mix(c, d, part.x), part.y);
}
bool detailedAt(ivec2 cell) {
    ivec2 size = textureSize(Coverage, 0);
    return all(greaterThanEqual(cell, ivec2(0))) && all(lessThan(cell, size))
            && texelFetch(Coverage, cell, 0).r > 0.75;
}
bool mappedCoarseAt(vec2 worldXZ, ivec2 cell) {
    if (detailedAt(cell)) return false;
    ivec2 sampleCell = ivec2(floor((worldXZ - SurfaceOrigin.xz) / Grid.z));
    return all(greaterThanEqual(sampleCell, ivec2(0))) && all(lessThan(sampleCell, ivec2(Grid.xy)))
            && texelFetch(SurfaceColor, sampleCell, 0).a > 0.0;
}
bool touchesCoarseEdge(vec2 worldXZ, ivec2 cell, float overlap) {
    vec2 local = (worldXZ + CoverageRegion.xy) - vec2(cell) * 16.0;
    if (local.x < overlap && mappedCoarseAt(worldXZ - vec2(overlap, 0.0), cell - ivec2(1, 0))) return true;
    if (local.y < overlap && mappedCoarseAt(worldXZ - vec2(0.0, overlap), cell - ivec2(0, 1))) return true;
    if (local.x > 16.0 - overlap && mappedCoarseAt(worldXZ + vec2(overlap, 0.0), cell + ivec2(1, 0))) return true;
    return local.y > 16.0 - overlap && mappedCoarseAt(worldXZ + vec2(0.0, overlap), cell + ivec2(0, 1));
}
// Anchor the material grain to the same world lattice across pans and LOD changes.
// The origin is reduced on the CPU to keep neighboring blocks distinguishable far from spawn.
float grain(vec2 p, float scale) {
    uvec2 cell = uvec2(floor(mod(p, 65536.0) / scale));
    uint h = cell.x * 0x9e3779b9u + cell.y * 0x85ebca6bu;
    h = (h ^ (h >> 16u)) * 0x7feb352du;
    return float((h ^ (h >> 15u)) & 1023u) / 511.5 - 1.0;
}
float groundHeight(ivec2 at) {
    vec4 sampleHeight = texelFetch(SurfaceHeight, at, 0);
    if (SurfaceExtra.x > 0.5) {
        uvec4 bytes = uvec4(round(sampleHeight * 255.0));
        return uintBitsToFloat(bytes.r | (bytes.g << 8u) | (bytes.b << 16u) | (bytes.a << 24u));
    }
    return sampleHeight.r;
}
// The far surface has no block materials. Evaluate its local horizon from the GPU
// heightfield using the current sky direction. Do not bake the light into the cache.
float skyLight(vec3 normal, float water, float footprint) {
    if (SunLight.w < 0.5) return 1.0;
    vec2 sun = SunLight.xy;
    float direct = max(0.0, dot(normal.xy, sun));
    vec2 cell = (localPosition.xz - SurfaceOrigin.xz) / Grid.z;
    float visibility = 1.0;
    if (abs(sun.x) > 0.10 && Grid.z <= 32.0 && SunLight.z < 0.98) {
        float rise = sun.y * Grid.z / abs(sun.x);
        for (int i = 1; i <= 16; i *= 2) {
            ivec2 at = ivec2(floor(cell + vec2(sign(sun.x) * float(i), 0.0)));
            if (at.x < 0 || at.x >= int(Grid.x) || at.y < 0 || at.y >= int(Grid.y)) break;
            float dy = groundHeight(at) - (localPosition.y - SurfaceOrigin.y) - rise * float(i);
            visibility = min(visibility, 1.0 - smoothstep(0.35, 1.8 + footprint, dy));
        }
    }
    float lit = 0.76 + 0.54 * direct * visibility + 0.12 * water * visibility;
    return mix(lit, 0.89, SunLight.z);
}
float terrainLight(vec3 color, vec3 slope, float vertical, float footprint) {
    float shade = 0.72 + 0.28 * vertical;
    if (SurfaceExtra.z < 0.0) return shade;
    vec3 normal = slope * sign(slope.y) * inversesqrt(max(dot(slope, slope), 1e-24));
    float water = smoothstep(0.02, 0.16, color.b - max(color.r, color.g));
    float vegetation = smoothstep(0.01, 0.17, color.g - max(color.r, color.b));
    shade -= (1.0 - water) * dot(normal.xz, vec2(0.23, 0.16));
    vec2 p = localPosition.xz - SurfaceOrigin.xz + SurfaceExtra.zw;
    // Filter out frequencies smaller than a pixel instead of adding moving screen noise.
    float textureLight = grain(p, 16.0) * 0.055 * (1.0 - smoothstep(6.0, 19.0, footprint));
    textureLight += grain(p, 4.0) * 0.13 * (1.0 - smoothstep(2.0, 7.0, footprint));
    textureLight += grain(p, 1.0) * 0.09 * (1.0 - smoothstep(0.6, 1.7, footprint));
    float illumination = skyLight(normal, water, footprint);
    float contrast = mix(0.72, 1.0, smoothstep(0.35, 2.5, footprint));
    return shade * illumination * (1.0 + textureLight * contrast * (0.54 + vegetation - 0.32 * water));
}
void main() {
    // Derivatives are undefined after a non-uniform discard. Compute the pixel footprint
    // and slope while every lane of the fragment quad still participates.
    vec3 dx = dFdx(localPosition);
    vec3 dy = dFdy(localPosition);
    vec2 pixel = abs(dx.xz) + abs(dy.xz);
    float overlap = clamp(1.25 * max(pixel.x, pixel.y), 0.25, min(4.0, Grid.z));
    vec3 slope = cross(dy, dx);
    float vertical = abs(slope.y) * inversesqrt(max(dot(slope, slope), 1e-24));
    gl_FragDepth = gl_FragCoord.z;
    vec2 worldXZ = localPosition.xz;
    if (outlineCell.x >= 0) {
        // Sample the owner cell even when the rasterized edge lies exactly on its boundary.
        worldXZ = SurfaceOrigin.xz + (vec2(outlineCell) + 0.5) * Grid.z;
    }
    ivec2 cell = ivec2(floor((worldXZ + CoverageRegion.xy) / 16.0));
    // Keep the outer explored-map skirt (outlineCell.x >= 0) even on detailed border chunks so low
    // oblique camera angles never look through culled outer walls into hollow underground caves.
    if (outlineCell.x < 0 && detailedAt(cell)) {
        if (!touchesCoarseEdge(worldXZ, cell, overlap)) discard;
        // Leave the backing just inside the device's far depth plane.
        gl_FragDepth = SurfaceExtra.y > 0.5 ? 0.999999 : 0.000001;
    }
    if (outlineCell.x >= 0) {
        vec3 color = litCell(outlineCell).rgb;
        if (outlineDepth < 0.0) {
            fragColor = vec4(color * mix(1.0, 0.72, smoothstep(0.0, 1.0, -1.0 - outlineDepth)), 1.0);
            return;
        }
        vec3 rock = vec3(0.25, 0.24, 0.22) * mix(0.55, 1.0, clamp(Grid.w, 0.0, 1.0));
        fragColor = vec4(mix(color * 0.67, rock, smoothstep(0.0, 0.65, outlineDepth)), 1.0);
        return;
    }
    vec4 color = litSurface((localPosition.xz - SurfaceOrigin.xz) / (Grid.xy * Grid.z));
    if (color.a == 0.0) discard;
    float shade = terrainLight(color.rgb / color.a, slope, vertical, max(pixel.x, pixel.y));
    // Unmapped texels carry zero RGB. Recover mapped color from the filtered coverage at shorelines.
    fragColor = vec4((color.rgb / color.a) * shade, 1.0);
}
