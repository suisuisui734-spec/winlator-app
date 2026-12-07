package com.winlator.sysvshm;

import android.util.SparseArray;

import com.winlator.xconnector.XConnectorEpoll;

import java.nio.ByteBuffer;

public class SysVSharedMemory {
    private final SparseArray<SHMemory> shmemories = new SparseArray<>();
    private int maxSHMemoryId = 0;

    static {
        System.loadLibrary("winlator");
    }

    private static class SHMemory {
        private int fd;
        private long size;
        private ByteBuffer data;
        private int attachmentCount;
        private boolean deletePending;
    }

    public int getFd(int shmid) {
        synchronized (shmemories) {
            SHMemory shmemory = shmemories.get(shmid);
            return shmemory != null && !shmemory.deletePending ? shmemory.fd : -1;
        }
    }

    public int get(long size) {
        // Direct ByteBuffers are int-indexed on Android; reject invalid sizes
        // before asking ashmem to reserve kernel memory.
        if (size <= 0 || size > Integer.MAX_VALUE) return -1;
        synchronized (shmemories) {
            int index = shmemories.size();
            int fd = ashmemCreateRegion(index, size);
            if (fd < 0) return -1;

            SHMemory shmemory = new SHMemory();
            int id = ++maxSHMemoryId;
            shmemory.fd = fd;
            shmemory.size = size;
            shmemories.put(id, shmemory);
            return id;
        }
    }

    public void delete(int shmid) {
        synchronized (shmemories) {
            SHMemory shmemory = shmemories.get(shmid);
            if (shmemory != null && !shmemory.deletePending) {
                // Preserve mappings still referenced by X11 SHM attachments.
                // Actual unmapping is deferred until the final detach.
                shmemory.deletePending = true;
                if (shmemory.fd != -1) {
                    XConnectorEpoll.closeFd(shmemory.fd);
                    shmemory.fd = -1;
                }
                releaseIfUnused(shmid, shmemory);
            }
        }
    }

    public void deleteAll() {
        synchronized (shmemories) {
            for (int i = shmemories.size() - 1; i >= 0; i--) delete(shmemories.keyAt(i));
        }
    }

    public ByteBuffer attach(int shmid) {
        synchronized (shmemories) {
            SHMemory shmemory = shmemories.get(shmid);
            if (shmemory != null && !shmemory.deletePending) {
                if (shmemory.data == null && shmemory.fd != -1) {
                    shmemory.data = mapSHMSegment(shmemory.fd, shmemory.size, 0, true);
                }
                if (shmemory.data != null) shmemory.attachmentCount++;
                return shmemory.data;
            }
            else return null;
        }
    }

    public void detach(ByteBuffer data) {
        synchronized (shmemories) {
            for (int i = 0; i < shmemories.size(); i++) {
                SHMemory shmemory = shmemories.valueAt(i);
                if (shmemory.data == data) {
                    if (shmemory.attachmentCount > 0) shmemory.attachmentCount--;
                    releaseIfUnused(shmemories.keyAt(i), shmemory);
                    break;
                }
            }
        }
    }

    private void releaseIfUnused(int shmid, SHMemory shmemory) {
        if (shmemory.attachmentCount != 0) return;
        if (shmemory.data != null) {
            unmapSHMSegment(shmemory.data, shmemory.size);
            shmemory.data = null;
        }
        if (shmemory.deletePending) shmemories.remove(shmid);
    }

    public static native int createMemoryFd(String name, int size);

    private static native int ashmemCreateRegion(int index, long size);

    public static native ByteBuffer mapSHMSegment(int fd, long size, int offset, boolean readonly);

    public static native void unmapSHMSegment(ByteBuffer data, long size);
}
