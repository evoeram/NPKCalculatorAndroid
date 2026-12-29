package ru.npk.calc;

/** Этап 5.1: калькулятор VPD (дефицит давления пара).
 *  Формула Тетенса: es(T) = 0.61078 × exp(17.27·T / (T+237.3)), кПа.
 *  VPD = es(T) × (1 − RH/100).
 *  Чистая Java — тестируется на JVM (test/VpdTest.java). */
public final class Vpd {

    private Vpd() { }

    /** Давление насыщенного пара, кПа, при температуре T °C. */
    public static double svs(double t) {
        return 0.61078 * Math.exp(17.27 * t / (t + 237.3));
    }

    /** VPD, кПа. t — температура воздуха, rh — относительная влажность, %. */
    public static double vpd(double t, double rh) {
        return svs(t) * (1 - rh / 100.0);
    }

    /** Влажность %, при которой достигается целевой VPD при температуре t. */
    public static double rhForVpd(double t, double targetVpd) {
        return (1 - targetVpd / svs(t)) * 100.0;
    }

    /** Зона по VPD. */
    public static int zone(double vpd) {
        if (vpd < 0.4) return 0;    // слишком влажно: риск плесени, слабый транспирационный поток
        if (vpd <= 1.6) return 1;   // рабочая зона
        return 2;                   // слишком сухо: стресс, закрутка листьев
    }

    public static String zoneName(int zone) {
        if (zone == 0) return "низкий VPD — влажно";
        if (zone == 1) return "рабочая зона";
        return "высокий VPD — сухо";
    }

    public static String advice(int zone, int phase) {
        // phase: 0 = вега (цель ~0.8–1.1 кПа), 1 = цветение (1.2–1.6 кПа)
        double lo = phase == 0 ? 0.8 : 1.2;
        double hi = phase == 0 ? 1.1 : 1.6;
        if (zone == 0) return "Цель на этой фазе " + lo + "–" + hi +
                " кПа: снизьте влажность или поднимите температуру.";
        if (zone == 2) return "Цель на этой фазе " + lo + "–" + hi +
                " кПа: повысьте влажность или снизьте температуру.";
        return "На этой фазе оптимально " + lo + "–" + hi + " кПа.";
    }
}
