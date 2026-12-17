package io.github.ttxstm.tandem.legacy;

import java.util.ArrayDeque;

/** Timing ledger only. No pending effects or hardware commands. */
final class VibrationSeries {
    private static final long WINDOW=10000, BUDGET=4500, MAX_SERIES=2000;
    private static final int MAX_STARTS=6;
    private static final class Span {
        final long start;
        int strength;
        long end;
        Span(long start,int strength) {
            this.start=start;
            this.strength=strength;
            this.end=start;
        }
    }

    static final class Action {
        final int strength,millis;
        final boolean extend;
        Action(int strength,int millis,boolean extend) {
            this.strength=strength;
            this.millis=millis;
            this.extend=extend;
        }
    }

    private final ArrayDeque<Span> ledger=new ArrayDeque<>();
    private Span current;
    private long nextStart=Long.MIN_VALUE;

    boolean active(long now) { return current!=null && now>=current.start && now<current.end; }
    long nextStart() { return nextStart; }

    // Keep the reservation after an interruption. Neither F9 nor cancellation
    // should restore budget before the scheduled output has aged out.
    void stop() { current=null; }

    Action request(long now,LegacyProfile.Cue cue) {
        boolean extend=active(now);
        if (!extend && now<nextStart) return null;
        long floor=now-WINDOW;
        while (!ledger.isEmpty() && ledger.peekFirst().end<=floor) ledger.removeFirst();
        int starts=0;
        long available=BUDGET;
        for (Span span:ledger) {
            if (span.start>floor) starts++;
            available-=span.end-Math.max(span.start,floor);
        }
        if (!extend) {
            if (starts>=MAX_STARTS || available<150) return null;
            current=new Span(now,cue.strength);
            ledger.addLast(current);
        }
        long proposed=Math.min(now+cue.millis,current.start+MAX_SERIES);
        long end=Math.max(current.end,Math.min(proposed,current.end+available));
        if (end==current.end && cue.strength<=current.strength) return null;
        current.end=end;
        current.strength=Math.max(cue.strength,current.strength);
        nextStart=Math.max(current.start+1800,end+400);
        // The observer receives a deadline relative to the file timestamp.
        // A stronger cue can raise the requested level without adding any time.
        // The observer applies its own motor cap before changing the output.
        return new Action(current.strength,(int)(end-now),extend);
    }
}
