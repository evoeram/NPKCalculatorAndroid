package ru.npk.calc;

import java.util.ArrayList;
import java.util.HashMap;

/** Этап 3: концентраты, баки A/B, осадки, подкисление.
 *  Чистая Java без Android — тестируется на JVM (test/BrewTest.java). */
public final class Brew {

    private Brew() { }

    // ================= 3.1 маточные растворы =================

    public static class StockLine {
        public final int fertId;
        public final String name;
        public final double gramsPerL;  // г удобрения на 1 л концентрата
        public final double mlPerL;     // мл концентрата на 1 л рабочего раствора
        public final double gramsTotal; // г на весь объём бака
        public final double solubility; // предел растворимости, г/л (0 = неизвестен)
        public final boolean overSolubility;
        public StockLine(int fertId, String name, double gramsPerL, double mlPerL,
                         double gramsTotal, double solubility, boolean overSolubility) {
            this.fertId = fertId; this.name = name; this.gramsPerL = gramsPerL;
            this.mlPerL = mlPerL; this.gramsTotal = gramsTotal;
            this.solubility = solubility; this.overSolubility = overSolubility;
        }
    }

    /**
     * Маточный раствор: из доз г/л рабочего раствора делаем концентрат ×factor.
     * @param volumeL объём бака концентрата (для gramsTotal), <=0 → на 1 л
     */
    public static ArrayList<StockLine> stock(Calc.Model m, ArrayList<Calc.Dose> doses,
                                             double factor, double volumeL) {
        ArrayList<StockLine> out = new ArrayList<StockLine>();
        double vol = volumeL > 0 ? volumeL : 1;
        for (Calc.Dose d : doses) {
            if (d.grams <= 0) continue;
            double gpL = d.grams * factor;
            double sol = solubilityOf(m.fertNames.containsKey(d.fert) ? m.fertNames.get(d.fert) : "");
            boolean over = sol > 0 && gpL > sol;
            out.add(new StockLine(d.fert,
                    m.fertNames.containsKey(d.fert) ? m.fertNames.get(d.fert) : ("#" + d.fert),
                    gpL, 1000.0 / factor, d.grams * factor * vol, sol, over));
        }
        return out;
    }

    /** Растворимость при ~20 °C, г/л, по ключевым словам названия. 0 = оценка недоступна. */
    public static double solubilityOf(String name) {
        String s = name.toLowerCase(java.util.Locale.ROOT);
        if (s.contains("кальциев") && s.contains("селитр")) return 1200; // Ca(NO3)2*4H2O
        if (s.contains("калиев") && s.contains("селитр")) return 310;    // KNO3
        if (s.contains("аммиач") && s.contains("селитр")) return 1500;   // NH4NO3
        if (s.contains("магн") && s.contains("сульфат")) return 350;     // MgSO4*7H2O
        if (s.contains("сульфат") && s.contains("кали")) return 110;     // K2SO4
        if (s.contains("монофосфат") || s.contains("мкп")) return 230;   // KH2PO4
        if (s.contains("карбамид") || s.contains("мочевин")) return 1080;
        if (s.contains("сульфат") && s.contains("аммон")) return 750;    // (NH4)2SO4
        if (s.contains("сульфат") && s.contains("кальц")) return 2;      // гипс — почти нерастворим
        if (s.contains("хелат") || s.contains("dtpa") || s.contains("edta") || s.contains("fe")) return 200;
        return 0; // неизвестно — не предупреждаем
    }

    // ================= 3.2 баки A/B =================

    public static class TankItem {
        public final int fertId;
        public final String name;
        public final double gramsPerL;  // г на 1 л концентрата бака
        public final double mlPerL;     // мл концентрата бака на 1 л рабочего раствора
        public final double gramsTotal; // г на объём бака
        public final boolean movable;   // нет Ca/S/P — можно переложить в другой бак
        public TankItem(int fertId, String name, double gramsPerL, double mlPerL,
                        double gramsTotal, boolean movable) {
            this.fertId = fertId; this.name = name; this.gramsPerL = gramsPerL;
            this.mlPerL = mlPerL; this.gramsTotal = gramsTotal; this.movable = movable;
        }
    }

    public static class TankSplit {
        public final ArrayList<TankItem> tankA = new ArrayList<TankItem>();
        public final ArrayList<TankItem> tankB = new ArrayList<TankItem>();
        public final ArrayList<String> warnings = new ArrayList<String>();
    }

    /**
     * Раскладка по бакам: Ca-соли → A (с Fe-хелатами), сульфаты/фосфаты → B,
     * остальное → B с пометкой «можно переместить».
     */
    public static TankSplit splitTanks(Calc.Model m, ArrayList<Calc.Dose> doses,
                                       double factor, double volumeL) {
        TankSplit out = new TankSplit();
        double vol = volumeL > 0 ? volumeL : 1;
        for (Calc.Dose d : doses) {
            if (d.grams <= 0) continue;
            String name = m.fertNames.containsKey(d.fert) ? m.fertNames.get(d.fert) : ("#" + d.fert);
            HashMap<String, Double> els = elementsOf(m, d.fert);
            boolean hasCa = els.containsKey("Ca");
            boolean hasSP = els.containsKey("S") || els.containsKey("P");
            boolean hasFe = els.containsKey("Fe");
            boolean movable = !hasCa && !hasSP && !hasFe;
            TankItem it = new TankItem(d.fert, name, d.grams * factor, 1000.0 / factor,
                    d.grams * factor * vol, movable);
            if (hasCa || (!hasSP && hasFe)) out.tankA.add(it);
            else out.tankB.add(it);
        }
        out.warnings.addAll(precipitationWarnings(m, doses));
        return out;
    }

    /** Какие чистые элементы даёт удобрение (с учётом оксидных коэффициентов). */
    public static HashMap<String, Double> elementsOf(Calc.Model m, int fertId) {
        HashMap<Integer, Double> mg = new HashMap<Integer, Double>();
        for (Calc.Comp c : m.comp(fertId)) {
            if (c.percent <= 0) continue;
            double v = c.percent * 10; // мг/л на 1 г/л
            Double cur = mg.get(c.el);
            mg.put(c.el, (cur == null ? 0 : cur) + v);
            Calc.El e = m.el(c.el);
            if (e != null && e.oxide && e.idKof > 0) {
                Calc.Kof k = m.kof(e.idKof);
                if (k != null) {
                    Double t = mg.get(k.targetId);
                    mg.put(k.targetId, (t == null ? 0 : t) + v * k.factor);
                }
            }
        }
        HashMap<String, Double> out = new HashMap<String, Double>();
        for (HashMap.Entry<Integer, Double> e : mg.entrySet()) {
            Calc.El el = m.el(e.getKey());
            if (el != null) out.put(el.name, e.getValue());
        }
        return out;
    }

    // ================= 3.3 несовместимость / осадки =================

    /** Суммарные мг/л чистых элементов по всем дозам (без воды). */
    public static HashMap<String, Double> totalElements(Calc.Model m, ArrayList<Calc.Dose> doses) {
        HashMap<String, Double> out = new HashMap<String, Double>();
        for (Calc.Dose d : doses) {
            if (d.grams <= 0) continue;
            for (HashMap.Entry<String, Double> e : elementsOf(m, d.fert).entrySet()) {
                Double cur = out.get(e.getKey());
                out.put(e.getKey(), (cur == null ? 0 : cur) + e.getValue() * d.grams);
            }
        }
        return out;
    }

    /**
     * Предупреждения о риске осадка в одном объёме (общий бак или бак A/B по отдельности —
     * вызвать с элементами конкретного бака).
     *  - Ca × SO4: ионное произведение против Ksp гипса 2.4e-5;
     *  - Ca × P: при высоких концентрациях и pH > 6 — фосфат кальция;
     *  - Fe × P: фосфат железа (нехелированное Fe).
     */
    public static ArrayList<String> precipitationWarnings(HashMap<String, Double> els) {
        ArrayList<String> out = new ArrayList<String>();
        Double ca = els.get("Ca"), s = els.get("S"), p = els.get("P"), fe = els.get("Fe");
        if (ca != null && s != null && ca > 0 && s > 0) {
            double caM = ca / 40.078 / 1000.0;   // моль/л
            double so4M = s / 32.065 / 1000.0;   // моль/л
            double ip = caM * so4M;
            if (ip > 2.4e-5) {
                out.add("Осадок гипса CaSO4: [Ca]×[SO4] = " + sci(ip)
                        + " > Ksp 2.4e-5 (Ca " + Math.round(ca) + " мг/л, S " + Math.round(s) + " мг/л)"
                        + " — разнесите по бакам A/B или уменьшите дозы");
            } else if (ip > 1.2e-5) {
                out.add("Пограничный риск гипса CaSO4: [Ca]×[SO4] = " + sci(ip)
                        + " (Ksp 2.4e-5) — лучше разнести Ca и сульфаты по бакам");
            }
        }
        if (ca != null && p != null && ca > 120 && p > 60) {
            out.add("Много Ca (" + Math.round(ca) + ") и P (" + Math.round(p)
                    + ") вместе: при pH > 6 фосфат кальция выпадает в осадок — держите pH 5.5–6");
        }
        if (fe != null && p != null && fe > 3 && p > 30) {
            out.add("Fe " + Math.round(fe) + " + P " + Math.round(p)
                    + ": нехелированное железо даёт FePO4 — используйте хелат (DTPA/EDDHA) или бак A/B");
        }
        return out;
    }

    public static ArrayList<String> precipitationWarnings(Calc.Model m, ArrayList<Calc.Dose> doses) {
        return precipitationWarnings(totalElements(m, doses));
    }

    private static String sci(double v) {
        return String.format(java.util.Locale.US, "%.2e", v);
    }

    // ================= 3.4 подкисление =================

    /** Кислота для подкисления. */
    public static class Acid {
        public final int id;          // 0 = HNO3 56%, 1 = H3PO4 85%
        public final String name;
        public final double normality; // мЭкв/мл (первый протон)
        public Acid(int id, String name, double normality) {
            this.id = id; this.name = name; this.normality = normality;
        }
    }

    public static Acid[] ACIDS = {
            new Acid(0, "Азотная HNO3 56%", 12.0),
            new Acid(1, "Ортофосфорная H3PO4 85%", 14.6),
    };

    public static class AcidResult {
        public double mlPerL;    // мл кислоты на 1 л раствора
        public double mlTotal;   // мл на весь объём
        public double addedN;    // мг/л азота (HNO3)
        public double addedP;    // мг/л фосфора (H3PO4)
    }

    /**
     * Сколько мл кислоты на литр нужно, чтобы нейтрализовать щёлочность воды.
     * @param alkalinityMgCaCO3 щёлочность, мг/л в пересчёте на CaCO3
     *                          (1 °dKH = 17.9; мЭкв/л = значение / 50.04)
     * @param acidType индекс в ACIDS
     * @param volumeL объём раствора, <=0 → 1 л
     */
    public static AcidResult acidDose(double alkalinityMgCaCO3, int acidType, double volumeL) {
        AcidResult r = new AcidResult();
        if (acidType < 0 || acidType >= ACIDS.length) acidType = 0;
        Acid a = ACIDS[acidType];
        double meq = alkalinityMgCaCO3 / 50.04;      // мЭкв/л
        r.mlPerL = meq / a.normality;
        double vol = volumeL > 0 ? volumeL : 1;
        r.mlTotal = r.mlPerL * vol;
        if (a.id == 0) r.addedN = r.mlPerL * a.normality * 14.007;   // мЭкв/л = ммоль/л → N мг/л
        if (a.id == 1) r.addedP = r.mlPerL * a.normality * 30.974;   // ммоль/л × 30.974 мг/ммоль
        return r;
    }
}
