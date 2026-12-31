package io.github.kltyton.xaeroearth.client.bridge;

import io.github.kltyton.xaeroearth.client.EarthPreferences;
import io.github.kltyton.xaeroearth.client.chunkmap.OverviewGrid;
import io.github.kltyton.xaeroearth.client.chunkmap.MapFootprint;
import io.github.kltyton.xaeroearth.client.chunkmap.SeedPreview;
import net.minecraft.world.level.Level;
import io.github.kltyton.xaeroearth.client.chunkmap.SavedOverview;
import java.util.ArrayDeque;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.HashSet;
import java.util.Hashtable;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import xaero.map.MapProcessor;
import xaero.map.file.RegionDetection;
import xaero.map.region.MapRegion;

/** Scoped to one world-map scene. Never instantiated by the HUD bridge. */
final class RecordedWorld implements AutoCloseable {
    private final Map<Long, OverviewGrid.Page> pages = new LinkedHashMap<>();
    private long residentBytes;
    private final Set<Long> indexed = new HashSet<>();
    private final ArrayDeque<Long> pending = new ArrayDeque<>();
    private final ArrayDeque<Long> loading = new ArrayDeque<>();
    private Enumeration<Hashtable<Integer, RegionDetection>> columns;
    private Enumeration<RegionDetection> entries;
    private SavedOverview saved;
    private SeedPreview preview;
    private MapFootprint view;
    private boolean previewDirty;
    private long sampleKey;
    private long nextScan, nextRequest;
    private MapRegion sampling;
    private int row;
    private long[] samples;

    static boolean canReadSave(MapProcessor processor) {
        var mc = Minecraft.getInstance();
        var server = mc.getSingleplayerServer();
        return mc.level != null && server != null && !server.isPublished() && !server.isStopped()
                && processor != null && processor.isMapWorldUsable() && !processor.isCurrentMapLocked()
                && processor.getCurrentCaveLayer() == Integer.MAX_VALUE && processor.isCurrentMultiworldWritable()
                && !processor.isConsideringNetherFairPlay() && processor.getWorld() == mc.level
                && mc.level.dimension().equals(processor.getMapWorld().getCurrentDimensionId());
    }

    boolean empty() { return pages.isEmpty() && (preview == null || preview.empty()); }
    List<OverviewGrid.Page> snapshot() {
        return pages.values().stream().filter(p -> view.region(p.x(), p.z())).toList();
    }
    List<SeedPreview.Tile> previewTiles() { return preview == null ? List.of() : preview.snapshot(); }
    boolean previewChanged() { return previewDirty; }

    void pause() {
        if (view == null) return;
        view = null;
        if (saved != null) saved.pause();
        if (preview != null) preview.pause();
    }

    private boolean visible(long key) { return view.region((int) (key >> 32), (int) key); }

    boolean tick(MapProcessor processor, MapFootprint current, boolean distant) {
        view = current;
        long now = System.nanoTime();
        var layer = processor.getMapWorld().getCurrentDimension().getLayeredMapRegions().getLayer(processor.getCurrentCaveLayer());
        if (distant && layer != null && columns == null && now >= nextScan) columns = layer.getDetectedRegions().elements();
        for (int i = 0; i < 160 && columns != null; i++) {
            if (entries == null || !entries.hasMoreElements()) {
                if (!columns.hasMoreElements()) { columns = null; nextScan = now + 750_000_000L; break; }
                entries = columns.nextElement().elements();
                continue;
            }
            var detection = entries.nextElement();
            int rx = detection.getRegionX(), rz = detection.getRegionZ();
            long key = key(rx, rz);
            if (!view.region(rx, rz) || !indexed.add(key)) continue;
            pending.addLast(key);
        }
        boolean changed = false;
        var mc = Minecraft.getInstance();
        boolean allowed = canReadSave(processor);
        boolean local = EarthPreferences.AUTOMATIC_SAVED_TERRAIN.get() && allowed;
        boolean predict = allowed && EarthPreferences.SEED_TERRAIN_PREVIEW.get() && mc.level.dimension().equals(Level.OVERWORLD);
        if (predict && preview == null) preview = new SeedPreview(mc);
        previewDirty = false;
        if (preview != null && !predict) {
            preview.close();
            preview = null;
            previewDirty = true;
        }
        if (preview != null) previewDirty = preview.update(view);
        if (local && saved == null) saved = new SavedOverview(mc);
        if (saved != null && !local) {
            saved.close(); saved = null;
            pages.clear(); residentBytes = 0;
            pending.clear(); pending.addAll(indexed);
            changed = true;
        }
        if (saved != null) {
            saved.update(view);
            for (int i = 0; i < 8; i++) {
                var page = saved.poll();
                if (page == null) break;
                merge(page, true);
                changed = true;
            }
        }
        if (!distant || processor.isConsideringNetherFairPlay()) return changed;
        if (sampling != null && !visible(sampleKey)) {
            indexed.remove(sampleKey);
            sampling = null;
            samples = null;
        }
        for (int i = 0; i < 32 && !pending.isEmpty() && !visible(pending.getFirst()); i++)
            indexed.remove(pending.removeFirst());
        var queue = processor.getMapSaveLoad();
        if (!pending.isEmpty() && visible(pending.getFirst()) && loading.size() < 4 && now >= nextRequest && queue.isRegionDetectionComplete()
                && queue.getSizeOfToLoad() < 3 && queue.getSizeOfToLoadBranchCache() < 3) {
            long key = pending.removeFirst();
            var region = processor.getLeafMapRegion(processor.getCurrentCaveLayer(), (int) (key >> 32), (int) key, true);
            if (region != null) {
                if (!region.isLoaded()) queue.requestLoad(region, "Earth recorded overview", false);
                loading.addLast(key);
            }
            nextRequest = now + 30_000_000L;
        }
        if (sampling == null && !loading.isEmpty()) {
            long key = loading.removeFirst();
            if (!visible(key)) { indexed.remove(key); return changed; }
            sampleKey = key;
            var region = processor.getLeafMapRegion(processor.getCurrentCaveLayer(), (int) (key >> 32), (int) key, false);
            if (region != null && region.isLoaded()) {
                sampling = region; samples = new long[1024]; row = 0;
            } else if (queue.getSizeOfToLoad() > 0 || queue.loadingFiles) loading.addLast(key);
            else pending.addLast(key);
        }
        if (sampling != null) {
            long deadline = System.nanoTime() + 400_000L;
            synchronized (sampling) {
                synchronized (sampling.writerThreadPauseSync) {
                    do {
                        for (int col = 0; col < 32; col++) {
                            var chunk = sampling.getChunk(col >> 2, row >> 2);
                            if (chunk == null) continue;
                            var tile = chunk.getTile(col & 3, row & 3);
                            if (tile == null) continue;
                            var pixel = tile.getBlock(8, 8);
                            if (pixel == null || pixel.getState() == null || pixel.getState().isAir()) continue;
                            int rgb = SavedOverview.color(pixel.getState());
                            if (rgb != 0) samples[row * 32 + col] = OverviewGrid.pack(pixel.getHeight(), rgb);
                        }
                        row++;
                    } while (row < 32 && System.nanoTime() < deadline);
                }
            }
            if (row == 32) {
                merge(new OverviewGrid.Page(sampling.getRegionX(), sampling.getRegionZ(), samples), false);
                sampling = null; samples = null; changed = true;
            }
        }
        return changed;
    }

    private void merge(OverviewGrid.Page page, boolean overwrite) {
        long key = key(page.x(), page.z());
        var existing = pages.get(key);
        if (existing != null && (!overwrite || page.provisional())) {
            long[] cells = existing.cells().clone();
            long[][] detail = existing.detail() == null ? null : existing.detail().clone();
            if (page.detail() != null && detail == null) detail = new long[1024][];
            for (int i = 0; i < cells.length; i++) {
                if (page.cells()[i] == 0 || (!overwrite && cells[i] != 0)) continue;
                if (page.detail() == null && detail != null && detail[i] != null) continue;
                cells[i] = page.cells()[i];
                if (detail != null) detail[i] = page.detail() == null ? null : page.detail()[i];
            }
            page = new OverviewGrid.Page(page.x(), page.z(), cells, detail);
        }
        pages.put(key, page);
        residentBytes += bytes(page) - bytes(existing);
        if (residentBytes > 96L * 1024 * 1024) {
            var it = pages.entrySet().iterator();
            while (residentBytes > 80L * 1024 * 1024 && it.hasNext()) {
                var entry = it.next();
                if (visible(entry.getKey())) continue;
                var old = entry.getValue();
                residentBytes -= bytes(old);
                indexed.remove(entry.getKey());
                if (saved != null) saved.forget(old.x(), old.z());
                it.remove();
            }
        }
    }

    private static long bytes(OverviewGrid.Page page) {
        if (page == null) return 0;
        long size = 8192;
        if (page.detail() != null) {
            size += 8192;
            for (long[] samples : page.detail()) if (samples != null) size += samples.length * 8L + 16;
        }
        return size;
    }
    long cell(int x, int z) {
        var page = pages.get(key(x >> 9, z >> 9));
        return page == null ? 0 : page.at(x, z);
    }

    private static long key(int x, int z) { return (long) x << 32 | z & 0xffffffffL; }
    @Override public void close() {
        if (saved != null) saved.close();
        if (preview != null) preview.close();
    }
}
