package io.github.kltyton.xaeroearth.client.chunkmap;

import com.mojang.logging.LogUtils;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;

/** Display-only climate samples. No chunk, block, structure or world-generation requests. */
public final class SeedPreview implements AutoCloseable {
    private static final int SIDE = 32;
    private record Key(int x, int z, int stride) {
        int span() { return SIDE * stride; }
        double distance(MapFootprint v) {
            double dx = x + span() / 2 - v.x, dz = z + span() / 2 - v.z;
            return dx * dx + dz * dz;
        }
    }
    public static final class Tile {
        private final Key key;
        private final long[] values;
        private final long seed;
        private Tile(Key key, long[] values, long seed) { this.key = key; this.values = values; this.seed = seed; }
    }

    private record Sampler(MultiNoiseBiomeSource biomes, Climate.Sampler climate, int sea, long seed) {
        long sample(int x, int z) {
            var p = climate.sample(x >> 2, sea >> 2, z >> 2);
            var biome = biomes.getNoiseBiome(new Climate.TargetPoint(p.temperature(), p.humidity(),
                    p.continentalness(), p.erosion(), 0L, p.weirdness()));
            // The vertical depth gradient is evaluated at the quart origin. Final density,
            // trees and carvers are unknown. Keep this relief strictly inside the preview.
            float surface = (sea & ~3) + p.depth() * (128f / 10000f);
            return SeedLandscape.sample(biome, x, z, sea, surface, p.erosion() * 0.0001f, seed);
        }
    }

    private final CompletableFuture<Sampler> source;
    private final ThreadPoolExecutor workers = (ThreadPoolExecutor) Executors.newFixedThreadPool(
            Math.max(1, Math.min(6, Runtime.getRuntime().availableProcessors() / 3)), task -> {
                var thread = new Thread(task, "Earth seed preview");
                thread.setDaemon(true);
                return thread;
            });
    private final LinkedHashMap<Key, Tile> cache = new LinkedHashMap<>(512, 0.75f, true);
    private final ConcurrentLinkedQueue<Tile> ready = new ConcurrentLinkedQueue<>();
    private final Set<Key> running = ConcurrentHashMap.newKeySet();
    private final AtomicBoolean failed = new AtomicBoolean();
    private volatile Set<Key> wanted = Set.of();
    private MapFootprint planned;
    private long nextPlan;
    private record Plan(List<Key> order, Set<Key> keys) { }
    private CompletableFuture<Plan> pendingPlan;
    private List<Tile> visibleTiles;
    private boolean trimPending;

    public SeedPreview(Minecraft mc) {
        var server = mc.getSingleplayerServer();
        source = server == null ? CompletableFuture.completedFuture(null) : server.submit(() -> {
            if (server.isStopped() || server.isPublished()) return null;
            var world = server.getLevel(Level.OVERWORLD);
            if (world == null) return null;
            var terrain = world.getChunkSource();
            var generator = terrain.getGenerator();
            if (!(generator.getBiomeSource() instanceof MultiNoiseBiomeSource noise)) return null;
            return new Sampler(noise, terrain.randomState().sampler(), generator.getSeaLevel(), world.getSeed());
        }).exceptionally(error -> { fail(error); return null; });
    }

    private void fail(Throwable error) {
        if (failed.compareAndSet(false, true)) LogUtils.getLogger().warn("Earth could not sample local climate", error);
    }

    public boolean update(MapFootprint view) {
        boolean changed = false;
        for (Tile tile; (tile = ready.poll()) != null;) {
            cache.put(tile.key, tile);
            visibleTiles = null;
            trimPending = true;
            running.remove(tile.key);
            changed |= wanted.contains(tile.key);
        }
        if (trimPending && cache.size() > 3072) {
            trimPending = false;
            var it = cache.keySet().iterator();
            while (it.hasNext() && cache.size() > 3072) if (!wanted.contains(it.next())) it.remove();
        }
        var sampler = source.getNow(null);
        if (sampler == null || failed.get()) return changed;
        long now = System.nanoTime();
        // Build frustum candidates and their priority order outside Xaero's render lock.
        // At most one plan is outstanding. Do not queue a task for every tile on every wheel event.
        if (pendingPlan != null && pendingPlan.isDone()) {
            Plan next = pendingPlan.join();
            pendingPlan = null;
            if (!next.keys.equals(wanted)) {
                wanted = next.keys;
                trimPending = true;
                workers.getQueue().clear();
                var parents = new ConcurrentHashMap<Key, Tile>();
                var missing = new ArrayList<Key>();
                for (Key key : next.order) {
                    Tile hit = cache.get(key);
                    if (hit != null) { parents.put(key, hit); changed = true; }
                    else missing.add(key);
                }
                var cursor = new AtomicInteger();
                for (int i = 0; i < Math.min(workers.getCorePoolSize(), missing.size()); i++) {
                    workers.execute(() -> {
                        while (wanted == next.keys && !failed.get() && !Thread.currentThread().isInterrupted()) {
                            int index = cursor.getAndIncrement();
                            if (index >= missing.size()) return;
                            sample(sampler, missing.get(index), parents);
                        }
                    });
                }
            }
        }
        if (pendingPlan == null && !view.sameView(planned) && now >= nextPlan) {
            nextPlan = now + 40_000_000L;
            planned = view;
            visibleTiles = null;
            pendingPlan = CompletableFuture.supplyAsync(() -> plan(view));
        }
        return changed;
    }

    private static Plan plan(MapFootprint view) {
        long extent = Math.max(view.right - view.left, view.bottom - view.top);
        // Resolve roughly one climate point per final surface texel. A coarse pass fills
        // newly exposed areas first, independently of the final sampling resolution.
        int stride = 4;
        while (stride < 65536 && (extent > stride * 1280L || stride * view.scale() < 0.45)) stride *= 2;
        var plan = new ArrayList<Key>();
        for (int scale : new int[]{stride * 8, stride * 4, stride * 2, stride}) {
            int span = SIDE * scale;
            for (long z = Math.floorDiv(view.top, span) * span; z < view.bottom; z += span)
                for (long x = Math.floorDiv(view.left, span) * span; x < view.right; x += span) {
                    if (view.visible(x, z, span)) plan.add(new Key((int) x, (int) z, scale));
                }
        }
        plan.sort(Comparator.comparingInt(Key::stride).reversed().thenComparingDouble(key -> key.distance(view)));
        return new Plan(plan, Set.copyOf(plan));
    }

    private void sample(Sampler sampler, Key key, ConcurrentHashMap<Key, Tile> parents) {
        if (failed.get() || !wanted.contains(key) || !running.add(key)) return;
        boolean published = false;
        try {
            int span = key.span() * 2;
            Tile parent = parents.get(new Key(Math.floorDiv(key.x, span) * span,
                    Math.floorDiv(key.z, span) * span, key.stride * 2));
            long[] values = new long[SIDE * SIDE];
            for (int z = 0; z < SIDE; z++) {
                if (!wanted.contains(key) || Thread.currentThread().isInterrupted()) return;
                for (int x = 0; x < SIDE; x++) {
                    int wx = key.x + key.stride * x;
                    int wz = key.z + key.stride * z;
                    if (parent != null && ((x | z) & 1) == 0) {
                        int px = (wx - parent.key.x) / parent.key.stride;
                        int pz = (wz - parent.key.z) / parent.key.stride;
                        values[z * SIDE + x] = parent.values[pz * SIDE + px];
                    } else values[z * SIDE + x] = sampler.sample(wx, wz);
                }
            }
            Tile tile = new Tile(key, values, sampler.seed);
            parents.put(key, tile);
            ready.add(tile);
            published = true;
        } catch (RuntimeException ex) { fail(ex); }
        finally { if (!published) running.remove(key); }
    }

    public boolean empty() { return cache.isEmpty(); }

    public List<Tile> snapshot() {
        if (visibleTiles != null) return visibleTiles;
        var tiles = new ArrayList<Tile>();
        if (planned == null) return tiles;
        // Retain overlapping samples from the old zoom until the new level actually arrives.
        for (Tile tile : cache.values()) {
            Key k = tile.key;
            if (planned.visible(k.x, k.z, k.span())) tiles.add(tile);
        }
        tiles.sort(Comparator.comparingInt(tile -> tile.key.stride));
        return visibleTiles = List.copyOf(tiles);
    }

    // Resolve each missing cell once, preferring the finest available sample.
    public static BitSet paint(List<Tile> tiles, long left, long top, int step, int width, int depth,
                               byte[] rgba, int[] heights, byte[] steps, AtomicBoolean obsolete) {
        var predictions = new BitSet();
        if (tiles.isEmpty()) return predictions;
        byte[] crowns = step <= 2 ? new byte[width * depth] : null;
        for (var tile : tiles) {
            if (obsolete.get()) throw new CancellationException();
            Key k = tile.key;
            long offsetX = k.x - left, offsetZ = k.z - top;
            int endX = (int) Math.min(width, Math.floorDiv(offsetX + k.span() + step - 1, step));
            int endZ = (int) Math.min(depth, Math.floorDiv(offsetZ + k.span() + step - 1, step));
            for (int z = (int) Math.max(0, Math.floorDiv(offsetZ + step - 1, step)); z < endZ; z++)
                for (int x = (int) Math.max(0, Math.floorDiv(offsetX + step - 1, step)); x < endX; x++) {
                    int dst = z * width + x;
                    if (steps[dst] != 0) continue;
                    long wx = left + x * (long) step, wz = top + z * (long) step;
                    if (wx < -30000000 || wx >= 30000000 || wz < -30000000 || wz >= 30000000) continue;
                    int sx = (int) ((wx - k.x) / k.stride), sz = (int) ((wz - k.z) / k.stride);
                    long value = tile.values[sz * SIDE + sx];
                    if (crowns != null && k.stride == 4) crowns[dst] = (byte) (value >>> 24);
                    predictions.set(dst);
                    heights[dst] = (int) (value >> 32);
                    steps[dst] = (byte) Math.min(127, Math.max(step, k.stride));
                    rgba[4 * dst] = (byte) (value >> 16);
                    rgba[4 * dst + 1] = (byte) (value >> 8);
                    rgba[4 * dst + 2] = (byte) value;
                    rgba[4 * dst + 3] = -1;
                }
        }
        // Continental scales undersample biomes. Filter across tile seams, but never
        // include or overwrite real terrain, unfilled cells or the world border.
        if (step >= 512 && !predictions.isEmpty()) {
            smoothOverview(predictions, width, depth, rgba, heights, step >= 4096 ? 3 : 1, obsolete);
        }
        if (step < 4 && !predictions.isEmpty()) interpolate(predictions, left, top, step, width, depth, rgba, heights, steps, obsolete);
        if (crowns != null) {
            long seed = tiles.get(0).seed;
            for (int n = predictions.nextSetBit(0); n >= 0; n = predictions.nextSetBit(n + 1)) {
                if ((n & 4095) == 0 && obsolete.get()) throw new CancellationException();
                int cover = Byte.toUnsignedInt(crowns[n]);
                if ((cover & 63) == 0) continue;
                int x = (int) left + (n % width) * step, z = (int) top + (n / width) * step;
                int h = SeedLandscape.crown(seed, x, z, cover);
                int average = ((cover & 63) * ((cover & 64) != 0 ? 7 : 5) + 31) / 63;
                int relief = h - average;
                heights[n] += Math.round(relief * (step == 1 ? 0.8f : 0.52f));
                float light = h == 0 ? 0.58f : 0.69f + h * 0.027f;
                for (int c = 0; c < 3; c++) {
                    int value = Byte.toUnsignedInt(rgba[4 * n + c]);
                    if (h > 7 && (cover & 128) != 0) value = (value + 231) / 2;
                    rgba[4 * n + c] = (byte) Math.min(255, Math.round(value * light));
                }
            }
        }
        if (!predictions.isEmpty() && predictions.cardinality() < width * depth) blendEdges(predictions, width, depth, step, rgba, heights, steps, obsolete);
        return predictions;
    }

    private static void smoothOverview(BitSet predicted, int width, int depth, byte[] rgba, int[] heights,
                                       int passes, AtomicBoolean obsolete) {
        // In-place separable binomial filter. Keep the unfiltered previous sample.
        for (int axis = 0; axis < passes * 2; axis++) {
            int stride = (axis & 1) == 0 ? 1 : width;
            int count = (axis & 1) == 0 ? width : depth;
            int lines = (axis & 1) == 0 ? depth : width;
            for (int line = 0; line < lines; line++) {
                if (obsolete.get()) throw new CancellationException();
                int i = stride == 1 ? line * width : line;
                int r = 0, g = 0, b = 0, h = 0;
                boolean previous = false;
                for (int j = 0; j < count; j++, i += stride) {
                    if (!predicted.get(i)) {
                        previous = false;
                        continue;
                    }
                    int src = i * 4, next = src + stride * 4;
                    int red = rgba[src] & 255, green = rgba[src + 1] & 255, blue = rgba[src + 2] & 255;
                    int height = heights[i];
                    if (previous && j + 1 < count && predicted.get(i + stride)) {
                        rgba[src] = (byte) ((r + 2 * red + (rgba[next] & 255) + 2) >> 2);
                        rgba[src + 1] = (byte) ((g + 2 * green + (rgba[next + 1] & 255) + 2) >> 2);
                        rgba[src + 2] = (byte) ((b + 2 * blue + (rgba[next + 2] & 255) + 2) >> 2);
                        heights[i] = (h + 2 * height + heights[i + stride] + 2) >> 2;
                    }
                    r = red;
                    g = green;
                    b = blue;
                    h = height;
                    previous = true;
                }
            }
        }
    }

    // Climate points live on a four-block lattice. Resolve intermediate cells along
    // each axis, including tile borders, without using an unfilled or genuine neighbor.
    private static void interpolate(BitSet predicted, long left, long top, int step, int width, int depth,
                                    byte[] rgba, int[] heights, byte[] steps, AtomicBoolean obsolete) {
        int span = 4 / step;
        for (int axis = 0; axis < 2; axis++) {
            int offset = axis == 0 ? 1 : width;
            int first = (int) Math.floorMod((axis == 0 ? left : top) / step, span);
            for (int z = 0; z < depth; z++) {
                if (obsolete.get()) throw new CancellationException();
                if (axis == 0 && (top + z * (long) step & 3) != 0) continue;
                for (int x = 0; x < width; x++) {
                    int pos = axis == 0 ? x : z;
                    int d = (pos + first) & (span - 1);
                    if (d == 0 || pos < d || pos - d + span >= (axis == 0 ? width : depth)) continue;
                    int n = z * width + x, a = n - d * offset, b = a + span * offset;
                    if (!predicted.get(n) || steps[n] != 4 || !predicted.get(a) || !predicted.get(b)
                            || steps[a] != 4 || steps[b] != 4) continue;
                    float t = d / (float) span;
                    heights[n] = Math.round(heights[a] + t * (heights[b] - heights[a]));
                    for (int k = 0; k < 3; k++)
                        rgba[n * 4 + k] = blend(rgba[a * 4 + k], Byte.toUnsignedInt(rgba[b * 4 + k]), t);
                }
            }
        }
    }

    /** Extend the observed shoreline and relief into the preview, without modifying any known cell. */
    private static void blendEdges(BitSet predicted, int width, int depth, int step, byte[] rgba, int[] heights,
                                   byte[] steps, AtomicBoolean obsolete) {
        int radius = Math.min(48, 1 + 128 / step);
        if (radius <= 1) return;
        int size = width * depth;
        var band = new byte[size];
        var queue = new IntArrayList();
        for (int n = predicted.nextSetBit(0); n >= 0; n = predicted.nextSetBit(n + 1)) {
            if ((n & 1023) == 0 && obsolete.get()) throw new CancellationException();
            int x = n % width;
            if (x > 0 && !predicted.get(n - 1) && steps[n - 1] != 0
                    || x + 1 < width && !predicted.get(n + 1) && steps[n + 1] != 0
                    || n >= width && !predicted.get(n - width) && steps[n - width] != 0
                    || n + width < size && !predicted.get(n + width) && steps[n + width] != 0) {
                band[n] = 1;
                queue.add(n);
            }
        }
        if (queue.isEmpty()) return;
        // Propagate height corrections rather than successively smoothing the landscape.
        // This keeps the interior gradients and fades even large offsets over the full band.
        short[] correction = new short[size];
        for (int i = 0; i < queue.size(); i++) {
            if ((i & 4095) == 0 && obsolete.get()) throw new CancellationException();
            int n = queue.getInt(i), x = n % width, distance = band[n];
            int r = 0, g = 0, b = 0, y = 0, count = 0;
            // Propagate across a fan, not a single column. A flower or light at the
            // last saved block must not turn into a long stripe in the prediction.
            for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
                if (dx == 0 && dz == 0 || x + dx < 0 || x + dx >= width) continue;
                int next = n + dz * width + dx;
                if (next < 0 || next >= size || steps[next] == 0) continue;
                if (predicted.get(next) && band[next] == 0) {
                    if (distance < radius && (dx == 0 || dz == 0)) {
                        band[next] = (byte) (distance + 1);
                        queue.add(next);
                    }
                    continue;
                }
                if (band[next] >= distance) continue;
                int weight = dx == 0 || dz == 0 ? 3 : 1;
                r += weight * Byte.toUnsignedInt(rgba[next * 4]);
                g += weight * Byte.toUnsignedInt(rgba[next * 4 + 1]);
                b += weight * Byte.toUnsignedInt(rgba[next * 4 + 2]);
                y += weight * (predicted.get(next) ? correction[next] : heights[next] - heights[n]);
                count += weight;
            }
            if (count == 0) continue;
            float t = (float) distance / (radius + 1);
            float inherited = 1f - t * t * (3f - 2f * t);
            // Keep the local crown/rock contrast while bringing the boundary to the measured level.
            // The neighbor is already blended. Applying the whole ramp a second time
            // would lose the measured color after only a few steps.
            float previous = (float) (distance - 1) / (radius + 1);
            float tint = inherited / (1f - previous * previous * (3f - 2f * previous));
            tint *= distance == 1 ? 0.96f : 0.955f;
            rgba[n * 4] = blend(rgba[n * 4], r / count, tint);
            rgba[n * 4 + 1] = blend(rgba[n * 4 + 1], g / count, tint);
            rgba[n * 4 + 2] = blend(rgba[n * 4 + 2], b / count, tint);
            int shift = Math.round(y / (float) count);
            correction[n] = (short) Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, shift));
            heights[n] += Math.round(shift * inherited);
        }
    }

    private static byte blend(byte original, int neighbor, float inherited) {
        int base = Byte.toUnsignedInt(original);
        return (byte) Math.round(base + (neighbor - base) * inherited);
    }

    public void pause() {
        planned = null;
        pendingPlan = null;
        visibleTiles = null;
        wanted = Set.of();
        workers.getQueue().clear();
    }

    @Override public void close() {
        pause();
        workers.shutdownNow();
        cache.clear();
    }
}
