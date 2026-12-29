import ru.npk.calc.Calc;

import java.util.ArrayList;
import java.util.HashMap;

/** Прогон ядра расчёта на JVM: java -cp build/classes;build/test CalcTest */
public class CalcTest {

    static int failures = 0;

    static void check(String what, double actual, double expected, double eps) {
        boolean ok = Math.abs(actual - expected) <= eps;
        System.out.println((ok ? "OK   " : "FAIL ") + what + ": " + actual +
                (ok ? "" : "  (ожидалось " + expected + ")"));
        if (!ok) failures++;
    }

    public static void main(String[] args) {
        Calc.Model m = new Calc.Model();
        // элементы: 1 N, 2 P, 3 K, 4 Ca, 5 Mg, 6 S; формы: 19 NO3(kof->N 0.23), 13 K2O? нет:
        // в базе оригинала K2O = id 14 (kof 2, 0.83 -> K)
        m.els.put(1, new Calc.El(1, "N", false, -1));
        m.els.put(3, new Calc.El(3, "K", false, -1));
        m.els.put(19, new Calc.El(19, "NO3", true, 7));   // t_kof 7 = 0.23 -> N
        m.els.put(14, new Calc.El(14, "K2O", true, 2));   // t_kof 2 = 0.83 -> K
        m.kofs.put(7, new Calc.Kof(7, 0.23, 1));
        m.kofs.put(2, new Calc.Kof(2, 0.83, 3));

        // KNO3: NO3 61.3%, K 38.7% — как на этикетке
        ArrayList<Calc.Comp> kno3 = new ArrayList<Calc.Comp>();
        kno3.add(new Calc.Comp(100, 19, 61.3)); // NO3
        kno3.add(new Calc.Comp(100, 3, 38.7));  // K
        m.comps.put(100, kno3);
        m.fertNames.put(100, "Калиевая селитра");

        //targets: Kult 1: N вега 140, K вега 250
        m.putTarget(1, 1, 0, 140);
        m.putTarget(1, 3, 0, 250);

        // --- тест 1: формула мг/л и пересчёт NO3->N
        ArrayList<Calc.Dose> sol = new ArrayList<Calc.Dose>();
        sol.add(new Calc.Dose(100, 1.0)); // 1 г/л KNO3
        Calc.Result r = Calc.calculate(m, sol, 1, 0);

        Calc.Row no3 = row(r, "NO3");
        Calc.Row n = row(r, "N");
        Calc.Row k = row(r, "K");
        check("NO3 форма, мг/л", no3.mg, 613.0, 0.01);
        check("N из NO3 (x0.23), мг/л", n.mg, 140.99, 0.01);
        check("K, мг/л", k.mg, 387.0, 0.01);
        check("N дефицит < 140", n.colorKind, 2, 0); // 140.99 в норме

        // --- тест 2: EC KNO3 1 г/л ≈ 1.43 мСм/см (идеальный раствор)
        check("EC KNO3 1 г/л", r.ec, 1.434, 0.03);
        check("PPM500", r.ppm500, r.ec * 500, 0.001);

        // --- тест 3: исходная вода добавляет мг и EC
        m.water.put(3, 40.0); // 40 мг/л K в исходной воде
        r = Calc.calculate(m, sol, 1, 0);
        no3 = row(r, "NO3"); n = row(r, "N"); k = row(r, "K");
        check("K с водой = 387+40", k.mg, 427.0, 0.01);
        double ecWithoutWater = 1.434;
        boolean grew = r.ec > ecWithoutWater;
        check("EC вырос от воды", grew ? 1 : 0, 1, 0);

        // --- тест 4: подсказка дозы до нормы
        m.water.clear();
        sol.clear();
        sol.add(new Calc.Dose(100, 0.2)); // мало K: 77.4 мг при норме 250
        r = Calc.calculate(m, sol, 1, 0);
        double deficit = 250.0 - row(r, "K").mg;
        check("дефицит K", deficit, 172.6, 0.5);
        ArrayList<Calc.Suggestion> s = Calc.suggestForDeficit(m, 3, deficit);
        if (s.isEmpty()) { System.out.println("FAIL подсказка пуста"); failures++; }
        else check("подсказка KNO3 г/л", s.get(0).grams, deficit / 387.0, 0.01);

        System.out.println(failures == 0 ? "\nВСЕ ТЕСТЫ ПРОШЛИ" : "\nПРОВАЛОВ: " + failures);
        if (failures > 0) System.exit(1);
    }

    static Calc.Row row(Calc.Result r, String name) {
        for (Calc.Row x : r.rows) if (x.name.equals(name)) return x;
        throw new AssertionError("нет строки " + name);
    }
}
