package org.itv.capability;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Tier is decided by itv-probe; a manual override in probe.perf.tier_override wins (PRD §8). */
public final class TierCalculator {
    private TierCalculator() {
    }

    public static int tier(Probe p) {
        if (p == null) {
            return 4;
        }
        int override = p.tierOverride();
        if (override >= 1 && override <= 4) {
            return override;
        }
        int api = p.api();
        int ram = p.ramMb();
        if (api >= 30 && ram >= 2048) {
            return 1;
        }
        if (api >= 27 && ram >= 1024) {
            return 2;
        }
        if (api >= 23) {
            return 3;
        }
        return 4;
    }

    /** Boot budget in seconds for a tier (PRD §8 / FR-01). */
    public static int bootBudgetSec(int tier) {
        switch (tier) {
            case 1: return 12;
            case 2: return 20;
            case 3: return 30;
            default: return 40;
        }
    }

    public static int idleRssBudgetMb(int tier) {
        switch (tier) {
            case 1: return 700;
            case 2: return 600;
            case 3: return 450;
            default: return 350;
        }
    }

    public static boolean isLowRamTier(int tier) {
        return tier >= 3;
    }

    public static List<String> labels() {
        List<String> l = new ArrayList<String>(4);
        Collections.addAll(l, "T1", "T2", "T3", "T4");
        return l;
    }
}