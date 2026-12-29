import ru.npk.calc.Vpd;

/** Тесты этапа 5.1: VPD (формула Тетенса). */
public class VpdTest {

    static int failures = 0;

    static void check(String what, double actual, double expected, double eps) {
        boolean ok = Math.abs(actual - expected) <= eps;
        System.out.println((ok ? "OK   " : "FAIL ") + what + ": " + actual +
                (ok ? "" : "  (ожидалось " + expected + ")"));
        if (!ok) failures++;
    }

    static void check(String what, boolean ok) {
        System.out.println((ok ? "OK   " : "FAIL ") + what);
        if (!ok) failures++;
    }

    public static void main(String[] args) {
        // Давление насыщенного пара: 25 °C → 3.168 кПа, 20 °C → 2.338 кПа, 30 °C → 4.245 кПа
        check("SVS 25 °C", Vpd.svs(25), 3.168, 0.01);
        check("SVS 20 °C", Vpd.svs(20), 2.338, 0.01);
        check("SVS 30 °C", Vpd.svs(30), 4.245, 0.02);

        // VPD: 25 °C / 60% → 1.267 кПа; 25 °C / 100% → 0; 22 °C / 55% → 1.19
        check("VPD 25/60", Vpd.vpd(25, 60), 1.267, 0.01);
        check("VPD 25/100", Vpd.vpd(25, 100), 0.0, 1e-9);
        check("VPD 22/55", Vpd.vpd(22, 55), 1.19, 0.02);

        // Обратная задача: при 25 °C целевой VPD 1.267 → RH 60%
        check("RH для VPD 1.267 при 25 °C", Vpd.rhForVpd(25, 1.267), 60.0, 0.1);
        check("RH монотонно падает с ростом целевого VPD",
                Vpd.rhForVpd(25, 1.0) > Vpd.rhForVpd(25, 1.5));

        // Зоны
        check("0.2 кПа — низкий", Vpd.zone(0.2) == 0);
        check("1.0 кПа — норма", Vpd.zone(1.0) == 1);
        check("2.5 кПа — высокий", Vpd.zone(2.5) == 2);
        check("граница 0.4 — уже норма", Vpd.zone(0.4) == 1);
        check("граница 1.6 — ещё норма", Vpd.zone(1.6) == 1);
        check("имена зон непустые", Vpd.zoneName(0).contains("влажно")
                && Vpd.zoneName(1).contains("рабочая") && Vpd.zoneName(2).contains("сухо"));

        System.out.println(failures == 0 ? "\nВСЕ ТЕСТЫ ПРОШЛИ" : "\nПРОВАЛОВ: " + failures);
        if (failures > 0) System.exit(1);
    }
}
