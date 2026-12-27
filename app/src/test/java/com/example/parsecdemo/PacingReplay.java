package com.example.parsecdemo;

import java.util.Arrays;

/** Deterministic replay. Queue depth exists only in this synthetic producer.
 * Compile unchanged with either version of VideoPacer. No Android dependency. */
public final class PacingReplay {
    static final long SECOND=1_000_000_000L;
    static final int[] RATES={23976,24000,25000,29970,30000,50000,59940,60000};
    static final class Run {
        int probes, skipped, maxCalls, maxQueued, shown, backlogTicks;
        final int[] recovery=new int[120];
        String summary() {
            int[] r=recovery.clone();
            Arrays.sort(r);
            return "fresh="+shown+" probes="+probes+" skipped="+skipped+" maxCalls="+maxCalls+
                    " backlogTicks="+backlogTicks+" recoveryMs(p50/p95/p99/max)="+r[59]+"/"+r[113]+"/"+r[118]+"/"+r[119];
        }
    }

    // Rates in thousandths of a Hz. 120 stalls over one simulated hour.
    // Count recovery from burst release until the producer queue is empty.
    static Run replay(int rate,int display,int stallMs,boolean jitter) {
        VideoPacer p=new VideoPacer();
        Run r=new Run();
        long period=Math.round(1e12/display);
        long phase=0, release=-1, next=15*SECOND;
        int queue=0, event=0;
        for(long tick=0,now=1;now<=3600*SECOND;tick++,now+=period) {
            int fps=rate==0?RATES[(int)(now/(10*SECOND)%RATES.length)]:rate;
            phase+=period*fps;
            queue+=(int)(phase/1_000_000_000_000L);
            phase%=1_000_000_000_000L;
            if (stallMs>0 && now>=next) {
                release=now+stallMs*1_000_000L;
                next+=30*SECOND+(event%7-3)*period;
            }
            boolean blocked=now<release || (jitter && (tick%173<2 || tick%997==3));
            p.begin(now,true,period,false);
            int calls=0, count=0;
            boolean fresh;
            do {
                fresh=!blocked && queue>0;
                if (fresh) { queue--; count++; }
                calls++;
            } while(p.another(fresh,calls,calls*1_500_000L));
            if(calls>1) r.probes++;
            if(count>0) {r.shown++; r.skipped+=count-1;}
            r.maxCalls=Math.max(r.maxCalls,calls);
            r.maxQueued=Math.max(r.maxQueued,queue);
            if (!blocked && queue>0) r.backlogTicks++;
            if (release>=0 && now>=release && queue==0)
                { r.recovery[event++]=(int)((now-release)/1_000_000); release=-1; }
        }
        if (stallMs>0 && event!=r.recovery.length) throw new AssertionError("Unrecovered bursts");
        return r;
    }
    public static void main(String[] args) {
        for(int ms:new int[]{0,100,250,500})
            System.out.println("60/60 stall="+ms+" "+replay(60000,60000,ms,false).summary());
        for(int rate:RATES)
            System.out.println(rate+"/59940 jitter "+replay(rate,59940,500,true).summary());
        System.out.println("variable "+replay(0,60000,500,true).summary());
    }
}
