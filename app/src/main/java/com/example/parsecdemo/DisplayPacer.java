package com.example.parsecdemo;

/** GL-thread state. Time units are nanoseconds. A late wake-up costs more
 * than a slightly early frame, so back off quickly and recover slowly. */
final class DisplayPacer {
    private long period = 16_666_667;
    private long cost = 3_000_000;
    private long reserve;
    private long previous;
    private boolean behind;
    private long deadline, drainReserve;

    void requestDrainTime(boolean needed) {
        drainReserve=needed ? Math.min(period/3,5_000_000L) : 0;
    }

    // Compare to the actual Android deadline, which can differ from the
    // next refresh. Leave room to post the next Choreographer callback.
    long schedule(long frame,long due,boolean paced) {
        deadline=paced && due>frame && due-frame<=period*2 ? due : 0;
        if (deadline==0) return offset(paced);
        return Math.max(0,Math.min(period*4/5,deadline-frame-cost-reserve-drainReserve-1_500_000));
    }

    // Aim for the part of the cycle where the Portal most often
    // presented within 25 ms. Measure the phase relative to display, not
    // the predicted deadline. A whole missed refresh must not push the
    // producer a whole period earlier or later.
    private long portalOffset, resumeAfter;
    private int samples, settle, early, late, slowSubmissions;
    private int recentFrames;
    private volatile long gapAdvances;
    private int vsyncChecks;

    // A vsync armed before a blocked swap may already be too old for
    // another draw. After repeated stalls even the following callback
    // can predate swap completion. Check its timestamp too, bounded to
    // two callbacks. No SDK read or submission occurs on a stale tick.
    boolean staleAfterStalls(long frame) {
        if (vsyncChecks==0) return false;
        if (resumeAfter-frame>period*24/100) {
            vsyncChecks--;
            return true;
        }
        vsyncChecks=0;
        return false;
    }

    long gapAdvances() { return gapAdvances; }

    long schedulePortal(long frame,long due) {
        long fallback=schedule(frame,due,true);
        if (deadline==0) return fallback;
        long offset=portalOffset==0 ? period*24/100 : portalOffset;
        long latest=deadline-frame-cost-1_500_000;
        // A timeout redraws the old image. The next fresh frame can miss
        // the latch and leave every subsequent ordered swap a refresh late.
        // Borrow up to a fifth of a period on return during fast motion.
        // Keep the usual phase for sparse video. A tight deadline or
        // drain reserve can already supply the same head start.
        long phaseDelay=Math.max(0,Math.min(offset,latest)-drainReserve);
        boolean missedTick=previous!=0 && frame-previous>period*3/2;
        boolean returning=(recentFrames&1)==0 || missedTick;
        long recovery=phaseDelay;
        if (returning && Integer.bitCount(recentFrames&255)>=5)
            recovery=Math.min(phaseDelay,Math.max(period*24/100,offset-period/5));
        // After a blocked swap the already-armed callback can arrive
        // immediately. Leave the previous buffer time to reach the consumer
        // before drawing another. Never delay beyond the current deadline.
        long gapDelay=Math.min(resumeAfter-frame,deadline-frame-1_500_000);
        long delay=Math.max(recovery,gapDelay);
        if (delay<phaseDelay) gapAdvances++;
        return delay;
    }

    private void changePhase(long next) {
        portalOffset=next;
        samples=early=late=0;
        // Discard feedback for swaps from the previous phase.
        settle=6;
    }

    void portalSubmission(long duration,long finish) {
        resumeAfter=duration>=period ? finish+period/2 : 0;
        if (duration<period) {
            slowSubmissions=Math.max(0,slowSubmissions-1);
        } else if (++slowSubmissions>=2) {
            slowSubmissions=0;
            vsyncChecks=2;
            changePhase(0);
        }
    }

    void portalPresentation(long queued) {
        if (queued<=0) return;
        if (settle>0) { settle--; return; }
        // At 60 Hz, target roughly 2–5 ms before a refresh boundary. Ignore
        // isolated outliers. Never wait for a GPU fence to collect a sample.
        long lead=queued%period;
        if (lead>period*29/100 && lead<period*4/5) early++;
        else if (lead<period/11 || lead>=period*4/5) late++;
        if (++samples<24) return;
        long current=portalOffset==0 ? period*24/100 : portalOffset;
        long next=current;
        if (early>=13) next=Math.min(period*63/100,current+period*27/200);
        if (late>=13) next=Math.max(period*24/100,current-period*9/100);
        samples=early=late=0;
        if (current!=next) changePhase(next);
    }

    long remaining(long now) {
        return deadline==0 ? Long.MAX_VALUE : Math.max(0,deadline-now-1_000_000);
    }

    void feedback(long actual,long expected) {
        if (expected>0 && actual-expected>period/2)
            reserve=Math.min(period/2,reserve+1_000_000);
    }

    void refresh(float hz) {
        if (hz >= 30 && hz <= 240) period = Math.round(1e9 / hz);
    }

    long offset(boolean paced) {
        if (!paced) return 0;
        return Math.max(0, Math.min(period/2, period*3/4-cost-reserve));
    }

    void begin(long frame, long now) {
        behind = (previous!=0 && frame-previous > period*3/2) || now-frame >= period;
        previous=frame;
    }

    long periodNs() { return period; }
    boolean isLate() { return behind; }

    void reset() {
        previous=reserve=deadline=drainReserve=resumeAfter=0;
        portalOffset=gapAdvances=0;
        recentFrames=0;
        vsyncChecks=0;
        samples=early=late=settle=slowSubmissions=0;
        cost=3_000_000;
        behind=false;
    }

    void finish(long frame, long start, long finish, boolean presented) {
        recentFrames=(recentFrames<<1) | (presented?1:0);
        if (presented) {
            long sample=Math.min(period,Math.max(0,finish-start));
            cost += (sample-cost)/(sample>cost ? 3 : 24);
        }
        if ((deadline!=0 ? finish>=deadline : finish-frame>period-1_000_000) || behind)
            reserve = Math.min(period/2,reserve+2_000_000);
        else
            reserve = Math.max(0,reserve-100_000);
    }
}
