package ru.npk.calc;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.TreeMap;

/** Этап 2: обратный расчёт — подбор удобрений под целевой профиль (аналог Hydroodo/NPK CaMg).
 *
 *  Алгоритм:
 *  1) NNLS — взвешенный метод наименьших квадратов с ограничением x >= 0
 *     (проецируемый градиент): минимизируется Σ ((достигнуто-цель)/цель)².
 *  2) Прореживание: остаются значимые дозы.
 *  3) Жадная доводка на опоре: добор недоборов + trim переборов.
 *  4) Полировка: покоординатный подъём matchPct — дозы двигаются/удаляются,
 *     пока среднее соответствие растёт (гасит переборы ради недостижимых целей).
 *
 *  % соответствия — среднее по элементам max(0, 1 − |отклонение|/цель).
 *  Чистая Java — тестируется на JVM (test/SolverTest.java).
 */
public final class Solver {

    public static class Options {
        /** Пусто = все удобрения модели. */
        public java.util.HashSet<Integer> allowed = new java.util.HashSet<Integer>();
        /** Запрещённые удобрения. */
        public java.util.HashSet<Integer> banned = new java.util.HashSet<Integer>();
        /** "ls" (по умолчанию) — МНК-оптимум; "greedy" — жадный подбор; "cost" — минимум цены. */
        public String strategy = "ls";
        /** Относительный допуск соответствия (0.05 = ±5%). */
        public double tol = 0.05;
    }

    public static class Item {
        public final int fertId;
        public final String name;
        public final double grams; // г/л
        public Item(int fertId, String name, double grams) {
            this.fertId = fertId; this.name = name; this.grams = grams;
        }
    }

    public static class Solution {
        public final ArrayList<Item> items = new ArrayList<Item>();
        public double matchPct;    // % соответствия целевому профилю
        public double ionBalance;  // дисбаланс ионов, % (0 = идеал)
        public double totalMg;
        public final ArrayList<Calc.Row> achieved = new ArrayList<Calc.Row>();
        public String strategy;
        /** Стоимость рецепта, ₽/л (Σ доза_г/л × цена_₽/кг / 1000). */
        public double totalCost;
        public double score() { return matchPct - ionBalance * 0.25; }
    }

    /** Вклад удобрения в элемент, мг/л на 1 г/л (с учётом оксидных коэффициентов). */
    public static double contribOf(Calc.Model m, int fertId, int elId) {
        double s = 0;
        for (Calc.Comp c : m.comp(fertId)) {
            if (c.percent <= 0) continue;
            if (c.el == elId) { s += c.percent * 10; continue; }
            Calc.El e = m.el(c.el);
            if (e != null && e.oxide && e.idKof > 0) {
                Calc.Kof k = m.kof(e.idKof);
                if (k != null && k.targetId == elId) s += c.percent * 10 * k.factor;
            }
        }
        return s;
    }

    /** Все элементы, которые удобрение затрагивает. */
    private static ArrayList<Integer> touched(Calc.Model m, int fertId) {
        ArrayList<Integer> out = new ArrayList<Integer>();
        for (Calc.Comp c : m.comp(fertId)) {
            if (c.percent <= 0) continue;
            if (!out.contains(c.el)) out.add(c.el);
            Calc.El e = m.el(c.el);
            if (e != null && e.oxide && e.idKof > 0) {
                Calc.Kof k = m.kof(e.idKof);
                if (k != null && !out.contains(k.targetId)) out.add(k.targetId);
            }
        }
        return out;
    }

    // ==================== публичный вход ====================

    public static Solution solve(Calc.Model m, HashMap<Integer, Double> targets, Options opt) {
        ArrayList<Integer> ferts = candidates(m, opt);
        Solution s;
        if ("greedy".equals(opt.strategy)) {
            s = greedy(m, ferts, targets, opt, null);
            s.strategy = "жадный подбор";
        } else if ("cost".equals(opt.strategy)) {
            s = greedy(m, ferts, targets, opt, null);
            s.strategy = "минимум цены";
        } else {
            TreeMap<Integer, Double> x = nnls(m, ferts, targets);
            s = greedy(m, ferts, targets, opt, x); // доводка от решения МНК
            s.strategy = "оптимум (МНК)";
        }
        return s;
    }

    /** Варианты рецепта: МНК-оптимум, жадный, дешёвый — отсортированные по качеству. */
    public static ArrayList<Solution> variants(Calc.Model m, HashMap<Integer, Double> targets,
                                               Options base, int maxVariants) {
        ArrayList<Solution> out = new ArrayList<Solution>();
        String[] strategies = {"ls", "greedy", "cost"};
        for (String st : strategies) {
            Options o = new Options();
            o.allowed = base.allowed;
            o.banned = base.banned;
            o.tol = base.tol;
            o.strategy = st;
            out.add(solve(m, targets, o));
        }
        java.util.Collections.sort(out, new java.util.Comparator<Solution>() {
            public int compare(Solution a, Solution b) { return Double.compare(b.score(), a.score()); }
        });
        return new ArrayList<Solution>(out.subList(0, Math.min(maxVariants, out.size())));
    }

    private static ArrayList<Integer> candidates(Calc.Model m, Options opt) {
        ArrayList<Integer> ferts = new ArrayList<Integer>();
        for (Integer fid : m.fertNames.keySet()) {
            if (!opt.banned.contains(fid)
                    && (opt.allowed.isEmpty() || opt.allowed.contains(fid))) {
                ferts.add(fid);
            }
        }
        return ferts;
    }

    // ==================== NNLS (проецируемый градиент) ====================

    /** x >= 0, min Σ_t ((Σ_f A[f][t] x_f − 1)²), A[f][t] = contrib/t.
     *  Покороординатный спуск: каждая координата минимизируется точно, сходится быстро. */
    static TreeMap<Integer, Double> nnls(Calc.Model m, ArrayList<Integer> ferts,
                                         HashMap<Integer, Double> targets) {
        int F = ferts.size();
        ArrayList<Integer> tIds = new ArrayList<Integer>(targets.keySet());
        int T = tIds.size();
        double[][] A = new double[F][T];
        double[] colSq = new double[F];
        for (int f = 0; f < F; f++) {
            for (int t = 0; t < T; t++) {
                A[f][t] = contribOf(m, ferts.get(f), tIds.get(t)) / targets.get(tIds.get(t));
                colSq[f] += A[f][t] * A[f][t];
            }
        }
        double[] x = new double[F];
        double[] a = new double[T]; // достигнутое в единицах цели
        if (sum2(colSq) > 0) {
            for (int pass = 0; pass < 300; pass++) {
                double maxDx = 0;
                for (int f = 0; f < F; f++) {
                    if (colSq[f] < 1e-12) continue;
                    double g = 0;
                    for (int t = 0; t < T; t++) g += A[f][t] * (a[t] - 1);
                    double nx = Math.max(0, x[f] - g / colSq[f]);
                    double dx = nx - x[f];
                    if (dx == 0) continue;
                    for (int t = 0; t < T; t++) a[t] += A[f][t] * dx;
                    x[f] = nx;
                    double adx = Math.abs(dx);
                    if (adx > maxDx) maxDx = adx;
                }
                if (maxDx < 1e-9) break;
            }
        }
        TreeMap<Integer, Double> out = new TreeMap<Integer, Double>();
        for (int f = 0; f < F; f++) {
            if (x[f] > 1e-9) out.put(ferts.get(f), x[f]);
        }
        return out;
    }

    private static double sum2(double[] v) {
        double s = 0;
        for (double x : v) s += x;
        return s;
    }

    /** Максимально допустимая доза удобрения: ограничиваем перебор ЛЮБОЙ целевой
     *  величины уровнем cap×цель. Защита от «форм» (NO3/NH4 внутри N, микры в
     *  комплексных удобрениях): нельзя добить редкий элемент, разнеся остальные. */
    private static double capDose(Calc.Model m, int fid, double want,
                                  HashMap<Integer, Double> residual, HashMap<Integer, Double> targets) {
        final double cap = 0.5;
        double limit = want;
        for (int el2 : touched(m, fid)) {
            Double r2 = residual.get(el2);
            if (r2 == null) continue;
            double c2 = contribOf(m, fid, el2);
            if (c2 < 1e-9) continue;
            double head = r2 + targets.get(el2) * cap;
            double by = Math.max(0, head) / c2;
            if (by < limit) limit = by;
        }
        return limit;
    }

    // ==================== жадная доводка ====================

    private static Solution greedy(Calc.Model m, ArrayList<Integer> ferts,
                                   HashMap<Integer, Double> targets, Options opt,
                                   TreeMap<Integer, Double> initDoses) {
        // целевые элементы: редкие (мало источников в полном наборе) — первыми
        ArrayList<Integer> order = new ArrayList<Integer>();
        ArrayList<Integer> pool = new ArrayList<Integer>();
        for (HashMap.Entry<Integer, Double> t : targets.entrySet()) {
            if (t.getValue() > 0) pool.add(t.getKey());
        }
        final Calc.Model mf = m;
        java.util.Collections.sort(pool, new java.util.Comparator<Integer>() {
            public int compare(Integer a, Integer b) {
                int na = 0, nb = 0;
                for (int fid : mf.fertNames.keySet()) {
                    if (Solver.contribOf(mf, fid, a) > 1e-6) na++;
                    if (Solver.contribOf(mf, fid, b) > 1e-6) nb++;
                }
                return Integer.compare(na, nb);
            }
        });
        order.addAll(pool);

        HashMap<Integer, Double> residual = new HashMap<Integer, Double>();
        for (HashMap.Entry<Integer, Double> t : targets.entrySet()) {
            if (t.getValue() > 0) residual.put(t.getKey(), t.getValue());
        }

        TreeMap<Integer, Double> doses = new TreeMap<Integer, Double>();

        // старт от готового решения (МНК): применяем дозы, проход 1 не нужен
        if (initDoses != null && !initDoses.isEmpty()) {
            for (HashMap.Entry<Integer, Double> d : initDoses.entrySet()) {
                apply(m, doses, residual, d.getKey(), d.getValue());
            }
        } else {
            // проход 1
            for (int elId : order) {
                double res = residual.get(elId);
                if (res < 0.0005) continue;
                int best = pick(m, ferts, elId, residual, targets, opt);
                if (best < 0) continue;
                double c = contribOf(m, best, elId);
                double dose = capDose(m, best, Math.min(res / c, 60), residual, targets);
                if (dose > 1e-9) apply(m, doses, residual, best, dose);
            }
        }

        // корректировка + trim, три цикла
        for (int round = 0; round < 3; round++) {
            for (int iter = 0; iter < 4; iter++) {
                boolean changed = false;
                for (int elId : order) {
                    double res = residual.get(elId);
                    double tgt = targets.get(elId);
                    if (res < Math.max(0.0005, tgt * 0.001)) continue;
                    int best = pick(m, ferts, elId, residual, targets, opt);
                    if (best < 0) continue;
                    double c = contribOf(m, best, elId);
                    double add = capDose(m, best, Math.min(res / c, 60), residual, targets);
                    if (add > 1e-6) { apply(m, doses, residual, best, add); changed = true; }
                }
                if (!changed) break;
            }
            // trim: гасим перебор, уменьшая дозу удобрения с максимальным вкладом,
            // но только если снижение не уронит другие цели за предел допуска
            boolean trimmed = false;
            for (int elId : order) {
                double tgt = targets.get(elId);
                double res = residual.get(elId);
                if (res >= -tgt * opt.tol) continue;
                double over = -res;
                ArrayList<Integer> byContrib = new ArrayList<Integer>(doses.keySet());
                java.util.Collections.sort(byContrib, new java.util.Comparator<Integer>() {
                    public int compare(Integer a, Integer b) {
                        return Double.compare(
                                Solver.contribOf(m, b, elId), Solver.contribOf(m, a, elId));
                    }
                });
                for (int cand : byContrib) {
                    double wc = contribOf(m, cand, elId);
                    if (wc < 1e-9) continue;
                    double delta = over / wc;
                    if (doses.get(cand) < delta) continue;
                    boolean safe = true;
                    for (int el2 : touched(m, cand)) {
                        if (el2 == elId || !targets.containsKey(el2)) continue;
                        double r2 = residual.get(el2) + delta * contribOf(m, cand, el2);
                        if (r2 > targets.get(el2) * opt.tol) { safe = false; break; }
                    }
                    if (safe) {
                        apply(m, doses, residual, cand, -delta);
                        trimmed = true;
                        break;
                    }
                }
            }
            if (!trimmed) break;
        }

        // полировка: покоординатный подъём matchPct — двигаем дозу каждого удобрения
        // (вплоть до удаления), пока среднее соответствие растёт. Лечит «долил до капа
        // ради редкого элемента, а откатить лишний перебор обратно — не судьба».
        final double[] mults = {0.0, 0.7, 0.85, 0.92, 0.96, 1.04, 1.1, 1.2, 1.35};
        for (int sweep = 0; sweep < 3; sweep++) {
            boolean improved = false;
            for (int fid : new ArrayList<Integer>(doses.keySet())) {
                double d0 = doses.get(fid);
                double bestMult = 1.0;
                double bestMatch = matchOf(order, targets, residual);
                for (double mult : mults) {
                    double dNew = d0 * mult;
                    if (Math.abs(dNew - d0) < 1e-9) continue;
                    HashMap<Integer, Double> r2 = new HashMap<Integer, Double>(residual);
                    for (int el2 : touched(m, fid)) {
                        Double rr = r2.get(el2);
                        if (rr == null) continue;
                        r2.put(el2, rr - contribOf(m, fid, el2) * (dNew - d0));
                    }
                    double mm = matchOf(order, targets, r2);
                    if (mm > bestMatch + 1e-9) { bestMatch = mm; bestMult = mult; }
                }
                if (bestMult != 1.0) {
                    double dNew = d0 * bestMult;
                    apply(m, doses, residual, fid, dNew - d0);
                    if (dNew <= 1e-6) doses.remove(fid);
                    improved = true;
                }
            }
            if (!improved) break;
        }

        // результат
        Solution sol = new Solution();
        double sumMatch = 0;
        int nT = 0;
        for (int elId : order) {
            double tgt = targets.get(elId);
            double got = tgt - residual.get(elId);
            Calc.El e = m.el(elId);
            Calc.Row row = new Calc.Row(elId, e != null ? e.name : ("#" + elId), got, 0, tgt);
            row.colorKind = Calc.colorKind(got, tgt);
            sol.achieved.add(row);
            sol.totalMg += got;
            sumMatch += Math.max(0, 1 - Math.abs(got - tgt) / tgt);
            nT++;
        }
        sol.matchPct = nT > 0 ? sumMatch / nT * 100 : 0;
        for (HashMap.Entry<Integer, Double> d : doses.entrySet()) {
            // микродозы < 0.02 г/л (вклад < 20 мг/л) — шум доводки, выбрасываем
            if (d.getValue() > 0.02) {
                sol.items.add(new Item(d.getKey(), m.fertNames.get(d.getKey()), d.getValue()));
                Double p = m.fertPrices.get(d.getKey());
                if (p != null && p > 0) sol.totalCost += d.getValue() * p / 1000.0;
            }
        }
        sol.ionBalance = ionBalance(m, sol.achieved);
        return sol;
    }

    /** Среднее соответствие (0..1) целевому профилю при заданных residual. */
    private static double matchOf(ArrayList<Integer> order, HashMap<Integer, Double> targets,
                                  HashMap<Integer, Double> residual) {
        if (order.isEmpty()) return 0;
        double s = 0;
        for (int elId : order) {
            double tgt = targets.get(elId);
            double got = tgt - residual.get(elId);
            s += Math.max(0, 1 - Math.abs(got - tgt) / tgt);
        }
        return s / order.size();
    }

    private static int pick(Calc.Model m, ArrayList<Integer> ferts, int elId,
                            HashMap<Integer, Double> residual, HashMap<Integer, Double> targets,
                            Options opt) {
        int best = -1;
        double bestScore = -1;
        double res = residual.get(elId);
        boolean costMode = "cost".equals(opt.strategy);
        // в режиме цены сначала ищем только среди удобрений с ценой
        for (int pass = 0; pass < 2 && best < 0; pass++) {
            for (int fid : ferts) {
                double c = contribOf(m, fid, elId);
                if (c < 1e-6) continue;
                if (costMode && pass == 0) {
                    double price = m.fertPrices.containsKey(fid) ? m.fertPrices.get(fid) : 0;
                    if (price <= 0) continue; // без цены — во втором проходе
                }
                double dose = res / c;
                if (dose > 60) continue;
                // штраф: сколько мг элементов-целей уйдёт "в перекорм"
                double waste = 0;
                for (int el2 : touched(m, fid)) {
                    if (el2 == elId || !targets.containsKey(el2)) continue;
                    double over = dose * contribOf(m, fid, el2) - residual.get(el2);
                    if (over > 0) waste += over;
                }
                double score;
                double price = m.fertPrices.containsKey(fid) ? m.fertPrices.get(fid) : 0;
                if (costMode && price > 0) {
                    // мг элемента на рубль: c [мг/г] × 1000 [г/кг] / price [₽/кг]
                    double perRub = c * 1000.0 / price;
                    score = perRub / (1 + waste * 10.0 / Math.max(res, 1));
                } else {
                    // нет цены (резервный проход) — считаем как в обычном режиме
                    score = c / (1 + waste * 10.0 / Math.max(res, 1));
                }
                if (score > bestScore) { bestScore = score; best = fid; }
            }
        }
        return best;
    }

    private static void apply(Calc.Model m, TreeMap<Integer, Double> doses,
                              HashMap<Integer, Double> residual, int fertId, double dose) {
        Double cur = doses.get(fertId);
        double nd = (cur == null ? 0 : cur) + dose;
        if (nd > 1e-9) doses.put(fertId, nd); else doses.remove(fertId);
        if (nd < -1e-9) return; // защита: не применяем отрицательные итоговые дозы
        for (int el2 : touched(m, fertId)) {
            Double r = residual.get(el2);
            if (r != null) residual.put(el2, r - dose * contribOf(m, fertId, el2));
        }
    }

    // ==================== ионный баланс ====================

    /** Дисбаланс ионов в %: |Σкатионов − Σанионов| / (Σкатионов + Σанионов) × 100 (мг-экв/л). */
    public static double ionBalance(Calc.Model m, ArrayList<Calc.Row> rows) {
        double cat = 0, an = 0;
        for (Calc.Row r : rows) {
            double mg = r.mg;
            if (mg <= 0) continue;
            String n = r.name;
            if ("K".equals(n))   cat += mg / 39.098;
            else if ("Ca".equals(n)) cat += mg / 40.078 * 2;
            else if ("Mg".equals(n)) cat += mg / 24.305 * 2;
            else if ("Na".equals(n)) cat += mg / 22.99;
            else if ("N".equals(n))  an += mg / 14.007;      // NO3- + NH4+
            else if ("P".equals(n))  an += mg / 30.974;      // H2PO4-
            else if ("S".equals(n))  an += mg / 32.065 * 2;  // SO4 2-
            else if ("Cl".equals(n)) an += mg / 35.45;
        }
        double sum = cat + an;
        return sum > 0 ? Math.abs(cat - an) / sum * 100 : 0;
    }
}
