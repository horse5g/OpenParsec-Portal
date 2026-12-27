package com.example.parsecdemo;

import java.util.Arrays;
import java.util.Locale;

/** Fixed-size histories. One render writer, snapshots only on HUD updates.
 * Fresh intervals measure delivery to the renderer, not source timestamps. */
final class StreamTiming {
    private static final int SIZE=240;
    private final long[] fresh=new long[SIZE], queue=new long[SIZE], draw=new long[SIZE];
    private int freshCount, queueCount, drawCount, deadlines, misses, compared, late;
    private long previous, renderComplete, latch;
    private volatile boolean enabled;

    synchronized void enable(boolean on) {
        if (enabled!=on) reset();
        enabled=on;
    }
    synchronized void reset() {
        previous=renderComplete=latch=0;
        freshCount=queueCount=drawCount=deadlines=misses=compared=late=0;
    }
    boolean enabled() { return enabled; }

    synchronized void frame(long start,long end) {
        if (!enabled) return;
        if (previous!=0) fresh[freshCount++%SIZE]=start-previous;
        previous=start;
        draw[drawCount++%SIZE]=end-start;
    }
    synchronized void submitted(boolean missed) {
        if (!enabled) return;
        deadlines++;
        if (missed) misses++;
    }
    synchronized void presented(long swap,long actual,long expected,long period,long gpu,long latched) {
        if (!enabled || actual<=swap) return;
        queue[queueCount++%SIZE]=actual-swap;
        if (expected>0) {
            compared++;
            if (actual-expected>period/2) late++;
        }
        renderComplete=gpu>swap && gpu<=actual ? gpu-swap : 0;
        latch=latched>swap && latched<=actual ? latched-swap : 0;
    }
    static String percentiles(long[] values,int count) {
        int n=Math.min(count,values.length);
        if(n==0) return "—";
        // The caller owns this snapshot, never sort a live ring.
        long[] copy=values;
        Arrays.sort(copy,0,n);
        return String.format(Locale.US,"%.1f / %.1f / %.1f",copy[(n-1)/2]/1e6,
                copy[(95*n-1)/100]/1e6,copy[(99*n-1)/100]/1e6);
    }
    synchronized int intervals(float[] out) {
        int n=Math.min(out.length,freshCount);
        for(int i=0;i<n;i++) out[i]=fresh[(freshCount-n+i)%SIZE]/1e6f;
        return n;
    }
    String detail() {
        long[] f,q,d;
        int total,miss,targets,delayed;
        long complete,latched;
        synchronized(this) {
            f=Arrays.copyOf(fresh,Math.min(SIZE,freshCount));
            q=Arrays.copyOf(queue,Math.min(SIZE,queueCount));
            d=Arrays.copyOf(draw,Math.min(SIZE,drawCount));
            total=deadlines; miss=misses; targets=compared; delayed=late;
            complete=renderComplete; latched=latch;
        }
        return "P50 / 95 / 99  ms\nFresh  "+percentiles(f,f.length)+
                "\nDraw   "+percentiles(d,d.length)+"\nSwap→present  "+percentiles(q,q.length)+
                (total>0?"\nSubmit past deadline  "+miss+"/"+total:"")+
                (targets>0?"   Late display  "+delayed+"/"+targets:"")+
                (complete>0?String.format(Locale.US,"\nSwap→GPU done  %.1f ms",complete/1e6):"")+
                (latched>0?String.format(Locale.US,"   Swap→latch  %.1f ms",latched/1e6):"");
    }
}
