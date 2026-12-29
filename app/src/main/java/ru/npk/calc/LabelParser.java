package ru.npk.calc;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Этап 5.2: разбор текста этикетки удобрения (OCR или ручной ввод).
 *  Ищет пары «элемент — процент»: «Азот (N) — 12%», «P2O5 8.5%», «Boron 0.02%».
 *  Возвращает токен как на этикетке (N, P2O5, K2O, CaO, MgO, SO3, Fe, ...),
 *  он напрямую совпадает с именем строки элемента в БД (см. seed.json).
 *  Чистая Java — тестируется на JVM (test/LabelParserTest.java). */
public final class LabelParser {

    private LabelParser() { }

    public static class Label {
        /** имя удобрения — первая «осмысленная» строка-кандидат (может быть null). */
        public String name;
        /** токен → процент (порядок как в тексте). */
        public final LinkedHashMap<String, Double> vals = new LinkedHashMap<String, Double>();
        /** нераспознанные строки с процентами — для ручной проверки. */
        public final StringBuilder leftovers = new StringBuilder();
    }

    /** Токены в порядке убывания длины, чтобы P2O5 не съелся как P. */
    private static final String[] TOKENS = {
            "MgSO4*7H2O", "MgSO4", "P2O5", "K2O", "CaO", "MgO", "SO3", "SO4",
            "NH4", "NO3", "N", "P", "K", "Ca", "Mg", "S", "Fe", "Mn", "B",
            "Zn", "Cu", "Mo", "Co", "Cl", "Na", "Si", "I"
    };

    private static final Pattern NUM = Pattern.compile("(\\d+[.,]\\d+|\\d+)\\s*%");

    /** Русские синонимы: слово → токен. Применяются, если в строке нет латинского токена. */
    private static final String[][] ALIASES = {
            {"АЗОТ", "N"}, {"ФОСФОР", "P2O5"}, {"КАЛИЙ", "K2O"}, {"КАЛЬЦИЙ", "Ca"},
            {"МАГНИЙ", "Mg"}, {"СЕРА", "S"}, {"ЖЕЛЕЗО", "Fe"}, {"МАРГАНЕЦ", "Mn"},
            {"БОР", "B"}, {"ЦИНК", "Zn"}, {"МЕДЬ", "Cu"}, {"МОЛИБДЕН", "Mo"},
            {"КОБАЛЬТ", "Co"}, {"ХЛОР", "Cl"}, {"НАТРИЙ", "Na"}, {"КРЕМНИЙ", "Si"},
            {"ЙОД", "I"}
    };

    /** Очистить строку от типичных OCR-мусоров: |\u00AD, лишние пробелы. */
    private static String clean(String s) {
        return s.replace('\u00AD', ' ').replace('\u2011', '-').replace('\u2013', '-')
                .replace('\u2014', '-').replace('\u00A0', ' ').trim();
    }

    /** Токен с границами: не внутри слова-буквы. */
    private static int findToken(String up, String tok) {
        String TU = tok.toUpperCase();
        String re = "";
        for (char c : TU.toCharArray()) {
            if (Character.isLetterOrDigit(c)) re += c;
            else re += "\\" + c;
        }
        // после токена не буква (PHOSPHATE не должен матчиться как P), перед — не буква/цифра
        Pattern p = Pattern.compile("(?<![A-ZА-ЯЁ0-9])" + re + "(?![A-Za-zА-Яа-яЁё])");
        Matcher m = p.matcher(up);
        return m.find() ? m.start() : -1;
    }

    public static Label parse(String text) {
        Label out = new Label();
        if (text == null) return out;
        boolean nameSet = false;
        for (String raw : text.split("\\r?\\n")) {
            String line = clean(raw);
            if (line.isEmpty()) continue;
            String up = line.toUpperCase().replace('Ё', 'Е');

            // лучший кандидат: токен, ближайший к проценту
            String best = null;
            int bestPos = -1, bestNum = -1;
            Double bestVal = null;
            Matcher nm = NUM.matcher(line);
            boolean hasNum = false;
            int numPos = -1;
            Double numVal = null;
            if (nm.find()) { hasNum = true; numPos = nm.start(); numVal = val(nm.group(1)); }

            for (String tok : TOKENS) {
                // OCR часто путает O и 0: K2O → K20, P2O5 → P205
                int pos = findToken(up, tok);
                if (pos < 0 && tok.indexOf('O') >= 0) pos = findToken(up, tok.replace('O', '0'));
                if (pos < 0) continue;
                if (!hasNum) break; // в строке есть элемент, но нет процента
                // токен должен стоять до числа
                if (pos > numPos) continue;
                if (best == null || pos < bestPos) {
                    best = tok; bestPos = pos; bestVal = numVal; bestNum = numPos;
                }
            }
            if (best == null && hasNum) { // русские синонимы
                for (String[] al : ALIASES) {
                    int pos = findToken(up, al[0]);
                    if (pos >= 0 && pos <= numPos) {
                        best = al[1]; bestPos = pos; bestVal = numVal; break;
                    }
                }
            }
            if (best != null) {
                if (!out.vals.containsKey(best)) out.vals.put(best, bestVal);
                if (!nameSet && bestPos > 0) {
                    out.name = line.substring(0, bestPos).replaceAll("[\\s\\-–—:,;]+$", "").trim();
                    if (out.name.length() < 3 || out.name.matches(".*\\d.*")
                            || out.name.contains("(") || out.name.contains(")")) out.name = null;
                    else nameSet = true;
                }
            } else if (hasNum) {
                out.leftovers.append(line).append('\n');
            } else if (!nameSet && line.length() >= 3 && line.length() <= 60
                    && !line.matches(".*\\d.*") && !isNoise(up)) {
                if (out.name == null) { out.name = line; nameSet = true; }
            }
        }
        return out;
    }

    private static double val(String s) {
        return Double.parseDouble(s.replace(',', '.'));
    }

    private static boolean isNoise(String up) {
        return up.contains("COMPO") || up.contains("УДОБР") || up.contains("FERTILIZ")
                || up.contains("СОСТАВ") || up.contains("COMPOSITION") || up.contains("ГУМИ")
                || up.contains("МИКРОЭЛЕМ") || up.contains("MICRO") || up.contains("МАКРО");
    }
}
