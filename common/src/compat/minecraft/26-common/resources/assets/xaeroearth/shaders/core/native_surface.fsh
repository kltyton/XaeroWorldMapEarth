#version 330
uniform sampler2D SurfaceColor;
uniform sampler2D SurfaceHeight;
uniform sampler2D Coverage;
layout(std140) uniform SurfaceParams { vec4 Grid; vec4 CoverageRegion; vec4 SurfaceOrigin; vec4 SurfaceExtra; vec4 SunLight; vec4 SurfaceView; };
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
// Sample the same height field on both sides of a patch boundary. An empty
// texel must not cast a shadow on a mapped cave mouth or on a world border.
float neighborHeight(ivec2 at, float fallback) {
    if (any(lessThan(at, ivec2(0))) || any(greaterThanEqual(at, ivec2(Grid.xy)))) return fallback;
    if (texelFetch(SurfaceColor, at, 0).a < 0.01) return fallback;
    return groundHeight(at);
}

// Relief, sky occlusion and a soft directional horizon over every surface LOD.
// Colors are relit in the fragment pass, so weather and time never invalidate tiles.
vec3 landscape(vec3 base, vec2 xz, float footprint, float face) {
    if (SunLight.w < 0.5) return base;
    vec2 grid = (xz - SurfaceOrigin.xz) / Grid.z;
    ivec2 at = clamp(ivec2(floor(grid)), ivec2(0), ivec2(Grid.xy) - 1);
    float h = groundHeight(at);
    float west = neighborHeight(at - ivec2(1, 0), h);
    float east = neighborHeight(at + ivec2(1, 0), h);
    float north = neighborHeight(at - ivec2(0, 1), h);
    float south = neighborHeight(at + ivec2(0, 1), h);
    float rain = SunLight.z;
    float day = smoothstep(0.18, 0.89, Grid.w);
    float dusk = (1.0 - smoothstep(0.03, 0.53, SunLight.y)) * (1.0 - rain) * day;
    float blue = (base.b - base.r) / max(0.055, base.b);
    float water = smoothstep(0.21, 0.54, blue) * smoothstep(-0.06, 0.08, base.b - base.g);
    float scale = max(1.0, Grid.z / min(4.0, 1.0 + Grid.z * 0.045));
    vec2 gradient = vec2(west - east, north - south) / (2.0 * scale);
    vec3 normal = normalize(vec3(gradient.x, 1.0, gradient.y));
    vec3 light = vec3(SunLight.xy, 0.0);
    float sky = 1.0 - 0.32 * smoothstep(0.05, 2.8, (west + east + north + south - 4.0 * h) / scale);
    float visibility = 1.0;
    float lateral = abs(light.x);
    if (lateral > 0.04 && rain < 0.995) {
        float rise = light.y * scale / lateral;
        float horizon = 0.0;
        int direction = light.x < 0.0 ? -1 : 1;
        for (int i = 1; i <= 32; i *= 2) {
            float offset = float(i);
            if (offset * rise > 384.0) break;
            float height = i == 1 ? (direction < 0 ? west : east)
                    : neighborHeight(at + ivec2(direction * i, 0), h);
            float over = height - h - offset * rise;
            horizon = max(horizon, smoothstep(0.05, 0.85 + scale * (0.58 + 0.18 * offset), over));
        }
        visibility = 1.0 - horizon * smoothstep(0.04, 0.15, lateral);
    }
    vec3 skyColor = mix(vec3(0.46, 0.55, 0.81), vec3(0.62, 0.71, 0.83), day);
    vec3 sunColor = mix(vec3(0.35, 0.48, 0.78), vec3(1.10, 1.00, 0.82), day);
    sunColor = mix(sunColor, vec3(1.36, 0.62, 0.24), dusk);
    float diffuse = max(0.0, dot(normal, light));
    float cloud = 1.0 - rain * 0.94;
    float sun = visibility * (0.21 + 0.46 * diffuse) * cloud;
    vec3 ambient = skyColor * (0.66 + 0.19 * normal.y) * sky;
    ambient = mix(ambient, vec3(0.77, 0.82, 0.87) * sky, rain);
    vec3 color = base * (ambient + sunColor * sun);
    if (water > 0.0) {
        vec3 eye = normalize(SurfaceView.xyz);
        vec2 p = xz - SurfaceOrigin.xz + vec2(max(SurfaceExtra.z, -SurfaceExtra.z - 1.0), SurfaceExtra.w);
        float wave = sin(dot(p, vec2(0.1534, 0.09587)) + SurfaceView.w * 57.0)
                + sin(dot(p, vec2(0.05752, -0.11505)) - SurfaceView.w * 41.0);
        wave *= 1.0 - smoothstep(3.0, 21.0, footprint);
        vec3 ripple = normalize(vec3(0.035 * wave, 1.0, 0.019 * wave));
        float fresnel = pow(1.0 - clamp(dot(eye, ripple), 0.0, 1.0), 3.0);
        float highlight = pow(max(dot(reflect(-light, ripple), eye), 0.0), 24.0);
        vec3 reflected = mix(vec3(0.15, 0.35, 0.59), vec3(0.98, 0.52, 0.26), dusk);
        reflected = mix(reflected, vec3(0.43, 0.50, 0.59), rain) * Grid.w;
        vec3 lake = mix(base * vec3(0.66, 0.87, 1.01), reflected, 0.23 + 0.51 * fresnel);
        lake *= (0.67 + 0.36 * visibility + 0.027 * wave) * sky;
        lake += sunColor * (0.58 * highlight + 0.036) * cloud * visibility * Grid.w;
        color = mix(color, lake, water * face);
    }
    // Roll off bright snow and sand without clipping the highlights.
    vec3 highlights = max(color - 0.78, vec3(0.0));
    return min(color, vec3(0.78)) + highlights / (1.0 + 4.3 * highlights);
}
float terrainLight(vec3 color, vec3 slope, float vertical, float footprint) {
    float shade = 0.72 + 0.28 * vertical;
    if (SurfaceExtra.z < 0.0) return shade;
    vec3 normal = slope * sign(slope.y) * inversesqrt(max(dot(slope, slope), 1e-24));
    float water = smoothstep(0.02, 0.16, color.b - max(color.r, color.g));
    float vegetation = smoothstep(0.01, 0.17, color.g - max(color.r, color.b));
    if (SunLight.w < 0.5) shade -= (1.0 - water) * dot(normal.xz, vec2(0.23, 0.16));
    vec2 p = localPosition.xz - SurfaceOrigin.xz + SurfaceExtra.zw;
    // Filter out frequencies smaller than a pixel instead of adding moving screen noise.
    float textureLight = grain(p, 16.0) * 0.055 * (1.0 - smoothstep(6.0, 19.0, footprint));
    textureLight += grain(p, 4.0) * 0.13 * (1.0 - smoothstep(2.0, 7.0, footprint));
    textureLight += grain(p, 1.0) * 0.09 * (1.0 - smoothstep(0.6, 1.7, footprint));
    float contrast = mix(0.72, 1.0, smoothstep(0.35, 2.5, footprint));
    return shade * (1.0 + textureLight * contrast * (0.54 + vegetation - 0.32 * water));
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
        vec3 color = landscape(litCell(outlineCell).rgb, worldXZ, max(pixel.x, pixel.y), 0.0);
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
    vec3 albedo = color.rgb / color.a;
    fragColor = vec4(landscape(albedo * shade, worldXZ, max(pixel.x, pixel.y), vertical), 1.0);
}
