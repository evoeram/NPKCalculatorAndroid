import ru.npk.calc.LabelParser;

import java.util.Map;

/** Тесты этапа 5.2: разбор текста этикетки удобрения. */
public class LabelParserTest {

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
        // 1. Типичная российская этикетка
        LabelParser.Label l = LabelParser.parse(
                "FloraBloom\n" +
                "Минеральное удобрение\n" +
                "Состав:\n" +
                "Азот (N) - 12 %\n" +
                "Фосфор (P2O5) - 8,5 %\n" +
                "Калий (K2O) - 24 %\n" +
                "Магний (MgO) - 1,2 %\n" +
                "Микроэлементы:\n" +
                "Железо (Fe) - 0,1 %\n" +
                "Бор (B) - 0,02 %\n");
        check("имя из первой строки", "FloraBloom".equals(l.name));
        check("N 12", l.vals.get("N"), 12.0, 0.001);
        check("P2O5 8.5", l.vals.get("P2O5"), 8.5, 0.001);
        check("K2O 24", l.vals.get("K2O"), 24.0, 0.001);
        check("MgO 1.2", l.vals.get("MgO"), 1.2, 0.001);
        check("Fe 0.1", l.vals.get("Fe"), 0.1, 0.001);
        check("B 0.02", l.vals.get("B"), 0.02, 0.001);
        check("P не появился отдельно от P2O5", !l.vals.containsKey("P"));
        check("K не появился отдельно от K2O", !l.vals.containsKey("K"));

        // 2. Английская этикетка без скобок, OCR-мусор в виде тире
        LabelParser.Label l2 = LabelParser.parse(
                "Total Nitrogen (N) 5.0%\n" +
                "Available Phosphate (P2O5) 3.0%\n" +
                "Soluble Potash (K2O) 7.5%\n" +
                "Calcium (Ca) 2.0%\n" +
                "Derived from: calcium nitrate\n");
        check("N 5", l2.vals.get("N"), 5.0, 0.001);
        check("P2O5 3", l2.vals.get("P2O5"), 3.0, 0.001);
        check("K2O 7.5", l2.vals.get("K2O"), 7.5, 0.001);
        check("Ca 2", l2.vals.get("Ca"), 2.0, 0.001);

        // 3. Склейка OCR: N-12 без пробелов, запятая как разделитель
        LabelParser.Label l3 = LabelParser.parse("Азот(N)-12%\nКалий(K2O)-20,5%");
        check("склейка N-12", l3.vals.get("N"), 12.0, 0.001);
        check("склейка K2O-20,5", l3.vals.get("K2O"), 20.5, 0.001);

        // 4. Дубликаты: берём первое значение
        LabelParser.Label l4 = LabelParser.parse("N 10%\nN 5%");
        check("дубликат N: первое значение", l4.vals.get("N"), 10.0, 0.001);
        check("дубликат: одна запись", l4.vals.size(), 1, 0);

        // 5. Строка с процентом, но без элемента → leftovers
        LabelParser.Label l5 = LabelParser.parse("Влажность 15%\nN 10%");
        check("N распознан", l5.vals.get("N"), 10.0, 0.001);
        check("влажность в leftovers", l5.leftovers.toString().contains("Влажность"));

        // 6. Имя не путается с числами NPK-формулы
        LabelParser.Label l6 = LabelParser.parse("10-10-10\nАзот 10%");
        check("N 10 из строки Азот", l6.vals.get("N"), 10.0, 0.001);
        check("имя не 10-10-10", !"10-10-10".equals(l6.name));

        // 7. OCR-путаница O/0: K20 и P205 это K2O и P2O5
        LabelParser.Label l8 = LabelParser.parse(
                "Азот (N) - 12 %\n" +
                "Фосфор (P205) - 8.5 %\n" +
                "Калий (K20) - 24 %\n");
        check("OCR P205 → P2O5", l8.vals.get("P2O5"), 8.5, 0.001);
        check("OCR K20 → K2O", l8.vals.get("K2O"), 24.0, 0.001);
        check("OCR: P отдельно не появился", !l8.vals.containsKey("P"));
        check("OCR: K отдельно не появился", !l8.vals.containsKey("K"));

        // 8. Имя со скобкой не берётся
        check("имя без скобок", l8.name == null || !l8.name.contains("("));

        // 9. Пустой ввод
        LabelParser.Label l7 = LabelParser.parse("");
        check("пустой ввод: 0 элементов", l7.vals.size(), 0, 0);
        check("пустой ввод: имя null", l7.name == null);

        System.out.println(failures == 0 ? "\nВСЕ ТЕСТЫ ПРОШЛИ" : "\nПРОВАЛОВ: " + failures);
        if (failures > 0) System.exit(1);
    }
}
