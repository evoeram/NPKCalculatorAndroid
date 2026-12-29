import ru.npk.calc.Profiles;
import ru.npk.calc.Wega;

import java.util.HashMap;

/** Тесты этапа 4: парсер .hpg (WEGA HPG) и библиотека профилей. */
public class WegaTest {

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

    // Настоящий пример из wega-hpg/examples/Томат-плодоношение.hpg (сокращён до значимых полей)
    static final String TOMAT = "version=Hydroponic Profile Generator 0.085 https://github.com/siv237/HPG\n" +
            "Comment=Томат-плодоношение\n" +
            "N=184.69\n" +
            "NH4=11.6\n" +
            "NO3=173.1\n" +
            "P=50\n" +
            "K=369.39\n" +
            "Ca=205.21\n" +
            "Mg=46.17\n" +
            "S=165.83\n" +
            "CaNO3_Ca=16.972\n" +
            "Fe=2000\n" +
            "Mn=550\n" +
            "B=500\n" +
            "Zn=330\n" +
            "Cu=63\n" +
            "Mo=63\n" +
            "Co=0\n" +
            "Si=0\n" +
            "dFe=20.1\n" +
            "glCaNO3=600\n" +
            "V=10\n";

    public static void main(String[] args) {
        Wega.Profile p = Wega.parse(TOMAT, "file.hpg");
        check("имя из Comment", "Томат-плодоношение".equals(p.name));
        check("N (общий)", p.vals.get("N"), 184.69, 0.01);
        check("P", p.vals.get("P"), 50.0, 0.01);
        check("K", p.vals.get("K"), 369.39, 0.01);
        check("Ca", p.vals.get("Ca"), 205.21, 0.01);
        check("Mg", p.vals.get("Mg"), 46.17, 0.01);
        check("S", p.vals.get("S"), 165.83, 0.01);
        check("Fe 2000 мкг/л → 2 мг/л", p.vals.get("Fe"), 2.0, 0.001);
        check("Mn 550 → 0.55", p.vals.get("Mn"), 0.55, 0.001);
        check("Zn 330 → 0.33", p.vals.get("Zn"), 0.33, 0.001);
        check("Mo 63 → 0.063", p.vals.get("Mo"), 0.063, 0.001);
        check("соль CaNO3_Ca не попала в элементы", !p.vals.containsKey("CaNO3_Ca"));
        check("разбавление dFe не попало", !p.vals.containsKey("dFe"));
        check("V не попал", !p.vals.containsKey("V"));
        check("элементов >= 12", p.vals.size() >= 12);

        // fallback имени
        Wega.Profile p2 = Wega.parse("N=100\nP=50\n", "Огурец.hpg");
        check("имя из имени файла без .hpg", "Огурец".equals(p2.name));
        check("файл без Comment: элементов 2", p2.vals.size(), 2, 0);

        // --- 4.1 библиотека профилей: все макро заполнены в обеих фазах
        for (Profiles.Preset pr : Profiles.all()) {
            String[] macro = {"N", "P", "K", "Ca", "Mg", "S"};
            boolean ok = true;
            for (String m : macro) {
                double[] v = pr.els.get(m);
                if (v == null || v[0] <= 0 || v[1] <= 0) ok = false;
            }
            check("профиль «" + pr.name + "»: все макро заданы в обеих фазах", ok);
            double[] n = pr.els.get("N");
            check("профиль «" + pr.name + "»: N в диапазоне 50..250", n[0] > 50 && n[0] < 250 && n[1] > 50 && n[1] < 250);
        }

        System.out.println(failures == 0 ? "\nВСЕ ТЕСТЫ ПРОШЛИ" : "\nПРОВАЛОВ: " + failures);
        if (failures > 0) System.exit(1);
    }
}
