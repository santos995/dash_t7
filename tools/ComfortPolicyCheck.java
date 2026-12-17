package com.dash.headunit.car;

public class ComfortPolicyCheck {
    static void check(String expected, String actual) {
        if (!expected.equals(actual)) throw new AssertionError(expected + " != " + actual);
    }

    static String sample(ComfortPolicy p, long ms, int engine, int seat, Float t) {
        return p.preview(ms, engine, seat, t, 5, 20, 3);
    }

    public static void main(String[] args) {
        Float[] temps = {-11f, -10f, -1f, 0f, 4.9f, 5f, null, Float.NaN};
        String[] results = {"preview-level=3", "preview-level=2", "preview-level=2",
                "preview-level=1", "preview-level=1", "warm", "unknown-temperature", "unknown-temperature"};
        for (int i = 0; i < temps.length; i++) {
            ComfortPolicy p = new ComfortPolicy();
            check("waiting", sample(p, 0, 1, 0, temps[i]));
            check(results[i], sample(p, 20000, 1, 0, temps[i]));
        }
        ComfortPolicy p = new ComfortPolicy();
        check("unknown-engine", sample(p, 0, -1, 0, -20f));
        check("seat-already-used", sample(p, 1, 1, 2, -20f));
        check("seat-already-used", sample(p, 30000, 1, 0, -20f));
        check("engine-off", sample(p, 31000, 0, 0, -20f));
        check("waiting", sample(p, 32000, 1, 0, -20f));
        check("unknown-seat", sample(p, 52000, 1, -1, -20f));
        check("preview-level=2", p.preview(54000, 1, 0, -20f, 5, 20, 2));
        check("evaluated", sample(p, 56000, 1, 0, -20f));
        System.out.println("24 checks passed");
    }
}
