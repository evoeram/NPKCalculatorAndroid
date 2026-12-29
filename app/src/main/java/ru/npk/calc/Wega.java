package ru.npk.calc;

import java.util.HashMap;

/** Этап 4.2: парсер профилей WEGA HPG (.hpg — key=value).
 *  Формат (пример из репозитория wega-hpg/examples):
 *    version=Hydroponic Profile Generator ...
 *    Comment=Томат-плодоношение   ← имя профиля
 *    N=184.69, P=50, K=369.39, Ca=205.21, Mg=46.17, S=165.83  ← мг/л
 *    Fe=2000, Mn=550, ...  ← микро в мкг/л (делим на 1000)
 *  Чистая Java — тестируется на JVM (test/WegaTest.java). */
public final class Wega {

    private Wega() { }

    public static class Profile {
        public String name;
        public final HashMap<String, Double> vals = new HashMap<String, Double>(); // мг/л
    }

    public static Profile parse(String text, String fallbackName) {
        Profile p = new Profile();
        if (fallbackName == null) fallbackName = "WEGA профиль";
        p.name = fallbackName.replaceAll("(?i)\\.hpg$", "");
        if (p.name.isEmpty()) p.name = "WEGA профиль";
        for (String line : text.split("\\r?\\n")) {
            int eq = line.indexOf('=');
            if (eq < 1) continue;
            String k = line.substring(0, eq).trim();
            String v = line.substring(eq + 1).trim();
            if ("Comment".equals(k) && !v.isEmpty()) { p.name = v; continue; }
            Double num;
            try { num = Double.parseDouble(v); } catch (NumberFormatException e) { continue; }
            if ("N".equals(k) || "P".equals(k) || "K".equals(k) || "Ca".equals(k)
                    || "Mg".equals(k) || "S".equals(k) || "Cl".equals(k) || "Na".equals(k)) {
                p.vals.put(k, num);
            } else if ("Fe".equals(k) || "Mn".equals(k) || "B".equals(k) || "Zn".equals(k)
                    || "Cu".equals(k) || "Mo".equals(k) || "Co".equals(k) || "Si".equals(k)) {
                p.vals.put(k, num / 1000.0); // мкг/л → мг/л
            }
        }
        return p;
    }
}
