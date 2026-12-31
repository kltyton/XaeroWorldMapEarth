package io.github.kltyton.xaeroearth.client.chunkmap;

import com.mojang.logging.LogUtils;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Comparator;
import java.util.HashMap;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.state.BlockState;

/** Independent read-only single-player atlas. Region headers select chunks; Minecraft owns all NBT reads. */
public final class SavedOverview implements AutoCloseable {
    private static final Pattern REGION = Pattern.compile("r\\.(-?\\d{1,6})\\.(-?\\d{1,6})\\.mca");
    private record Region(Path file, int x, int z) { }
    private final AtomicBoolean closed = new AtomicBoolean();
    private final ExecutorService workers = Executors.newFixedThreadPool(3, task -> {
        var t = new Thread(task, "Earth saved surface"); t.setDaemon(true); return t;
    });
    private final ArrayBlockingQueue<OverviewGrid.Page> ready = new ArrayBlockingQueue<>(24);
    private final ChunkStoragePlatform storage;
    private final Path cache;
    private record Coverage(long modified, int side, BitSet missing) { }
    private final ConcurrentLinkedQueue<String> evicted = new ConcurrentLinkedQueue<>();
    public void forget(int x, int z) { evicted.add("r." + x + "." + z + ".mca"); }

    private final HashMap<Path, Coverage> versions = new HashMap<>();
    private volatile MapFootprint view;
    private volatile boolean done = true;
    private long nextScan;
    private MapFootprint scanned;
    private int warnings;

    public SavedOverview(Minecraft mc) {
        cache = mc.gameDirectory.toPath().resolve("cache/xaeroearth/overview-v2");
        storage = new ChunkStoragePlatform(mc.level, workers, closed);
    }

    public void pause() { view = scanned = null; }

    public void update(MapFootprint current) {
        view = current;
        long now = System.nanoTime();
        if (!done || closed.get() || now < nextScan && (current.sameView(scanned) || now < nextScan - 4_925_000_000L)) return;
        scanned = current;
        nextScan = now + 5_000_000_000L;
        done = false;
        storage.regionDirectory().thenAcceptAsync(path -> {
            if (path == null || !Files.isDirectory(path) || closed.get()) return;
            try {
                var folder = cache.resolve(UUID.nameUUIDFromBytes(path.toRealPath().toString()
                        .getBytes(StandardCharsets.UTF_8)).toString());
                for (String file; (file = evicted.poll()) != null;) versions.remove(path.resolve(file));
                var regions = new ArrayList<Region>();
                int left = (int) (current.left >> 9), right = (int) ((current.right - 1) >> 9);
                int top = (int) (current.top >> 9), bottom = (int) ((current.bottom - 1) >> 9);
                if ((right - left + 1L) * (bottom - top + 1L) <= 4096) {
                    for (int z = top; z <= bottom; z++) for (int x = left; x <= right; x++) {
                        if (view == null || closed.get()) return;
                        if (current.region(x, z)) {
                            Path file = path.resolve("r." + x + "." + z + ".mca");
                            if (Files.isRegularFile(file)) regions.add(new Region(file, x, z));
                        }
                    }
                } else {
                    // At continental zoom, enumerate actual names rather than probing billions of absent files.
                    try (var files = Files.newDirectoryStream(path, "r.*.mca")) {
                        for (var file : files) {
                            if (view == null || closed.get()) return;
                            var match = REGION.matcher(file.getFileName().toString());
                            if (!match.matches()) continue;
                            int x = Integer.parseInt(match.group(1)), z = Integer.parseInt(match.group(2));
                            if (current.region(x, z) && Files.isRegularFile(file)) regions.add(new Region(file, x, z));
                        }
                    }
                }
                regions.sort(Comparator.comparingDouble(r -> Math.hypot(r.x * 512 + 256 - current.x, r.z * 512 + 256 - current.z)));
                // Near views can resolve individual blocks. Keep existing 2-block cache files
                // useful at intermediate zoom, then bound total samples by occupied regions.
                int side = current.scale() >= 0.75 && current.right - current.left <= 1536
                        && current.bottom - current.top <= 1536 ? 16 : 8;
                while (side > 1 && (long) regions.size() * 1024 * side * side > 8_388_608L) side >>= 1;
                int completed = 0;
                long started = System.nanoTime();
                for (Region region : regions) {
                    var live = view;
                    if (closed.get() || live == null) return;
                    if (!live.sameView(current) && System.nanoTime() - started > 200_000_000L) return;
                    if (live.region(region.x, region.z)) {
                        try {
                            long modified = Files.getLastModifiedTime(region.file).toMillis();
                            Coverage previous = versions.get(region.file);
                            if (previous == null || previous.modified != modified || previous.side < side
                                    || intersects(live, region, previous.missing)) {
                                if (Files.size(region.file) >= 8192) load(region, folder, side, completed < 4 && previous == null);
                            }
                        } catch (IOException | RuntimeException ex) { warn(region.file, ex); }
                    }
                    completed++;
                }
            } catch (IOException ex) { warn(path, ex); }
        }, workers).whenComplete((ignored, error) -> {
            if (error != null && !closed.get()) LogUtils.getLogger().warn("Earth overview interrupted", error);
            done = true;
        });
    }

    private static boolean intersects(MapFootprint bounds, Region region, BitSet missing) {
        for (int i = missing.nextSetBit(0); i >= 0; i = missing.nextSetBit(i + 1)) {
            if (bounds.visible(region.x * 512L + (i & 31) * 16, region.z * 512L + (i >> 5) * 16, 16)) return true;
        }
        return false;
    }

    private void warn(Path file, Throwable error) {
        if (!closed.get() && warnings++ < 3) LogUtils.getLogger().warn("Could not process Earth overview {}", file.getFileName(), error);
    }

    private void load(Region r, Path folder, int side, boolean publishPartial) throws IOException {
        int count = side * side;
        long[][] detail = new long[1024][];
        var file = folder.resolve(r.file.getFileName() + "." + side + ".bin");
        long[] cells = new long[1024], stamps = new long[1024];
        long modified = Files.getLastModifiedTime(r.file).toMillis();
        try (var input = new DataInputStream(new BufferedInputStream(Files.newInputStream(r.file)))) {
            for (int i = 0; i < 1024; i++) stamps[i] = (long) input.readInt() << 32;
            for (int i = 0; i < 1024; i++) stamps[i] |= Integer.toUnsignedLong(input.readInt());
        }
        var pending = new BitSet(1024);
        for (int i = 0; i < 1024; i++) if ((stamps[i] >>> 32) != 0) pending.set(i);
        if (publishPartial && side == 16 && !Files.isRegularFile(file)) {
            Path fallback = folder.resolve(r.file.getFileName() + ".8.bin");
            if (Files.isRegularFile(fallback)) {
                // Reuse validated lower-resolution records while the first block-level page is decoded.
                long[] coarse = new long[1024];
                long[][] coarseDetail = new long[1024][];
                var remaining = (BitSet) pending.clone();
                readCached(fallback, 8, modified, stamps, remaining, coarse, coarseDetail);
                if (remaining.cardinality() < pending.cardinality()) publish(r, coarse, coarseDetail, true);
            }
        }
        readCached(file, side, modified, stamps, pending, cells, detail);
        boolean changed = false, complete = true;
        var missing = new BitSet(1024);
        var window = new ArrayList<CompletableFuture<Void>>(16);
        int batches = 0;
        for (int i = pending.nextSetBit(0); i >= 0;) {
            var live = view;
            if (closed.get() || live == null) return;
            int slot = i;
            int cx = r.x * 32 + (i & 31), cz = r.z * 32 + (i >> 5);
            i = pending.nextSetBit(i + 1);
            if (!live.visible(cx * 16L, cz * 16L, 16)) {
                missing.set(slot);
                stamps[slot] = cells[slot] = 0;
                detail[slot] = null;
            } else {
                changed = true;
                window.add(storage.readOverview(cx, cz).thenAcceptAsync(copy -> {
                    long[] samples = sampleSurface(copy, cx, cz, side);
                    cells[slot] = samples == null ? 0 : OverviewGrid.average(samples, side, 0, 0, side);
                    detail[slot] = side > 1 ? samples : null;
                }, workers));
            }
            if (window.isEmpty() || window.size() < 16 && i >= 0) continue;
            try { CompletableFuture.allOf(window.toArray(CompletableFuture[]::new)).get(); }
            catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); return; }
            catch (ExecutionException error) { complete = false; warn(r.file, error); }
            window.clear();
            if (publishPartial && ++batches % 16 == 1) publish(r, cells.clone(), detail.clone(), true);
        }
        publish(r, cells, detail, !complete);
        if (!complete || closed.get() || Files.getLastModifiedTime(r.file).toMillis() != modified) return;
        versions.put(r.file, new Coverage(modified, side, missing));
        if (!changed) return;
        Files.createDirectories(folder);
        var temp = Files.createTempFile(folder, "summary", ".tmp");
        try {
            try (var output = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(temp)))) {
                output.writeLong(modified);
                output.writeInt(side);
                for (int i = 0; i < 1024; i++) {
                    output.writeLong(stamps[i]); output.writeLong(cells[i]);
                    if (cells[i] != 0 && count > 1) for (long value : detail[i]) output.writeLong(value);
                }
            }
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
        } finally { Files.deleteIfExists(temp); }
    }

    private void readCached(Path file, int side, long modified, long[] stamps, BitSet pending,
                            long[] cells, long[][] detail) {
        int count = side * side;
        if (Files.isRegularFile(file)) {
            try (var input = new DataInputStream(new BufferedInputStream(Files.newInputStream(file)))) {
                long previous = input.readLong();
                if (input.readInt() == side) {
                    for (int i = 0; i < 1024; i++) {
                        long stamp = input.readLong(), sample = input.readLong();
                        boolean current = pending.get(i) && stamps[i] == stamp && (modified == previous ||
                                ((stamp & 0xffffffffL) > 0 && (stamp & 0xffffffffL) < previous / 1000));
                        if (sample != 0 && count > 1) {
                            if (current) {
                                long[] values = new long[count];
                                for (int j = 0; j < count; j++) values[j] = input.readLong();
                                detail[i] = values;
                            } else input.skipNBytes(count * 8L);
                        }
                        if (current) {
                            pending.clear(i);
                            cells[i] = sample;
                        }
                    }
                }
            } catch (IOException invalid) {
                Arrays.fill(cells, 0);
                Arrays.fill(detail, null);
                // Cache damage must not hide a whole region. Rebuild it from the save.
                warn(file, invalid);
                for (int i = 0; i < 1024; i++) if ((stamps[i] >>> 32) != 0) pending.set(i);
            }
        }
    }

    private void publish(Region region, long[] cells, long[][] detail, boolean provisional) {
        if (closed.get()) return;
        try { ready.put(new OverviewGrid.Page(region.x, region.z, cells, detail, provisional)); }
        catch (InterruptedException ex) { Thread.currentThread().interrupt(); }
    }

    private static long[] sampleSurface(NativeChunkSource.ChunkCopy copy, int cx, int cz, int side) {
        if (copy == null) return null;
        long[] samples = new long[side * side];
        int stride = 16 / side;
        for (int z = 0; z < side; z++) for (int x = 0; x < side; x++) {
            int sx = x * stride + stride / 2, sz = z * stride + stride / 2;
            for (int y = copy.topExclusive() - 1; y >= copy.lowestBlock(); y--) {
                var section = copy.section(y);
                if (section == null) { y &= ~15; continue; }
                BlockState block = section.getBlockState(sx, y & 15, sz);
                if (block == null || block.isAir()) continue;
                int rgb = color(block);
                if (rgb == 0) continue;
                var biome = section.getNoiseBiome(sx >> 2, (y & 15) >> 2, sz >> 2).value();
                if (block.getFluidState().is(FluidTags.WATER) && !block.canOcclude()) {
                    int depth = 0;
                    for (int iy = y - 1; iy >= y - 12; iy--) {
                        var below = copy.section(iy);
                        if (below == null || !below.getBlockState(sx, iy & 15, sz).getFluidState().is(FluidTags.WATER)) break;
                        depth++;
                    }
                    rgb = shade(biome.getWaterColor(), 218 - depth * 7);
                } else if (block.is(BlockTags.LEAVES)) {
                    rgb = shade(biome.getFoliageColor(), 177);
                } else if (block.is(Blocks.GRASS_BLOCK) || rgb == 0x7fb238) {
                    rgb = shade(biome.getGrassColor(cx * 16 + sx, cz * 16 + sz), 222);
                }
                samples[z * side + x] = OverviewGrid.pack(y, rgb);
                break;
            }
        }
        return samples;
    }

    static int shade(int rgb, int factor) {
        return (((rgb & 0xff00ff) * factor >>> 8) & 0xff00ff) | (((rgb & 0xff00) * factor >>> 8) & 0xff00);
    }

    public static int color(BlockState state) {
        return state.getMapColor(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).col;
    }
    public OverviewGrid.Page poll() { return ready.poll(); }
    @Override public void close() {
        closed.set(true);
        storage.close();
        workers.shutdownNow();
        ready.clear();
    }
}
