package com.dash.headunit.car;

/** Расчёт служит только для диагностики. Время измеряется в миллисекундах по часам elapsedRealtime(). */
final class ComfortPolicy {
    private long started = -1;
    private boolean manual;
    private boolean finished;

    String preview(long now, int engine, int seat, Float outside, int threshold,
                   int delaySeconds, int maxLevel) {
        if (engine == 0) {
            started = -1;
            manual = finished = false;
            return "engine-off";
        }
        if (engine != 1) return "unknown-engine";
        if (started < 0) started = now;
        if (seat > 0 && seat <= maxLevel) manual = true;
        if (manual) return "seat-already-used";
        if (finished) return "evaluated";
        if (now - started < delaySeconds * 1000L) return "waiting";
        if (seat != 0) return "unknown-seat";
        if (outside == null || !Float.isFinite(outside) || outside < -40 || outside > 60)
            return "unknown-temperature";
        finished = true;
        if (outside >= threshold) return "warm";
        int level = outside < -10 ? 3 : outside < 0 ? 2 : 1;
        return "preview-level=" + Math.min(level, maxLevel);
    }
}
