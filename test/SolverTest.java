import ru.npk.calc.Calc;
import ru.npk.calc.Solver;

import java.util.ArrayList;
import java.util.HashMap;

/** Тест Solver на JVM: подобрать соли под профиль N/P/K/Ca/Mg/S. */
public class SolverTest {

    static int failures = 0;

    static void check(String what, double actual, double expected, double eps) {
        boolean ok = Math.abs(actual - expected) <= eps;
        System.out.println((ok ? "OK   " : "FAIL ") + what + ": " + actual +
                (ok ? "" : "  (ожидалось " + expected + ")"));
        if (!ok) failures++;
    }

    static Calc.Model model() {
        Calc.Model m = new Calc.Model();
        // чистые: 1 N, 2 P, 3 K, 4 Ca, 5 Mg, 6 S; формы: 19 NO3(->N 0.23), 20 NH4(->N 0.15),
        // 14 K2O(->K 0.83), 13 P2O5(->P 0.436), 22 MgSO4*7H2O(->Mg 0.099), 17 SO3(->S 0.4)
        m.els.put(1, new Calc.El(1, "N", false, -1));
        m.els.put(2, new Calc.El(2, "P", false, -1));
        m.els.put(3, new Calc.El(3, "K", false, -1));
        m.els.put(4, new Calc.El(4, "Ca", false, -1));
        m.els.put(5, new Calc.El(5, "Mg", false, -1));
        m.els.put(6, new Calc.El(6, "S", false, -1));
        m.els.put(19, new Calc.El(19, "NO3", true, 7));
        m.els.put(20, new Calc.El(20, "NH4", true, 8));
        m.els.put(14, new Calc.El(14, "K2O", true, 2));
        m.els.put(13, new Calc.El(13, "P2O5", true, 1));
        m.els.put(22, new Calc.El(22, "MgSO4*7H2O", true, 10));
        m.els.put(17, new Calc.El(17, "SO3", true, 5));
        m.kofs.put(7, new Calc.Kof(7, 0.23, 1));
        m.kofs.put(8, new Calc.Kof(8, 0.15, 1));
        m.kofs.put(2, new Calc.Kof(2, 0.83, 3));
        m.kofs.put(1, new Calc.Kof(1, 0.436, 2));
        m.kofs.put(10, new Calc.Kof(10, 0.099, 5));
        m.kofs.put(5, new Calc.Kof(5, 0.4, 6));

        // Ca(NO3)2: N 14.9% (нитрат), Ca 17% — как Ca(NO3)2·4H2O
        ArrayList<Calc.Comp> can = new ArrayList<Calc.Comp>();
        can.add(new Calc.Comp(1, 1, 14.9));
        can.add(new Calc.Comp(1, 4, 17.0));
        m.comps.put(1, can);
        m.fertNames.put(1, "Кальциевая селитра");

        // KNO3: NO3 61.3% (форма), K 38.7%
        ArrayList<Calc.Comp> kno3 = new ArrayList<Calc.Comp>();
        kno3.add(new Calc.Comp(2, 19, 61.3));
        kno3.add(new Calc.Comp(2, 3, 38.7));
        m.comps.put(2, kno3);
        m.fertNames.put(2, "Калиевая селитра");

        // KH2PO4 (МКП): P 22.76%, K 28.73%
        ArrayList<Calc.Comp> mkp = new ArrayList<Calc.Comp>();
        mkp.add(new Calc.Comp(3, 2, 22.76));
        mkp.add(new Calc.Comp(3, 3, 28.73));
        m.comps.put(3, mkp);
        m.fertNames.put(3, "Монокалийфосфат");

        // MgSO4*7H2O (форма): Mg 9.86% -> мг через kof 0.099? В базе: содержание формы 98.6%
        ArrayList<Calc.Comp> mgso4 = new ArrayList<Calc.Comp>();
        mgso4.add(new Calc.Comp(4, 22, 98.6)); // 98.6% * 0.099 = 9.76% Mg
        m.comps.put(4, mgso4);
        m.fertNames.put(4, "Сульфат магния");

        // NH4H2PO4 (моноаммонийфосфат): NH4 11.5%, P 26.9%? Упростим: NH4-форма + P
        ArrayList<Calc.Comp> map = new ArrayList<Calc.Comp>();
        map.add(new Calc.Comp(5, 20, 11.5)); // форма NH4 -> N*0.15
        map.add(new Calc.Comp(5, 2, 24.0));
        m.comps.put(5, map);
        m.fertNames.put(5, "Моноаммонийфосфат");

        // постороннее: мочевина (N 46%)
        ArrayList<Calc.Comp> urea = new ArrayList<Calc.Comp>();
        urea.add(new Calc.Comp(6, 1, 46.0));
        m.comps.put(6, urea);
        m.fertNames.put(6, "Карбамид");

        return m;
    }

    public static void main(String[] args) {
        Calc.Model m = model();

        // цель (вега): N 140, P 50, K 250, Ca 90, Mg 50
        HashMap<Integer, Double> targets = new HashMap<Integer, Double>();
        targets.put(1, 140.0); // N
        targets.put(2, 50.0);  // P
        targets.put(3, 250.0); // K
        targets.put(4, 90.0);  // Ca
        targets.put(5, 50.0);  // Mg

        Solver.Options opt = new Solver.Options();
        Solver.Solution s = Solver.solve(m, targets, opt);

        System.out.println("Стратегия: " + s.strategy);
        for (Solver.Item it : s.items) {
            System.out.println("  " + it.name + " — " + String.format("%.4f", it.grams) + " г/л");
        }
        for (Calc.Row r : s.achieved) {
            System.out.println("  " + r.name + ": " + String.format("%.2f", r.mg) +
                    " / " + String.format("%.1f", r.target));
        }
        System.out.println("Соответствие: " + String.format("%.1f", s.matchPct) +
                "%, баланс ионов: " + String.format("%.1f", s.ionBalance) + "%");

        // 99% недостижимо: Ca(NO3)2 — единственный источник Ca и тащит 78.9 мг N,
        // а K и N связаны через KNO3 — компромисс МНК даёт ~98.9-99% match
        check("все цели достигнуты, match >= 98.5%", s.matchPct >= 98.5 ? 1 : 0, 1, 0);
        for (Calc.Row r : s.achieved) {
            // N едет "попутно" с Ca(NO3)2 и KNO3 — допуск 6%; остальное 2%
            double eps = "N".equals(r.name) ? r.target * 0.06 : r.target * 0.02 + 0.05;
            check("цель " + r.name, r.mg, r.target, eps);
        }
        // подсказка вклада: Ca(NO3)2 на 1 г даёт 170 мг Ca
        check("вклад Ca(NO3)2 -> Ca", Solver.contribOf(m, 1, 4), 170.0, 0.01);
        // KNO3 -> N через NO3*kof: 613*0.23 = 141 мг N
        check("вклад KNO3 -> N", Solver.contribOf(m, 2, 1), 613 * 0.23, 0.01);
        // MgSO4*7H2O 98.6% * 0.099 = 9.76 мг Mg
        check("вклад MgSO4 -> Mg", Solver.contribOf(m, 4, 5), 98.6 * 0.099 * 10, 0.01);

        // --- запрет карбамида не ломает решение (он и не должен выбираться при "pure")
        Solver.Options opt2 = new Solver.Options();
        opt2.strategy = "pure";
        Solver.Solution s2 = Solver.solve(m, targets, opt2);
        check("pure: соответствие >= 98.5%", s2.matchPct >= 98.5 ? 1 : 0, 1, 0);

        // --- варианты
        ArrayList<Solver.Solution> vs = Solver.variants(m, targets, new Solver.Options(), 3);
        check("вариантов >= 2", vs.size() >= 2 ? 1 : 0, 1, 0);

        // --- цены и стратегия "минимум цены"
        m.fertPrices.put(1, 200.0); // селитра Ca
        m.fertPrices.put(2, 300.0); // KNO3
        m.fertPrices.put(3, 400.0); // МКП
        m.fertPrices.put(4, 100.0); // MgSO4
        m.fertPrices.put(5, 350.0); // МАФ
        m.fertPrices.put(6, 150.0); // карбамид
        Solver.Options optC = new Solver.Options();
        optC.strategy = "cost";
        Solver.Solution sc = Solver.solve(m, targets, optC);
        System.out.println("Cost-вариант: " + String.format("%.2f", sc.matchPct) +
                "%, " + String.format("%.4f", sc.totalCost) + " ₽/л");
        // cost-режим жертвует точностью ради цены: ~95% вместо ~99% — это нормально
        check("cost: соответствие >= 94%", sc.matchPct >= 94.0 ? 1 : 0, 1, 0);
        check("cost: стоимость посчитана", (sc.totalCost > 0) ? 1 : 0, 1, 0);
        // K для cost-варианта: KNO3 даёт 387 мг K на 300₽/кг = 1.29 мг/₽,
        // МКП 287.3 на 400 = 0.72 мг/₽ → K должен идти из KNO3 (если есть в рецепте)
        boolean kno3In = false;
        for (Solver.Item it : sc.items) if (it.fertId == 2) kno3In = true;
        check("cost: K из KNO3 (дешевле МКП)", kno3In ? 1 : 0, 1, 0);

        // --- запрет: убираем МКП — фосфор должен пойти из моноаммонийфосфата
        Solver.Options optB = new Solver.Options();
        optB.banned.add(3);
        Solver.Solution sb = Solver.solve(m, targets, optB);
        boolean mkpIn = false;
        for (Solver.Item it : sb.items) if (it.fertId == 3) mkpIn = true;
        check("banned: МКП исключён из рецепта", mkpIn ? 1 : 0, 0, 0);
        double pMg = 0;
        for (Calc.Row r : sb.achieved) if ("P".equals(r.name)) pMg = r.mg;
        check("banned: P достигнут без МКП", pMg, 50.0, 50.0 * 0.02 + 0.05);

        // --- баланс ионов считается
        check("баланс 0..100", (s.ionBalance >= 0 && s.ionBalance <= 100) ? 1 : 0, 1, 0);

        System.out.println(failures == 0 ? "\nВСЕ ТЕСТЫ ПРОШЛИ" : "\nПРОВАЛОВ: " + failures);
        if (failures > 0) System.exit(1);
    }
}
