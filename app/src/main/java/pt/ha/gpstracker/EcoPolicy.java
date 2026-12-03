package pt.ha.gpstracker;

/** Pure decision logic, independent of Android; original implementation. */
final class EcoPolicy {
    enum Motion { UNKNOWN, STILL, WALK, TRAVEL }
    static final class Plan {
        final long intervalMs;
        final boolean highAccuracy;
        final String label;
        Plan(long ms, boolean high, String label) {
            intervalMs=ms; highAccuracy=high; this.label=label;
        }
    }
    static Plan choose(Motion motion, int battery, boolean charging, int idleMinutes) {
        if (charging) return new Plan(10000L, true, "A carregar");
        if (battery >= 0 && battery < 20) return new Plan(600000L, false, "Bateria baixa");
        switch (motion) {
            case TRAVEL: return new Plan(30000L, true, "Em viagem");
            case WALK: return new Plan(120000L, true, "Em movimento");
            case STILL: return new Plan(Math.max(1, idleMinutes)*60000L, false, "Repouso ECO");
            default: return new Plan(120000L, false, "A avaliar movimento");
        }
    }
    static Motion classify(boolean speedReliable, float speed, boolean comparable, float distance, float uncertainty, int quietSamples) {
        if (speedReliable && speed >= 5f) return Motion.TRAVEL;
        if ((speedReliable && speed >= 0.8f) || (comparable && distance > Math.max(50f, uncertainty))) return Motion.WALK;
        if (comparable && distance <= Math.max(25f, uncertainty) && (!speedReliable || speed < 0.8f))
            return quietSamples >= 2 ? Motion.STILL : Motion.UNKNOWN;
        return Motion.UNKNOWN;
    }
}
