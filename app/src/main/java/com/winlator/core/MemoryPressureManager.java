package com.winlator.core;

import android.app.ActivityManager;
import android.content.Context;
import android.os.Debug;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;

/**
 * Per-session memory pressure coordinator.
 *
 * Only explicitly registered, inactive in-memory caches may be evicted.
 * Runtime payloads, container prefixes, shared-memory mappings in use, and
 * on-disk Mesa/DXVK/Vulkan shader caches are deliberately outside its scope.
 */
public final class MemoryPressureManager implements AutoCloseable {
    private static final String TAG = "WinlatorMemory";
    private final Context appContext;
    private final Object lock = new Object();
    private final List<CacheEntry> caches = new ArrayList<>();
    private boolean closed;

    public enum DeviceProfile { LOW_RAM, MID_RAM, HIGH_RAM }

    public interface CacheEvictor {
        /** Release only inactive, reconstructible in-memory cache data. */
        void evict(boolean critical);
    }

    public static final class Snapshot {
        public final long totalRamBytes;
        public final long availableRamBytes;
        public final long appPssBytes;
        public final boolean lowMemory;
        public final DeviceProfile profile;

        private Snapshot(long total, long available, long pss, boolean low) {
            totalRamBytes = total;
            availableRamBytes = available;
            appPssBytes = pss;
            lowMemory = low;
            profile = total < 4L * 1024 * 1024 * 1024 ? DeviceProfile.LOW_RAM
                    : total < 7L * 1024 * 1024 * 1024 ? DeviceProfile.MID_RAM
                    : DeviceProfile.HIGH_RAM;
        }
    }

    private static final class CacheEntry {
        final String name;
        final CacheEvictor evictor;
        boolean inUse;
        long lastUsedNanos = System.nanoTime();

        CacheEntry(String name, CacheEvictor evictor) {
            this.name = name;
            this.evictor = evictor;
        }
    }

    public final class CacheRegistration implements AutoCloseable {
        private CacheEntry entry;

        private CacheRegistration(CacheEntry entry) {
            this.entry = entry;
        }

        public void setInUse(boolean inUse) {
            synchronized (lock) {
                if (entry != null && !closed) {
                    entry.inUse = inUse;
                    if (inUse) entry.lastUsedNanos = System.nanoTime();
                }
            }
        }

        public void markUsed() {
            synchronized (lock) {
                if (entry != null && !closed) entry.lastUsedNanos = System.nanoTime();
            }
        }

        @Override
        public void close() {
            synchronized (lock) {
                if (entry != null) {
                    caches.remove(entry);
                    entry = null;
                }
            }
        }
    }

    public MemoryPressureManager(Context context) {
        appContext = context.getApplicationContext();
    }

    public CacheRegistration registerCache(String name, CacheEvictor evictor) {
        if (name == null || name.trim().isEmpty() || evictor == null) {
            throw new IllegalArgumentException("Cache name and evictor are required");
        }
        synchronized (lock) {
            if (closed) throw new IllegalStateException("Memory manager is closed");
            CacheEntry entry = new CacheEntry(name, evictor);
            caches.add(entry);
            return new CacheRegistration(entry);
        }
    }

    public Snapshot snapshot() {
        ActivityManager manager = (ActivityManager) appContext.getSystemService(Context.ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo info = new ActivityManager.MemoryInfo();
        if (manager != null) manager.getMemoryInfo(info);
        long total = info.totalMem;
        long available = info.availMem;
        long pss = Debug.getPss() * 1024L;
        return new Snapshot(total, available, pss, info.lowMemory);
    }

    public void logSnapshot(String phase) {
        Snapshot value = snapshot();
        Log.i(TAG, "phase=" + phase + ", profile=" + value.profile +
                ", appPssMiB=" + (value.appPssBytes / (1024 * 1024)) +
                ", availableMiB=" + (value.availableRamBytes / (1024 * 1024)) +
                ", totalRamMiB=" + (value.totalRamBytes / (1024 * 1024)) +
                ", lowMemory=" + value.lowMemory);
    }

    public void onTrimMemory(int level) {
        Snapshot snapshot = snapshot();
        boolean critical = snapshot.lowMemory ||
                level == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
                level >= android.content.ComponentCallbacks2.TRIM_MEMORY_MODERATE;
        boolean shouldEvict = snapshot.lowMemory ||
                level == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
                level >= android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND;

        Log.i(TAG, "trim level=" + level + ", profile=" + snapshot.profile +
                ", appPssMiB=" + (snapshot.appPssBytes / (1024 * 1024)) +
                ", availableMiB=" + (snapshot.availableRamBytes / (1024 * 1024)) +
                ", lowMemory=" + snapshot.lowMemory);

        if (!shouldEvict) return;

        List<CacheEntry> candidates = new ArrayList<>();
        synchronized (lock) {
            if (closed) return;
            for (CacheEntry cache : caches) {
                if (!cache.inUse) candidates.add(cache);
            }
        }

        candidates.sort((left, right) -> Long.compare(left.lastUsedNanos, right.lastUsedNanos));
        int evictionCount = critical ? candidates.size() : Math.min(1, candidates.size());
        for (int i = 0; i < evictionCount; i++) {
            CacheEntry cache = candidates.get(i);
            try {
                cache.evictor.evict(critical);
                Log.d(TAG, "Evicted least-recently-used inactive cache: " + cache.name);
            }
            catch (RuntimeException error) {
                Log.w(TAG, "Cache eviction failed: " + cache.name, error);
            }
        }
    }

    @Override
    public void close() {
        synchronized (lock) {
            closed = true;
            caches.clear();
        }
    }
}
