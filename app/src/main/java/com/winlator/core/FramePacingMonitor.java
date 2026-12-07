package com.winlator.core;

import android.os.SystemClock;

/** Low-allocation frame interval sampler backed by a fixed-size ring buffer. */
public final class FramePacingMonitor {
    public static final class Snapshot {
        public final int samples;
        public final double averageFps, averageFrameTimeMs, p95FrameTimeMs, p99FrameTimeMs;
        public final long droppedOrLateFrames;
        Snapshot(int n,double fps,double avg,double p95,double p99,long late) {
            samples=n; averageFps=fps; averageFrameTimeMs=avg; p95FrameTimeMs=p95;
            p99FrameTimeMs=p99; droppedOrLateFrames=late;
        }
    }

    private final long[] intervals;
    private int next,size;
    private long lastFrameNs;
    private long lateFrames;

    public FramePacingMonitor() { this(240); }
    public FramePacingMonitor(int capacity) {
        if(capacity<30 || capacity>4096) throw new IllegalArgumentException("Invalid frame sample capacity");
        intervals=new long[capacity];
    }

    /** Call once per presented frame from the rendering thread. */
    public synchronized void onFramePresented() {
        long now=SystemClock.elapsedRealtimeNanos();
        if(lastFrameNs!=0) {
            long delta=now-lastFrameNs;
            if(delta>0 && delta<1_000_000_000L) {
                intervals[next]=delta;
                next=(next+1)%intervals.length;
                if(size<intervals.length) size++;
                if(delta>33_333_333L) lateFrames++;
            }
        }
        lastFrameNs=now;
    }

    public synchronized Snapshot snapshot() {
        if(size==0) return new Snapshot(0,0,0,0,0,lateFrames);
        long[] sorted=new long[size];
        long total=0;
        for(int i=0;i<size;i++) { sorted[i]=intervals[i]; total+=intervals[i]; }
        java.util.Arrays.sort(sorted);
        double average=total/(double)size/1_000_000.0;
        double fps=average>0?1000.0/average:0;
        double p95=sorted[Math.min(size-1,(int)Math.ceil(size*0.95)-1)]/1_000_000.0;
        double p99=sorted[Math.min(size-1,(int)Math.ceil(size*0.99)-1)]/1_000_000.0;
        return new Snapshot(size,fps,average,p95,p99,lateFrames);
    }

    public synchronized void reset() { next=0; size=0; lastFrameNs=0; lateFrames=0; }
}
