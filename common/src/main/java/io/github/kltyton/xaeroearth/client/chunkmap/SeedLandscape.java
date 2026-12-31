package io.github.kltyton.xaeroearth.client.chunkmap;

import net.minecraft.core.Holder;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;

/** World-aligned display estimates for terrain not present in the local records. */
final class SeedLandscape {
    private SeedLandscape() {}

    static long sample(Holder<Biome> type, int x, int z, int sea, float height, float erosion, long seed) {
        Biome biome = type.value();
        float broad = noise(seed, x, z, 6);
        float grove = noise(seed + 1, x, z, 4);
        float fine = noise(seed + 2, x, z, 2);
        boolean mountain = type.is(BiomeTags.IS_MOUNTAIN);
        float rugged = clamp(0.34f - erosion * 0.6f + (mountain ? 0.3f : 0));
        float relief = (broad * 7f + grove * 3.5f + fine * 1.6f) * (0.22f + rugged);
        float y = height + relief;
        boolean ocean = type.is(BiomeTags.IS_OCEAN);
        boolean river = type.is(BiomeTags.IS_RIVER);
        if (ocean || river || y < sea - 3f) {
            float depth = Math.max(sea - y, (ocean ? 8 : 3) + broad * 3 + grove);
            int shallow = mix(biome.getWaterColor(), 0x86a9a0, 0.3f);
            int deep = mix(biome.getWaterColor(), 0x173460, 0.28f);
            int water = mix(shallow, deep, clamp(depth / 11f));
            return preview(sea - 1, 0, tone(water, 0.88f - 0.31f * clamp(depth / 23f)
                    + 0.04f * broad + 0.026f * grove + 0.015f * fine));
        }

        boolean pine = type.is(BiomeTags.IS_TAIGA);
        boolean forest = pine || type.is(BiomeTags.IS_FOREST) || type.is(BiomeTags.IS_JUNGLE);
        boolean cherry = type.is(Biomes.CHERRY_GROVE);
        boolean cold = biome.getBaseTemperature() < 0.15f;
        float canopy = clamp((forest || cherry ? 0.82f : 0.03f) + broad * 0.17f + grove * 0.34f + fine * 0.24f);
        int color;
        int cover = 0;
        if (type.is(BiomeTags.IS_BADLANDS)) {
            color = mix(0xb66a42, 0xd49669, clamp(0.4f + 0.3f * broad + ((int) y & 7) * 0.04f));
        } else if (type.is(Biomes.DESERT) || type.is(BiomeTags.IS_BEACH)) {
            color = mix(0xc4ae78, 0xe5dcae, 0.58f + 0.28f * broad + 0.14f * grove);
        } else {
            int grass = mix(biome.getGrassColor(x, z), 0x617748, 0.48f);
            int leaf = cherry ? 0xd48ba6 : mix(biome.getFoliageColor(), pine ? 0x34554a : 0x294925, 0.5f);
            color = mix(grass, tone(leaf, 0.79f + 0.18f * fine), canopy);
            if (forest || cherry) {
                cover = (pine ? 64 : 0) | (cold ? 128 : 0) | Math.round(63 * canopy);
                y += canopy * (pine ? 7 : 5);
            }
            float stone = mountain ? clamp((y - 97 + 18 * broad + 9 * grove) / 26) : 0;
            color = mix(color, 0x92908c, stone);
            float snow = cold ? 1 - canopy * (pine ? 0.64f : 0.22f)
                    : mountain ? clamp((y - 136 + 11 * broad + 8 * grove + 5 * fine) / 16f) : 0f;
            color = mix(color, 0xe4eaed, snow);
            if (!cold) color = mix(color, 0xc7bd90, clamp((sea + 1 - y + grove) * 0.45f));
        }
        float light = 0.86f + 0.075f * broad + 0.08f * grove + 0.075f * fine;
        return preview(Math.max(sea, Math.min(319, Math.round(y))), cover, tone(color, light));
    }

    private static long preview(int height, int cover, int color) {
        long sample = OverviewGrid.pack(height, color);
        // The alpha byte is private to seed tiles. All published map texels are opaque.
        return (sample & ~0xff000000L) | (long) cover << 24;
    }

    /** Resolve crowns on the block grid after interpolation of the underlying climate lattice. */
    static int crown(long seed, int x, int z, int cover) {
        boolean pine = (cover & 64) != 0;
        int size = pine ? 6 : 7;
        int gx = Math.floorDiv(x, size), gz = Math.floorDiv(z, size);
        int dx = Math.floorMod(x, size), dz = Math.floorMod(z, size);
        int best = 0;
        // Only the two nearest sites on each axis can reach this column.
        int ox = dx < size / 2 ? -1 : 1, oz = dz < size / 2 ? -1 : 1;
        for (int i = 0; i < 4; i++) {
            int sx = (i & 1) * ox, sz = (i >> 1) * oz;
            long h = scramble(seed, gx + sx, gz + sz);
            if ((h & 63) >= (cover & 63)) continue;
            int ax = Math.abs(dx - (sx * size + (int) ((h >>> 8 & 255) * size >> 8)));
            int az = Math.abs(dz - (sz * size + (int) ((h >>> 24 & 255) * size >> 8)));
            int ring = Math.max(ax, az);
            if (ring > 2 || ax + az > 3 && (pine || (h & 128) == 0)) continue;
            int height = (pine ? 10 - ring * 2 : 6 - ring / 2) + (int) (h >>> 16 & 3);
            best = Math.max(best, height);
        }
        return best;
    }

    private static float noise(long seed, int x, int z, int shift) {
        int ix = x >> shift, iz = z >> shift, size = 1 << shift;
        float u = (x & (size - 1)) / (float) size, v = (z & (size - 1)) / (float) size;
        u *= u * (3f - 2f * u);
        v *= v * (3f - 2f * v);
        float a = hash(seed, ix, iz), b = hash(seed, ix + 1, iz);
        float c = hash(seed, ix, iz + 1), d = hash(seed, ix + 1, iz + 1);
        return (a + (b - a) * u) * (1 - v) + (c + (d - c) * u) * v;
    }

    private static float hash(long seed, int x, int z) {
        return (scramble(seed, x, z) >> 40) * 0x1.0p-23f;
    }

    private static long scramble(long seed, int x, int z) {
        long n = seed ^ ((long) x * 0x9e3779b97f4a7c15L + (long) z * 0xc2b2ae3d27d4eb4fL);
        n = (n ^ (n >>> 30)) * 0xbf58476d1ce4e5b9L;
        n = (n ^ (n >>> 27)) * 0x94d049bb133111ebL;
        return n ^ (n >>> 31);
    }

    private static float clamp(float v) { return Math.max(0f, Math.min(1f, v)); }

    private static int mix(int a, int b, float t) {
        int w = Math.round(t * 256), s = 256 - w;
        return (((a & 0xff00ff) * s + (b & 0xff00ff) * w) >>> 8 & 0xff00ff)
                | (((a & 0xff00) * s + (b & 0xff00) * w) >>> 8 & 0xff00);
    }

    private static int tone(int rgb, float factor) {
        return Math.min(255, (int) ((rgb >> 16 & 255) * factor)) << 16
                | Math.min(255, (int) ((rgb >> 8 & 255) * factor)) << 8
                | Math.min(255, (int) ((rgb & 255) * factor));
    }
}
