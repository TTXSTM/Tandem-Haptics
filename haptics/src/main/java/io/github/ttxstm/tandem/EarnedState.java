package io.github.ttxstm.tandem;

import java.lang.ref.WeakReference;
import java.util.HashSet;
import java.util.Set;

/** Per play connection. Updated even while feedback is off so old progress cannot play on arming. */
public final class EarnedState {
    private final Set<String> completed = new HashSet<>();
    private WeakReference<Object> player;
    private int total, level;
    private float progress;

    public boolean experience(Object self, int points, int levels, float bar) {
        if (self == null || points < 0 || levels < 0 || !Float.isFinite(bar) || bar < 0 || bar > 1) {
            player = null;
            return false;
        }
        // A new player object (including respawn) must receive its own initial XP snapshot.
        boolean known = player != null && player.get() == self;
        if (!known) player = new WeakReference<>(self);
        // Level changes can wrap the bar. Enchanting may lower levels without changing total XP.
        boolean gain = known && points >= total && (levels > level ||
                levels == level && (bar > progress || bar == progress && points > total));
        total = points;
        level = levels;
        progress = bar;
        return gain;
    }

    public void beginUpdate(boolean clear, Iterable<?> removed) {
        if (clear) completed.clear();
        else for (Object id : removed) completed.remove(id.toString());
    }

    public boolean completion(String id, boolean done) {
        if (!done) {
            completed.remove(id);
            return false;
        }
        return completed.add(id);
    }
}
