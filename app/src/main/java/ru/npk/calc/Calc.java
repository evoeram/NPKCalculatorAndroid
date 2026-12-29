package ru.npk.calc;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.TreeMap;

/** Расчёт концентраций — портирован из NPKcalculator v1.27 (Delphi).
 *
 *  мг/л (формы)  = кол-во г/л × содержание % × 10
 *  если форма — оксид/связанная форма с коэффициентом (t_kof),
 *  то в чистый элемент добавляется мг/л × коэффициент.
 *
 *  Класс полностью чистая Java (без Android) — тестируется на JVM (см. test/CalcTest.java).
 */
public final class Calc {

    // ================= модель данных =================

    public static class El {
        public final int id;
        public final String name;
        public final boolean oxide;
        public final int idKof; // -1 если нет
        public El(int id, String name, boolean oxide, int idKof) {
            this.id = id; this.name = name; this.oxide = oxide; this.idKof = idKof;
        }
    }

    public static class Kof {
        public final int id;
        public final double factor;
        public final int targetId;
        public Kof(int id, double factor, int targetId) {
            this.id = id; this.factor = factor; this.targetId = targetId;
        }
    }

    public static class Comp {
        public final int fert;
        public final int el;
        public final double percent;
        public Comp(int fert, int el, double percent) {
            this.fert = fert; this.el = el; this.percent = percent;
        }
    }

    /** Доза удобрения в составе раствора, grams — г/л. */
    public static class Dose {
        public final int fert;
        public final double grams;
        public Dose(int fert, double grams) { this.fert = fert; this.grams = grams; }
    }

    /** Снимок всех данных для расчёта. Строится Db.loadModel(). */
    public static class Model {
        public final HashMap<Integer, El> els = new HashMap<Integer, El>();
        public final HashMap<Integer, Kof> kofs = new HashMap<Integer, Kof>();
        public final HashMap<Integer, ArrayList<Comp>> comps = new HashMap<Integer, ArrayList<Comp>>();
        public final HashMap<Integer, String> fertNames = new HashMap<Integer, String>();
        public final HashMap<Integer, Double> fertPrices = new HashMap<Integer, Double>(); // ₽/кг
        /** Исходная вода: elId -> мг/л. */
        public final HashMap<Integer, Double> water = new HashMap<Integer, Double>();
        /** key = kult*1000000 + el*10 + phase (0=вега, 1=цветение) -> мг/л */
        public final HashMap<Long, Double> targets = new HashMap<Long, Double>();

        public void putTarget(int kult, int el, int phase, double mg) {
            targets.put(key(kult, el, phase), mg);
        }
        public double target(int kult, int el, int phase) {
            Double v = targets.get(key(kult, el, phase));
            return v == null ? 0 : v;
        }
        private static long key(int kult, int el, int phase) {
            return kult * 1000000L + el * 10L + phase;
        }
        public El el(int id) { return els.get(id); }
        public Kof kof(int id) { return id <= 0 ? null : kofs.get(id); }
        public ArrayList<Comp> comp(int fert) {
            ArrayList<Comp> c = comps.get(fert);
            return c == null ? new ArrayList<Comp>() : c;
        }
    }

    // ================= результат =================

    public static class Row {
        public final int elId;
        public final String name;
        public double mg;      // всего мг/л (удобрения + вода)
        public double fertMg;  // из удобрений
        public double waterMg; // из исходной воды
        public double target;
        public int colorKind;  // 0 нет, 1 дефицит, 2 норма, 3 перебор, 4 инфо
        public Row(int elId, String name, double fertMg, double waterMg, double target) {
            this.elId = elId; this.name = name;
            this.fertMg = fertMg; this.waterMg = waterMg;
            this.mg = fertMg + waterMg; this.target = target;
        }
        public double delta() { return mg - target; }
    }

    public static class Result {
        public final ArrayList<Row> rows = new ArrayList<Row>();
        public double ec;      // мСм/см (при 25 °C, идеальный раствор)
        public double ppm500;  // EC × 500 (шкала 500, ms)
        public double ppm700;  // EC × 700 (шкала 700, Bluelab/Truncheon)
        public double totalMg;
    }

    // ================= расчёт =================

    /**
     * @param solution дозы удобрений, grams — г/л
     * @param kultId   программа питания
     * @param phase    0 = вега, 1 = цветение
     */
    public static Result calculate(Model m, ArrayList<Dose> solution, int kultId, int phase) {
        // мг/л по элементам: elId -> [форма, чистый]
        TreeMap<Integer, double[]> mg = new TreeMap<Integer, double[]>();
        for (Dose it : solution) {
            if (it.grams <= 0) continue;
            for (Comp c : m.comp(it.fert)) {
                if (c.percent <= 0) continue;
                double v = it.grams * c.percent * 10.0; // г/л × % × 10 = мг/л
                double[] a = mg.get(c.el);
                if (a == null) { a = new double[2]; mg.put(c.el, a); }
                a[0] += v;
                El e = m.el(c.el);
                if (e != null && e.oxide && e.idKof > 0) {
                    Kof k = m.kof(e.idKof);
                    if (k != null) {
                        double[] t = mg.get(k.targetId);
                        if (t == null) { t = new double[2]; mg.put(k.targetId, t); }
                        t[1] += v * k.factor;
                    }
                }
            }
        }

        Result res = new Result();

        for (Integer elId : mg.keySet()) {
            double[] a = mg.get(elId);
            double fertMg = a[0] + a[1];
            double waterMg = m.water.containsKey(elId) ? m.water.get(elId) : 0;
            if (fertMg < 1e-9 && waterMg < 1e-9) continue;
            El e = m.el(elId);
            String name = e != null ? e.name : ("#" + elId);
            double t = m.target(kultId, elId, phase);
            Row r = new Row(elId, name, fertMg, waterMg, t);
            r.colorKind = colorKind(r.mg, t);
            res.rows.add(r);
            res.totalMg += r.mg;
        }
        res.ec = estimateEc(m, mg);
        res.ppm500 = res.ec * 500;
        res.ppm700 = res.ec * 700;
        return res;
    }

    /** Оценка EC по молярной электропроводности основных ионов (25 °C, бесконечное разведение).
     *  EC [мСм/см] = Σ λ_i [См·см²/моль] × c_i [моль/л] / 1000 × 1000 → Σ λ×(мг/л / M)/1000.
     *  Азот: NO3- (прямой N и из NO3-форм), NH4+ (из NH4-форм) раздельно. */
    static double estimateEc(Model m, TreeMap<Integer, double[]> mg) {
        double nNo3 = 0, nNh4 = 0;
        // азот: разделяем по источнику
        for (Integer elId : mg.keySet()) {
            double[] a = mg.get(elId);
            double pure = a[1];
            if (pure <= 0) continue;
            El e = m.el(elId);
            if (e == null) continue;
            if ("N".equals(e.name)) nNo3 += pure; // прямой N считаем нитратным
        }
        // формы NO3/NH4 добавили pure N через kof — уточняем по названиям форм
        for (Integer elId : mg.keySet()) {
            El e = m.el(elId);
            if (e == null || !e.oxide || e.idKof <= 0) continue;
            Kof k = m.kof(e.idKof);
            if (k == null) continue;
            El tgt = m.el(k.targetId);
            if (tgt == null || !"N".equals(tgt.name)) continue;
            double[] a = mg.get(elId);
            double derivedN = a[1] * k.factor;
            if (e.name.startsWith("NH4")) { nNh4 += derivedN; nNo3 -= derivedN; }
        }
        double ec = 0;
        ec += 71.5 * (nNo3 / 14.007) / 1000;      // NO3-
        ec += 73.5 * (nNh4 / 14.007) / 1000;      // NH4+
        ec += ion(m, mg, "P", 30.974, 50.0);   // H2PO4- ~50
        ec += ion(m, mg, "K", 39.098, 73.5);   // K+
        ec += ion(m, mg, "Ca", 40.078, 119.0); // Ca2+
        ec += ion(m, mg, "Mg", 24.305, 106.1); // Mg2+
        ec += ion(m, mg, "S", 32.065, 160.0);  // SO4 2-
        ec += ion(m, mg, "Cl", 35.45, 76.3);   // Cl-
        ec += ion(m, mg, "Na", 22.99, 50.1);   // Na+
        // вода
        for (HashMap.Entry<Integer, Double> w : m.water.entrySet()) {
            El e = m.el(w.getKey());
            if (e == null || w.getValue() <= 0) continue;
            ec += singleIonEc(e.name, w.getValue());
        }
        return ec;
    }

    private static double ion(Model m, TreeMap<Integer, double[]> mg, String pureName,
                              double molar, double lambda) {
        double sum = 0;
        for (HashMap.Entry<Integer, double[]> en : mg.entrySet()) {
            El e = m.el(en.getKey());
            if (e == null || e.oxide) continue; // чистые элементы: см. ниже
            if (pureName.equals(e.name)) sum += en.getValue()[0] + en.getValue()[1];
        }
        // оксидные формы внесли вклад в чистый элемент через kof — берём из чистой суммы
        for (HashMap.Entry<Integer, double[]> en : mg.entrySet()) {
            El e = m.el(en.getKey());
            if (e == null || !e.oxide) continue;
            if (pureName.equals(e.name)) sum += en.getValue()[1];
        }
        return lambda * (sum / molar) / 1000.0;
    }

    /** EC-вклад одного иона из воды по имени элемента, mg — мг/л элемента. */
    static double singleIonEc(String name, double mg) {
        if ("N".equals(name))   return 71.5 * (mg / 14.007) / 1000;
        if ("P".equals(name))   return 50.0 * (mg / 30.974) / 1000;
        if ("K".equals(name))   return 73.5 * (mg / 39.098) / 1000;
        if ("Ca".equals(name))  return 119.0 * (mg / 40.078) / 1000;
        if ("Mg".equals(name))  return 106.1 * (mg / 24.305) / 1000;
        if ("S".equals(name))   return 160.0 * (mg / 32.065) / 1000;
        if ("Cl".equals(name))  return 76.3 * (mg / 35.45) / 1000;
        if ("Na".equals(name))  return 50.1 * (mg / 22.99) / 1000;
        return 0;
    }

    /** Подсказка: какие удобрения и сколько г/л добавят дефицит def мг/л элемента elId. */
    public static class Suggestion {
        public final int fertId;
        public final String name;
        public final double grams; // г/л до нормы
        public Suggestion(int fertId, String name, double grams) {
            this.fertId = fertId; this.name = name; this.grams = grams;
        }
    }

    public static ArrayList<Suggestion> suggestForDeficit(Model m, int elId, double deficit) {
        ArrayList<Suggestion> out = new ArrayList<Suggestion>();
        for (HashMap.Entry<Integer, String> f : m.fertNames.entrySet()) {
            double perGram = 0; // мг/л элемента на 1 г/л удобрения
            for (Comp c : m.comp(f.getKey())) {
                if (c.percent <= 0) continue;
                El e = m.el(c.el);
                if (e == null) continue;
                if (c.el == elId) { perGram += c.percent * 10; continue; }
                if (e.oxide && e.idKof > 0) {
                    Kof k = m.kof(e.idKof);
                    if (k != null && k.targetId == elId) perGram += c.percent * 10 * k.factor;
                }
            }
            if (perGram > 1e-9) out.add(new Suggestion(f.getKey(), f.getValue(), deficit / perGram));
        }
        java.util.Collections.sort(out, new java.util.Comparator<Suggestion>() {
            public int compare(Suggestion a, Suggestion b) {
                return Double.compare(a.grams, b.grams);
            }
        });
        return out;
    }

    public static int colorKind(double mg, double target) {
        if (mg <= 0.0000001) return 0;
        if (target <= 0.0000001) return 4;         // элемент вне программы — инфо
        if (mg < target * 0.9) return 1;           // дефицит
        if (mg <= target * 1.15) return 2;         // норма
        return 3;                                  // перебор
    }

    public static double totalMg(ArrayList<Row> rows) {
        double s = 0;
        for (Row r : rows) s += r.mg;
        return s;
    }
}
