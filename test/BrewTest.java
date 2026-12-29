import ru.npk.calc.Brew;
import ru.npk.calc.Calc;

import java.util.ArrayList;
import java.util.HashMap;

/** Тесты этапа 3: маточники, баки A/B, осадки, подкисление. */
public class BrewTest {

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

    /** Минимальная модель: Ca(NO3)2 (1), KNO3 (2), МКП (3), MgSO4 (4), хелат Fe (5). */
    static Calc.Model model() {
        Calc.Model m = new Calc.Model();
        m.els.put(1, new Calc.El(1, "N", false, -1));
        m.els.put(2, new Calc.El(2, "P", false, -1));
        m.els.put(3, new Calc.El(3, "K", false, -1));
        m.els.put(4, new Calc.El(4, "Ca", false, -1));
        m.els.put(5, new Calc.El(5, "Mg", false, -1));
        m.els.put(6, new Calc.El(6, "S", false, -1));
        m.els.put(7, new Calc.El(7, "Fe", false, -1));
        // Ca(NO3)2: N 14.9%, Ca 17%
        ArrayList<Calc.Comp> can = new ArrayList<Calc.Comp>();
        can.add(new Calc.Comp(1, 1, 14.9));
        can.add(new Calc.Comp(1, 4, 17.0));
        m.comps.put(1, can);
        m.fertNames.put(1, "Кальциевая Селитра Ca(NO3)2");
        // KNO3: K 38.7%
        ArrayList<Calc.Comp> kno3 = new ArrayList<Calc.Comp>();
        kno3.add(new Calc.Comp(2, 3, 38.7));
        m.comps.put(2, kno3);
        m.fertNames.put(2, "Калиевая Селитра KNO3");
        // МКП: P 22.76%, K 28.73%
        ArrayList<Calc.Comp> mkp = new ArrayList<Calc.Comp>();
        mkp.add(new Calc.Comp(3, 2, 22.76));
        mkp.add(new Calc.Comp(3, 3, 28.73));
        m.comps.put(3, mkp);
        m.fertNames.put(3, "Монокалийфосфат");
        // MgSO4: Mg 9.8%, S 12.9%
        ArrayList<Calc.Comp> mgs = new ArrayList<Calc.Comp>();
        mgs.add(new Calc.Comp(4, 5, 9.8));
        mgs.add(new Calc.Comp(4, 6, 12.9));
        m.comps.put(4, mgs);
        m.fertNames.put(4, "Сульфат магния MgSO4");
        // хелат Fe-DTPA: Fe 7%
        ArrayList<Calc.Comp> fe = new ArrayList<Calc.Comp>();
        fe.add(new Calc.Comp(5, 7, 7.0));
        m.comps.put(5, fe);
        m.fertNames.put(5, "Хелат железа Fe-DTPA 7%");
        return m;
    }

    static ArrayList<Calc.Dose> doses(double... pairs) {
        ArrayList<Calc.Dose> d = new ArrayList<Calc.Dose>();
        for (int i = 0; i < pairs.length; i += 2) d.add(new Calc.Dose((int) pairs[i], pairs[i + 1]));
        return d;
    }

    public static void main(String[] args) {
        Calc.Model m = model();

        // --- 3.1 маточник ×100
        ArrayList<Calc.Dose> d = doses(1, 0.5, 3, 0.2, 4, 0.5);
        ArrayList<Brew.StockLine> st = Brew.stock(m, d, 100, 10);
        check("маточник: строк", st.size(), 3, 0);
        check("маточник: Ca(NO3)2 50 г/л конц", st.get(0).gramsPerL, 50.0, 1e-9);
        check("маточник: дозировка 10 мл/л", st.get(0).mlPerL, 10.0, 1e-9);
        check("маточник: 500 г на 10 л бака", st.get(0).gramsTotal, 500.0, 1e-9);
        check("маточник: Ca(NO3)2 в пределах растворимости", !st.get(0).overSolubility);
        // KNO3 2 г/л ×200 = 400 г/л > 310 — предупреждение
        ArrayList<Brew.StockLine> st2 = Brew.stock(m, doses(2, 2.0), 200, 0);
        check("маточник: KNO3 400 г/л — превышение", st2.get(0).overSolubility);
        check("маточник: предел KNO3 = 310", st2.get(0).solubility, 310.0, 0.1);
        ArrayList<Brew.StockLine> st3 = Brew.stock(m, doses(2, 2.0), 100, 0);
        check("маточник: KNO3 200 г/л — ок", !st3.get(0).overSolubility);

        // --- 3.2 баки A/B
        Brew.TankSplit ts = Brew.splitTanks(m, doses(1, 0.5, 2, 0.4, 3, 0.2, 4, 0.5, 5, 0.02), 100, 0);
        check("A: только Ca-соль и Fe", ts.tankA.size() == 2
                && ts.tankA.get(0).fertId == 1 && ts.tankA.get(1).fertId == 5);
        check("B: KNO3, МКП, MgSO4", ts.tankB.size() == 3
                && ts.tankB.get(0).fertId == 2 && ts.tankB.get(1).fertId == 3 && ts.tankB.get(2).fertId == 4);
        check("A: 50 г/л конц", ts.tankA.get(0).gramsPerL, 50.0, 1e-9);

        // --- 3.3 осадки
        HashMap<String, Double> norm = new HashMap<String, Double>();
        norm.put("Ca", 90.0);
        norm.put("S", 78.0);
        check("осадки: обычный рецепт чист", Brew.precipitationWarnings(norm).isEmpty());
        HashMap<String, Double> bad = new HashMap<String, Double>();
        bad.put("Ca", 300.0);
        bad.put("S", 300.0); // [Ca]=7.5мМ × [SO4]=9.4мМ = 7e-5 > 2.4e-5
        check("осадки: 300Ca+300S — гипс", !Brew.precipitationWarnings(bad).isEmpty());
        HashMap<String, Double> border = new HashMap<String, Double>();
        border.put("Ca", 200.0);
        border.put("S", 150.0); // 5e-3 × 4.7e-3 = 2.34e-5 — пограничное
        check("осадки: 200Ca+150S — предупреждение", !Brew.precipitationWarnings(border).isEmpty());
        HashMap<String, Double> fep = new HashMap<String, Double>();
        fep.put("Fe", 5.0);
        fep.put("P", 60.0);
        check("осадки: Fe+P — хелат", !Brew.precipitationWarnings(fep).isEmpty());

        // --- 3.4 подкисление
        // 250 мг/л CaCO3 = 5 мЭкв/л; H3PO4 85% (14.6 мЭкв/мл) → 0.3425 мл/л
        Brew.AcidResult a = Brew.acidDose(250, 1, 0);
        check("кислота: H3PO4 мл/л", a.mlPerL, 0.3425, 0.005);
        check("кислота: добавка P ~154 мг/л", a.addedP, 154.0, 5.0);
        check("кислота: HNO3 не даёт P", Brew.acidDose(250, 0, 0).addedP, 0.0, 1e-9);
        // HNO3: 5 мЭкв / 12.0 = 0.4167 мл/л, N = 0.4167×12×14.007 = 70 мг/л
        Brew.AcidResult an = Brew.acidDose(250, 0, 40);
        check("кислота: HNO3 мл/л", an.mlPerL, 0.4167, 0.005);
        check("кислота: добавка N ~70 мг/л", an.addedN, 70.0, 2.0);
        check("кислота: 16.7 мл на 40 л", an.mlTotal, 16.67, 0.2);
        // осмос: щёлочность 0 → 0 мл
        check("кислота: осмос — кислота не нужна", Brew.acidDose(0, 0, 0).mlPerL, 0.0, 1e-9);

        System.out.println(failures == 0 ? "\nВСЕ ТЕСТЫ ПРОШЛИ" : "\nПРОВАЛОВ: " + failures);
        if (failures > 0) System.exit(1);
    }
}
