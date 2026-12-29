package ru.npk.calc;

import android.app.AlertDialog;
import android.app.Activity;
import android.content.ContentValues;
import android.content.Intent;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.ToggleButton;

import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;

public class MainActivity extends Activity {

    private Db db;
    private ListView listElements, listFerts, listSolution, listResult;
    private Calc.Model model;
    private long waterProfileId = -1;
    private boolean useWater = false;

    private int cultureId = 1;
    private int phase = 0; // 0 = вега, 1 = цветение

    private ArrayList<Db.SolItem> solution = new ArrayList<Db.SolItem>();

    private static final int REQ_EXPORT = 41;
    private static final int REQ_IMPORT = 42;
    private static final int REQ_WEGA = 43;      // импорт профиля .hpg
    private static final int REQ_RECIPE_IMP = 44; // импорт рецепта
    private static final int REQ_RECIPE_EXP = 45; // экспорт рецепта
    private static final int REQ_LABEL_CAM = 46;  // фото этикетки
    private static final int REQ_LABEL_GAL = 47;  // этикетка из галереи

    private Calc.Result lastCalc; // для дневника (подстановка EC)
    private Uri pendingShotUri;   // незавершённое фото этикетки (MediaStore)

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        db = Db.get(this);
        reloadModel();

        listElements = findViewById(R.id.listElements);
        listFerts = findViewById(R.id.listFerts);
        listSolution = findViewById(R.id.listSolution);
        listResult = findViewById(R.id.listResult);

        ArrayList<Db.Kult> kults = db.cultures();
        if (!kults.isEmpty()) cultureId = kults.get(0).id;

        wireNav();
        wireElements();
        wireFerts();
        wireCalc();
        wireSolver();
        wireMore();

        renderElements();
        renderFerts();
        renderCultures();
        renderSolution();
    }

    private void reloadModel() {
        model = db.loadModel(useWater ? (int) waterProfileId : -1);
    }

    // ---------- навигация (нижняя панель) ----------

    private View curPage;
    private Button curNav;

    private void showPage(Button nav, View page) {
        if (curPage != null) curPage.setVisibility(View.GONE);
        if (curNav != null) curNav.setAlpha(0.45f);
        page.setVisibility(View.VISIBLE);
        nav.setAlpha(1f);
        curPage = page;
        curNav = nav;
    }

    private void wireNav() {
        Button nCalc = findViewById(R.id.navCalc);
        Button nSolver = findViewById(R.id.navSolver);
        Button nFerts = findViewById(R.id.navFerts);
        Button nMore = findViewById(R.id.navMore);
        View pCalc = findViewById(R.id.pageCalc);
        View pSolver = findViewById(R.id.pageSolver);
        View pFerts = findViewById(R.id.pageFerts);
        View pMore = findViewById(R.id.pageMore);
        nCalc.setOnClickListener(v -> showPage(nCalc, pCalc));
        nSolver.setOnClickListener(v -> { showPage(nSolver, pSolver); renderSolverTargets(); });
        nFerts.setOnClickListener(v -> showPage(nFerts, pFerts));
        nMore.setOnClickListener(v -> { showPage(nMore, pMore); renderMoreMenu(); });
        showPage(nCalc, pCalc);
    }

    @Override
    public void onBackPressed() {
        // назад всегда возвращает на расчёт, из приложения не выкидываем
        if (curPage == null || curPage.getId() != R.id.pageCalc) {
            ((Button) findViewById(R.id.navCalc)).performClick();
        } else {
            super.onBackPressed();
        }
    }

    // ---------- helpers ----------

    private static double parse(String s) {
        if (TextUtils.isEmpty(s)) return 0;
        try {
            return Double.parseDouble(s.trim().replace(',', '.'));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static String fmt(double v) {
        if (v == Math.rint(v) && Math.abs(v) < 1e7) return String.valueOf((long) v);
        return String.format(Locale.US, "%.4f", v).replaceAll("0+$", "").replaceAll("\\.$", "");
    }

    private EditText field(LinearLayout box, String hint, String value) {
        EditText ed = new EditText(this);
        ed.setHint(hint);
        ed.setSingleLine(true);
        if (value != null) ed.setText(value);
        box.addView(ed);
        return ed;
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    private void confirm(String what, Runnable action) {
        new AlertDialog.Builder(this)
                .setMessage(what)
                .setPositiveButton(R.string.ok, (d, w) -> action.run())
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    /** Меню действий для строки списка: диалог, прижатый к низу (thumb-friendly). */
    private interface ActionPick { void run(int which); }

    private void bottomActions(String title, String[] items, ActionPick handler) {
        AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle(title)
                .setItems(items, (d, w) -> handler.run(w))
                .setNegativeButton(R.string.cancel, null)
                .show();
        dlg.getWindow().setGravity(Gravity.BOTTOM);
    }

    // ---------- справочник элементов ----------

    private void wireElements() {
        listElements.setOnItemClickListener((p, v, pos, id) -> {
            Db.El e = elAt(pos);
            if (e == null) return;
            bottomActions(e.name + " — " + e.fullname,
                    new String[]{"Изменить нормы / свойства", "Удалить"}, w -> {
                if (w == 0) elementDialog(e);
                else if (w == 1) {
                    if (e.id >= 1 && e.id <= 5) { toast("Основные элементы NPKCaMg удалить нельзя"); return; }
                    confirm("Удалить элемент «" + e.name + "»?", () -> {
                        db.deleteElement(e.id);
                        renderElements();
                    });
                }
            });
        });
        findViewById(R.id.btnElAdd).setOnClickListener(v -> elementDialog(null));
        findViewById(R.id.btnElKof).setOnClickListener(v -> kofDialog());
    }

    private Db.El elAt(int pos) {
        if (pos < 0 || pos >= db.elements().size()) return null;
        return db.elements().get(pos);
    }

    private void renderElements() {
        ArrayList<Db.El> els = db.elements();
        ArrayList<String> rows = new ArrayList<String>();
        for (Db.El e : els) {
            double vega = db.target(cultureId, e.id, 0);
            double cvet = db.target(cultureId, e.id, 1);
            String line = e.name + " — " + e.fullname;
            line += "\n   вега: " + fmt(vega) + " мг/л, цветение: " + fmt(cvet) + " мг/л";
            if (e.oxide && e.idKof > 0) {
                Db.Kof k = db.kof(e.idKof);
                if (k != null) line += "\n   оксид, K=" + fmt(k.factor) + " → " + targetName(k.targetId);
            }
            rows.add(line);
        }
        listElements.setAdapter(new ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, rows));
    }

    private String targetName(int elId) {
        Db.El e = db.element(elId);
        return e != null ? e.name : "?" + elId;
    }

    private void elementDialog(final Db.El existing) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad, pad, 0);

        final EditText edName = field(box, "Краткое название (например Na)", existing == null ? null : existing.name);
        final EditText edFull = field(box, "Полное имя (например Натрий)", existing == null ? null : existing.fullname);
        double vg = existing == null ? 0 : db.target(cultureId, existing.id, 0);
        double cv = existing == null ? 0 : db.target(cultureId, existing.id, 1);
        final EditText edVega = field(box, "Концентрация на вегу, мг/л", fmt(vg));
        final EditText edCvet = field(box, "Концентрация на цветение, мг/л", fmt(cv));

        final CheckBox chkOx = new CheckBox(this);
        chkOx.setText("Оксид / связанная форма (с коэффициентом)");
        chkOx.setChecked(existing != null && existing.oxide);
        box.addView(chkOx);

        final ArrayList<Db.El> pure = db.elements();
        ArrayList<String> names = new ArrayList<String>();
        for (Db.El e : pure) names.add(e.name + " (" + e.fullname + ")");
        final Spinner spinTarget = new Spinner(this);
        spinTarget.setAdapter(new ArrayAdapter<String>(this, android.R.layout.simple_spinner_dropdown_item, names));
        if (existing != null && existing.oxide && existing.idKof > 0) {
            Db.Kof k = db.kof(existing.idKof);
            if (k != null) {
                for (int i = 0; i < pure.size(); i++)
                    if (pure.get(i).id == k.targetId) { spinTarget.setSelection(i); break; }
            }
        }
        box.addView(spinTarget);

        Db.Kof existKof = (existing != null && existing.idKof > 0) ? db.kof(existing.idKof) : null;
        final EditText edKof = field(box, "Коэффициент пересчёта в чистый элемент",
                existKof == null ? "" : fmt(existKof.factor));

        final Runnable upd = () -> {
            boolean ox = chkOx.isChecked();
            spinTarget.setEnabled(ox);
            edKof.setEnabled(ox);
        };
        chkOx.setOnClickListener(v -> upd.run());
        upd.run();

        new AlertDialog.Builder(this)
                .setTitle(existing == null ? "Добавить элемент" : "Изменить элемент")
                .setView(wrapScroll(box))
                .setPositiveButton(R.string.ok, (d, w) -> {
                    String name = edName.getText().toString().trim();
                    if (TextUtils.isEmpty(name)) { toast("Введите название"); return; }
                    Db.El e = existing == null
                            ? new Db.El(db.nextElementId(), name, edFull.getText().toString().trim(), false, -1)
                            : existing;
                    e.name = name;
                    e.fullname = edFull.getText().toString().trim();
                    e.oxide = chkOx.isChecked();
                    if (e.oxide) {
                        double factor = parse(edKof.getText().toString());
                        if (factor <= 0) { toast("Введите коэффициент"); return; }
                        int targetId = pure.get(Math.max(0, spinTarget.getSelectedItemPosition())).id;
                        int kofId = (existing != null && existing.idKof > 0) ? existing.idKof : db.nextKofId();
                        db.putKof(new Db.Kof(kofId, factor, targetId,
                                fmt(factor) + " (" + name + ")"));
                        e.idKof = kofId;
                    } else {
                        e.idKof = -1;
                    }
                    if (existing == null) db.insertElement(e); else db.updateElement(e);
                    db.putTarget(cultureId, e.id, parse(edVega.getText().toString()), parse(edCvet.getText().toString()));
                    renderElements();
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private ScrollView wrapScroll(View v) {
        ScrollView sc = new ScrollView(this);
        sc.addView(v);
        return sc;
    }

    private void kofDialog() {
        ArrayList<Db.Kof> kofs = db.kofs();
        StringBuilder sb = new StringBuilder();
        for (Db.Kof k : kofs) {
            sb.append(k.name).append("  →  ").append(targetName(k.targetId)).append('\n');
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.kof_title)
                .setMessage(sb.length() == 0 ? "Нет коэффициентов" : sb.toString())
                .setPositiveButton(R.string.ok, null)
                .show();
    }

    // ---------- справочник удобрений ----------

    private final ArrayList<Db.Fert> fertsShown = new ArrayList<Db.Fert>();

    private void wireFerts() {
        EditText edSearch = findViewById(R.id.edSearchFert);
        edSearch.addTextChangedListener(simpleWatcher(this::renderFerts));
        listFerts.setOnItemClickListener((p, v, pos, id) -> {
            if (pos < 0 || pos >= fertsShown.size()) return;
            final Db.Fert f = fertsShown.get(pos);
            bottomActions(f.name, new String[]{
                    "В раствор (расчёт)", "Состав", "Изменить", "Удалить"}, w -> {
                if (w == 0) addToSolution(f.id);
                else if (w == 1) compositionDialog(f);
                else if (w == 2) fertDialog(f);
                else confirm("Удалить удобрение «" + f.name + "»?", () -> {
                    db.deleteFert(f.id);
                    renderFerts();
                });
            });
        });
        findViewById(R.id.btnFertAdd).setOnClickListener(v -> fertDialog(null));
    }

    /** Короткая NPK-подпись для списка базы. */
    private String fertShort(Db.Fert f) {
        StringBuilder sb = new StringBuilder();
        for (Db.Comp c : db.composition(f.id)) {
            Db.El e = db.element(c.elId);
            if (e == null) continue;
            if (sb.length() > 0) sb.append("  ");
            sb.append(e.name).append(" ").append(fmt(c.percent));
        }
        return sb.toString();
    }

    private void renderFerts() {
        String q = "";
        EditText edSearch = findViewById(R.id.edSearchFert);
        if (edSearch != null) q = edSearch.getText().toString().toLowerCase(Locale.ROOT).trim();
        fertsShown.clear();
        for (Db.Fert f : db.ferts()) {
            if (q.isEmpty() || f.name.toLowerCase(Locale.ROOT).contains(q)) fertsShown.add(f);
        }
        ArrayList<String> rows = new ArrayList<String>();
        for (Db.Fert f : fertsShown) {
            String npk = fertShort(f);
            rows.add(npk.isEmpty() ? f.name : f.name + "\n" + npk);
        }
        listFerts.setAdapter(new ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, rows));
    }

    private void fertDialog(final Db.Fert existing) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad, pad, 0);
        final EditText edName = field(box, "Название удобрения", existing == null ? null : existing.name);
        final EditText edPrice = field(box, "Цена, ₽/кг (для подбора по стоимости)",
                existing == null || existing.price <= 0 ? null : fmt(existing.price));
        new AlertDialog.Builder(this)
                .setTitle(existing == null ? "Добавить удобрение" : "Изменить удобрение")
                .setView(wrapScroll(box))
                .setPositiveButton(R.string.ok, (d, w) -> {
                    String name = edName.getText().toString().trim();
                    if (TextUtils.isEmpty(name)) { toast("Введите название"); return; }
                    double price = parse(edPrice.getText().toString());
                    if (existing == null) db.insertFert(name, price);
                    else db.updateFert(existing.id, name, price);
                    renderFerts();
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void compositionDialog(final Db.Fert fert) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad, pad, 0);

        final ArrayList<Db.El> els = db.elements();
        ArrayList<String> names = new ArrayList<String>();
        for (Db.El e : els) names.add(e.name + " (" + e.fullname + ")");
        final Spinner spinEl = new Spinner(this);
        spinEl.setAdapter(new ArrayAdapter<String>(this, android.R.layout.simple_spinner_dropdown_item, names));
        box.addView(spinEl);

        final EditText edPct = field(box, "Содержание, %", "");
        box.addView(edPct);

        Button btnAdd = new Button(this);
        btnAdd.setText("Добавить элемент в удобрение");
        box.addView(btnAdd);

        final ArrayAdapter<String> compAdapter = new ArrayAdapter<String>(this, android.R.layout.simple_list_item_1);
        final ListView lv = new ListView(this);
        lv.setAdapter(compAdapter);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, (int) (260 * getResources().getDisplayMetrics().density));
        lv.setLayoutParams(lp);
        box.addView(lv);

        final Runnable refresh = () -> {
            compAdapter.clear();
            for (Db.Comp c : db.composition(fert.id)) {
                Db.El e = db.element(c.elId);
                compAdapter.add((e == null ? "?" : e.name) + " — " + fmt(c.percent) + " %");
            }
            compAdapter.notifyDataSetChanged();
        };
        refresh.run();

        btnAdd.setOnClickListener(v -> {
            double pct = parse(edPct.getText().toString());
            if (pct <= 0) { toast("Введите содержание в %"); return; }
            int elId = els.get(Math.max(0, spinEl.getSelectedItemPosition())).id;
            db.putComp(fert.id, elId, pct);
            edPct.setText("");
            refresh.run();
        });

        lv.setOnItemLongClickListener((p, v, pos, id) -> {
            final ArrayList<Db.Comp> comps = db.composition(fert.id);
            if (pos < 0 || pos >= comps.size()) return true;
            Db.Comp c = comps.get(pos);
            Db.El e = db.element(c.elId);
            confirm("Удалить " + (e == null ? "?" : e.name) + " из состава?", () -> {
                db.deleteComp(fert.id, c.elId);
                refresh.run();
            });
            return true;
        });

        new AlertDialog.Builder(this)
                .setTitle("Состав: " + fert.name)
                .setView(wrapScroll(box))
                .setPositiveButton("Готово", (d, w) -> renderFerts())
                .show();
    }

    // ---------- калькулятор ----------

    private void wireCalc() {
        AdapterView.OnItemSelectedListener cultureSel = new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                ArrayList<Db.Kult> k = db.cultures();
                if (pos >= 0 && pos < k.size()) {
                    if (cultureId != k.get(pos).id) {
                        cultureId = k.get(pos).id;
                        renderElements();
                        renderSolverTargets();
                    }
                }
            }
            @Override public void onNothingSelected(AdapterView<?> p) { }
        };
        ((Spinner) findViewById(R.id.spinCulture)).setOnItemSelectedListener(cultureSel);
        ((Spinner) findViewById(R.id.spinCulture2)).setOnItemSelectedListener(cultureSel);

        ToggleButton tVega = findViewById(R.id.tglVega);
        ToggleButton tCvet = findViewById(R.id.tglCvet);
        tVega.setChecked(true); tCvet.setChecked(false);
        tVega.setOnCheckedChangeListener((b, on) -> {
            if (on) { tCvet.setChecked(false); phase = 0; recalc(); }
            else if (!tCvet.isChecked()) tVega.setChecked(true);
        });
        tCvet.setOnCheckedChangeListener((b, on) -> {
            if (on) { tVega.setChecked(false); phase = 1; recalc(); }
            else if (!tVega.isChecked()) tCvet.setChecked(true);
        });

        listSolution.setOnItemClickListener((p, v, pos, id) -> {
            if (pos < 0 || pos >= solution.size()) return;
            Db.SolItem it = solution.get(pos);
            Db.Fert f = db.fert(it.fertId);
            LinearLayout box = new LinearLayout(this);
            box.setOrientation(LinearLayout.VERTICAL);
            int pad = (int) (16 * getResources().getDisplayMetrics().density);
            box.setPadding(pad, pad, pad, 0);
            final EditText ed = field(box, "Кол-во, г/л", fmt(it.kol));
            new AlertDialog.Builder(this)
                    .setTitle(f == null ? "Удобрение" : f.name)
                    .setView(box)
                    .setPositiveButton(R.string.ok, (d, w) -> {
                        it.kol = parse(ed.getText().toString());
                        renderSolution();
                    })
                    .setNeutralButton("Убрать", (d, w) -> {
                        solution.remove(pos);
                        renderSolution();
                    })
                    .setNegativeButton(R.string.cancel, null)
                    .show();
        });

        findViewById(R.id.btnAddFert).setOnClickListener(v -> fertPickerDialog());

        findViewById(R.id.btnCalc).setOnClickListener(v -> recalc());

        findViewById(R.id.btnCalcMore).setOnClickListener(v -> calcActionsDialog());
        ToggleButton tglCoco = findViewById(R.id.tglCoco);
        try { cocoCa = Double.parseDouble(db.getSetting("coco_ca")); } catch (Exception ignored) { }
        try { cocoMg = Double.parseDouble(db.getSetting("coco_mg")); } catch (Exception ignored) { }
        tglCoco.setChecked("1".equals(db.getSetting("coco_on")));
        tglCoco.setOnCheckedChangeListener((b, on) -> {
            db.putSetting("coco_on", on ? "1" : "0");
            recalc();
        });
        tglCoco.setOnLongClickListener(v -> { cocoDialog(); return true; });

        // ----- исходная вода (этап 1.2) -----
        Spinner spinWater = findViewById(R.id.spinWater);
        ToggleButton tglWater = findViewById(R.id.tglWater);
        renderWaterProfiles();
        tglWater.setOnCheckedChangeListener((b, on) -> {
            useWater = on;
            reloadModel();
            recalc();
        });
        spinWater.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                ArrayList<Db.WaterProf> wps = db.waterProfiles();
                if (pos >= 0 && pos < wps.size()) {
                    waterProfileId = wps.get(pos).id;
                    reloadModel();
                    if (useWater) recalc();
                }
            }
            @Override public void onNothingSelected(AdapterView<?> p) { }
        });
        findViewById(R.id.btnWaterEdit).setOnClickListener(v -> waterEditDialog());
    }

    private void renderWaterProfiles() {
        Spinner spinWater = findViewById(R.id.spinWater);
        ArrayList<String> names = new ArrayList<String>();
        names.add("— без воды —");
        for (Db.WaterProf w : db.waterProfiles()) names.add(w.name);
        spinWater.setAdapter(new ArrayAdapter<String>(this, android.R.layout.simple_spinner_dropdown_item, names));
    }

    /** Пикер удобрения с поиском (вместо спиннера на 366 строк). */
    private void fertPickerDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (8 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad, pad, pad);
        final EditText edSearch = new EditText(this);
        edSearch.setHint("Поиск по названию…");
        edSearch.setSingleLine(true);
        box.addView(edSearch);
        final ArrayList<Db.Fert> shown = new ArrayList<Db.Fert>(db.ferts());
        final ArrayAdapter<String> adapter = new ArrayAdapter<String>(this, android.R.layout.simple_list_item_1);
        final ListView lv = new ListView(this);
        lv.setAdapter(adapter);
        final Runnable refresh = () -> {
            adapter.clear();
            for (Db.Fert f : shown) adapter.add(fertShort(f).isEmpty() ? f.name : f.name + "\n" + fertShort(f));
            adapter.notifyDataSetChanged();
        };
        refresh.run();
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, (int) (380 * getResources().getDisplayMetrics().density));
        lv.setLayoutParams(lp);
        box.addView(lv);
        edSearch.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
            public void afterTextChanged(android.text.Editable s) {
                String q = s.toString().toLowerCase(Locale.ROOT).trim();
                shown.clear();
                for (Db.Fert f : db.ferts())
                    if (q.isEmpty() || f.name.toLowerCase(Locale.ROOT).contains(q)) shown.add(f);
                refresh.run();
            }
        });
        lv.setOnItemClickListener((p, v, pos, id) -> {
            if (pos < 0 || pos >= shown.size()) return;
            fertAmountDialog(shown.get(pos));
        });
        new AlertDialog.Builder(this)
                .setTitle("Добавить удобрение в раствор")
                .setView(box)
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void fertAmountDialog(final Db.Fert f) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad, pad, 0);
        final EditText ed = new EditText(this);
        ed.setHint("Кол-во, г/л");
        ed.setInputType(android.text.InputType.TYPE_CLASS_NUMBER | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
        ed.requestFocus();
        box.addView(ed);
        new AlertDialog.Builder(this)
                .setTitle(f.name)
                .setView(box)
                .setPositiveButton("Добавить", (d, w) -> {
                    double kol = parse(ed.getText().toString());
                    if (kol <= 0) { toast("Введите кол-во в г/л"); return; }
                    solution.add(new Db.SolItem(f.id, kol));
                    renderSolution();
                    recalc();
                    toast("Добавлено: " + f.name);
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    /** «В раствор» из базы удобрений. */
    private void addToSolution(final int fertId) {
        Db.Fert f = db.fert(fertId);
        if (f == null) return;
        fertAmountDialog(f);
    }

    /** Второстепенные действия расчёта. */
    private void calcActionsDialog() {
        bottomActions("Действия с раствором", new String[]{
                "Сохранить раствор", "Загрузить раствор",
                "Баки A/B", "Маточный раствор", "pH / кислота",
                "Настройки кокоса", "Поделиться рецептом", "Экспорт рецепта (.npk.json)"}, w -> {
            if (w == 0) saveSolutionDialog();
            else if (w == 1) loadDialog();
            else if (w == 2) abDialog();
            else if (w == 3) stockDialog();
            else if (w == 4) acidDialog();
            else if (w == 5) cocoDialog();
            else if (w == 6) shareRecipe();
            else exportRecipe();
        });
    }

    private void saveSolutionDialog() {
        if (solution.isEmpty()) { toast("Состав раствора пуст"); return; }
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad, pad, 0);
        final EditText ed = field(box, "Название раствора", "");
        new AlertDialog.Builder(this)
                .setTitle("Сохранить раствор")
                .setView(box)
                .setPositiveButton(R.string.save, (d, w) -> {
                    String name = ed.getText().toString().trim();
                    if (TextUtils.isEmpty(name)) { toast("Введите название"); return; }
                    db.insertSolution(name, solution);
                    toast("Сохранено");
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private static final String[] WATER_IONS = {"N", "P", "K", "Ca", "Mg", "S", "Cl", "Na"};

    private void waterEditDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad, pad, 0);

        final EditText edName = field(box, "Название (например Осмос / Водопровод)", "");
        final HashMap<String, EditText> ionFields = new HashMap<String, EditText>();

        HashMap<Integer, Double> cur = new HashMap<Integer, Double>();
        if (waterProfileId > 0) cur = db.waterMg((int) waterProfileId);
        for (final String ion : WATER_IONS) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            TextView lbl = new TextView(this);
            lbl.setText(ion + ", мг/л:");
            lbl.setMinWidth((int) (100 * getResources().getDisplayMetrics().density));
            lbl.setGravity(Gravity.CENTER_VERTICAL);
            row.addView(lbl);
            EditText ed = new EditText(this);
            ed.setInputType(android.text.InputType.TYPE_CLASS_NUMBER | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
            Double v = null;
            for (HashMap.Entry<Integer, Double> e : cur.entrySet()) {
                if (ion.equals(db.elementName(e.getKey()))) v = e.getValue();
            }
            if (v != null) ed.setText(fmt(v));
            row.addView(ed, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            box.addView(row);
            ionFields.put(ion, ed);
        }

        new AlertDialog.Builder(this)
                .setTitle("Новый профиль воды")
                .setView(wrapScroll(box))
                .setPositiveButton(R.string.save, (d, w) -> {
                    String name = edName.getText().toString().trim();
                    if (TextUtils.isEmpty(name)) name = "Вода";
                    HashMap<Integer, Double> mg = new HashMap<Integer, Double>();
                    for (String ion : WATER_IONS) {
                        EditText ed = ionFields.get(ion);
                        if (ed == null) continue;
                        double v = parse(ed.getText().toString());
                        if (v <= 0) continue;
                        for (Db.El e : db.elements()) {
                            if (ion.equals(e.name)) { mg.put(e.id, v); break; }
                        }
                    }
                    db.insertWaterProfile(name, mg);
                    renderWaterProfiles();
                    ArrayList<Db.WaterProf> wps = db.waterProfiles();
                    if (!wps.isEmpty()) waterProfileId = wps.get(wps.size() - 1).id;
                    useWater = true;
                    ((ToggleButton) findViewById(R.id.tglWater)).setChecked(true);
                    reloadModel();
                    recalc();
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    // ================= этап 3: баки A/B, маточники, pH =================

    private double cocoCa = 25, cocoMg = 18; // вычет на буферизацию кокоса, мг/л

    private double volume() {
        double v = parse(((EditText) findViewById(R.id.edVolume)).getText().toString());
        return v > 0 ? v : 0;
    }

    /** 3.5 кокос: Ca/Mg уходит на обмен с субстратом — поднимаем цель. */
    private void applyCoco(Calc.Result res) {
        if (!((ToggleButton) findViewById(R.id.tglCoco)).isChecked()) return;
        for (Calc.Row r : res.rows) {
            if ("Ca".equals(r.name)) r.target += cocoCa;
            else if ("Mg".equals(r.name)) r.target += cocoMg;
            else continue;
            r.colorKind = Calc.colorKind(r.mg, r.target);
        }
    }

    private void cocoDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad, pad, 0);
        final EditText edCa = field(box, "Доп. потребность Ca на кокосе, мг/л", fmt(cocoCa));
        final EditText edMg = field(box, "Доп. потребность Mg на кокосе, мг/л", fmt(cocoMg));
        TextView hint = new TextView(this);
        hint.setText("Кокос удерживает Ca и Mg (катионный обмен) и отдаёт K.\n" +
                "При включённом «буфер» цель по Ca/Mg в расчёте увеличивается на эти значения.\n" +
                "Тумблер «буфер» — на вкладке «Расчёт» (строка «Кокос»); долгий тап по нему — эти настройки.");
        hint.setTextSize(12f);
        box.addView(hint);
        new AlertDialog.Builder(this)
                .setTitle("Буферизация кокоса")
                .setView(wrapScroll(box))
                .setPositiveButton(R.string.ok, (d, w) -> {
                    cocoCa = parse(edCa.getText().toString());
                    cocoMg = parse(edMg.getText().toString());
                    db.putSetting("coco_ca", String.valueOf(cocoCa));
                    db.putSetting("coco_mg", String.valueOf(cocoMg));
                    recalc();
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    /** 3.1 маточный раствор. */
    private void stockDialog() {
        if (solution.isEmpty()) { toast("Состав раствора пуст"); return; }
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad, pad, 0);
        final EditText edFactor = field(box, "Кратность концентрата (×100, ×200…)", "100");
        TextView lbl = new TextView(this);
        lbl.setTextSize(13f);
        box.addView(lbl);
        final Runnable upd = () -> {
            double f = parse(edFactor.getText().toString());
            StringBuilder sb = new StringBuilder();
            if (f < 2) { lbl.setText("Введите кратность ≥ 2"); return; }
            ArrayList<Brew.StockLine> lines = Brew.stock(model, toDoses(), f, volume());
            for (Brew.StockLine s : lines) {
                sb.append(s.name).append("\n   ").append(fmt(s.gramsPerL)).append(" г/л концентрата");
                if (volume() > 0) sb.append("  (").append(fmt(s.gramsTotal)).append(" г на ").append(fmt(volume())).append(" л)");
                sb.append("  →  ").append(fmt(s.mlPerL)).append(" мл/л рабочего\n");
                if (s.overSolubility) {
                    sb.append("   ⚠ ПРЕВЫШЕНА растворимость ~").append(fmt(s.solubility))
                      .append(" г/л — уменьшите кратность!\n");
                }
            }
            sb.append("\nДозировка: ").append(fmt(1000.0 / f))
              .append(" мл концентрата на 1 л рабочего раствора");
            double vol = volume();
            if (vol > 0) sb.append("\nНа ").append(fmt(vol)).append(" л: ")
                    .append(fmt(1000.0 / f * vol)).append(" мл концентрата");
            lbl.setText(sb.toString());
        };
        edFactor.addTextChangedListener(simpleWatcher(upd));
        upd.run();
        new AlertDialog.Builder(this)
                .setTitle("Маточный раствор")
                .setView(wrapScroll(box))
                .setPositiveButton(R.string.ok, null)
                .show();
    }

    /** 3.2 + 3.3 баки A/B. */
    private void abDialog() {
        if (solution.isEmpty()) { toast("Состав раствора пуст"); return; }
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad, pad, 0);
        final EditText edFactor = field(box, "Кратность концентрата (×100, ×200…)", "100");
        TextView lbl = new TextView(this);
        lbl.setTextSize(13f);
        box.addView(lbl);
        final Runnable upd = () -> {
            double f = parse(edFactor.getText().toString());
            if (f < 2) { lbl.setText("Введите кратность ≥ 2"); return; }
            Brew.TankSplit ts = Brew.splitTanks(model, toDoses(), f, volume());
            StringBuilder sb = new StringBuilder();
            sb.append("БАК A (кальций + хелаты):\n");
            for (Brew.TankItem it : ts.tankA) {
                sb.append("  ").append(it.name).append(" — ").append(fmt(it.gramsPerL)).append(" г/л конц.");
                if (volume() > 0) sb.append(" (").append(fmt(it.gramsTotal)).append(" г)");
                sb.append("\n");
                if (it.movable) sb.append("     (без Ca/S/P — можно переместить в B)\n");
            }
            if (ts.tankA.isEmpty()) sb.append("  — пусто —\n");
            sb.append("\nБАК B (сульфаты, фосфаты, микро):\n");
            for (Brew.TankItem it : ts.tankB) {
                sb.append("  ").append(it.name).append(" — ").append(fmt(it.gramsPerL)).append(" г/л конц.");
                if (volume() > 0) sb.append(" (").append(fmt(it.gramsTotal)).append(" г)");
                sb.append("\n");
                if (it.movable) sb.append("     (без Ca/S/P — можно переместить в A)\n");
            }
            if (ts.tankB.isEmpty()) sb.append("  — пусто —\n");
            sb.append("\nДозировка: по ").append(fmt(1000.0 / f))
              .append(" мл из КАЖДОГО бака на 1 л рабочего");
            double vol = volume();
            if (vol > 0) sb.append("\nНа ").append(fmt(vol)).append(" л: по ")
                    .append(fmt(1000.0 / f * vol)).append(" мл из каждого бака");
            if (!ts.warnings.isEmpty()) {
                sb.append("\n\n⚠ ПРОВЕРКА СОВМЕСТИМОСТИ:\n");
                for (String w : ts.warnings) sb.append("  • ").append(w).append("\n");
            } else {
                sb.append("\n\nСовместимость в парах A/B: ок (Ca и сульфаты/фосфаты разнесены)");
            }
            lbl.setText(sb.toString());
        };
        edFactor.addTextChangedListener(simpleWatcher(upd));
        upd.run();
        new AlertDialog.Builder(this)
                .setTitle("Баки A/B")
                .setView(wrapScroll(box))
                .setPositiveButton(R.string.ok, null)
                .show();
    }

    /** 3.4 подкисление. */
    private void acidDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad, pad, 0);
        final EditText edAlk = field(box, "Щёлочность воды, мг/л CaCO3 (1 °dKH = 17.9)", "");
        final Spinner spinAcid = new Spinner(this);
        ArrayList<String> acidNames = new ArrayList<String>();
        for (Brew.Acid a : Brew.ACIDS) acidNames.add(a.name);
        spinAcid.setAdapter(new ArrayAdapter<String>(this, android.R.layout.simple_spinner_dropdown_item, acidNames));
        box.addView(spinAcid);
        TextView lbl = new TextView(this);
        lbl.setTextSize(13f);
        box.addView(lbl);
        final Runnable upd = () -> {
            double alk = parse(edAlk.getText().toString());
            int idx = Math.max(0, spinAcid.getSelectedItemPosition());
            Brew.AcidResult r = Brew.acidDose(alk, idx, volume());
            StringBuilder sb = new StringBuilder();
            if (alk <= 0) {
                sb.append("Введите щёлочность воды (на осмосе ≈ 0 — подкислять не нужно).\n");
            } else {
                sb.append("→ ").append(fmt(r.mlPerL)).append(" мл/л ");
                double vol = volume();
                if (vol > 0) sb.append("  (").append(fmt(r.mlTotal)).append(" мл на ").append(fmt(vol)).append(" л)");
                sb.append("\n");
            }
            if (r.addedN > 0) sb.append("Попутно вносится N: ").append(fmt(r.addedN)).append(" мг/л — учтите в программе.\n");
            if (r.addedP > 0) sb.append("Попутно вносится P: ").append(fmt(r.addedP)).append(" мг/л — учтите в программе.\n");
            sb.append("\nРасчёт по первой ступени кислоты; фосфорная также слегка буферирует pH.");
            lbl.setText(sb.toString());
        };
        edAlk.addTextChangedListener(simpleWatcher(upd));
        spinAcid.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) { upd.run(); }
            @Override public void onNothingSelected(AdapterView<?> p) { }
        });
        upd.run();
        new AlertDialog.Builder(this)
                .setTitle("Подкисление")
                .setView(wrapScroll(box))
                .setPositiveButton(R.string.ok, null)
                .show();
    }

    private ArrayList<Calc.Dose> toDoses() {
        ArrayList<Calc.Dose> doses = new ArrayList<Calc.Dose>();
        for (Db.SolItem it : solution) doses.add(new Calc.Dose(it.fertId, it.kol));
        return doses;
    }

    private android.text.TextWatcher simpleWatcher(final Runnable r) {
        return new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
            public void afterTextChanged(android.text.Editable s) { r.run(); }
        };
    }

    // ================= этап 2: Solver — подбор под профиль =================

    private ListView listSolverTargets, listSolverResult;
    private final HashMap<Integer, Double> solverTargets = new HashMap<Integer, Double>();
    private final HashMap<Integer, Boolean> solverChecked = new HashMap<Integer, Boolean>();
    private ArrayList<Solver.Solution> solverSolutions;
    private int solverVariant = 0;

    private void wireSolver() {
        listSolverTargets = findViewById(R.id.listSolverTargets);
        listSolverResult = findViewById(R.id.listSolverResult);
        findViewById(R.id.btnSolve).setOnClickListener(v -> runSolver());
        findViewById(R.id.btnSolveToCalc).setOnClickListener(v -> solverToCalc());
        findViewById(R.id.btnRestrict).setOnClickListener(v -> restrictDialog());
    }

    // ----- этап 2.4: ограничения (запрет удобрений) -----

    private final java.util.HashSet<Integer> bannedFerts = new java.util.HashSet<Integer>();

    private void restrictDialog() {
        final ArrayList<Db.Fert> all = db.ferts();
        final java.util.HashSet<Integer> sel = new java.util.HashSet<Integer>(bannedFerts);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (8 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad, pad, pad);

        final EditText edSearch = new EditText(this);
        edSearch.setHint("Поиск по названию");
        edSearch.setSingleLine(true);
        box.addView(edSearch);

        // видимый (отфильтрованный) список — фильтрация contains, не prefix как у ArrayAdapter
        final ArrayList<Db.Fert> shown = new ArrayList<Db.Fert>(all);

        TextView hint = new TextView(this);
        hint.setText("Отмеченные — ЗАПРЕЩЕНЫ в подборе:");
        hint.setTextSize(12f);
        box.addView(hint);

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        Button btnAll = new Button(this);
        btnAll.setText("Установить все галки");
        Button btnNone = new Button(this);
        btnNone.setText("Снять все");
        btnRow.addView(btnAll, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        btnRow.addView(btnNone, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        box.addView(btnRow);

        final ArrayAdapter<String> adapter = new ArrayAdapter<String>(this, android.R.layout.simple_list_item_multiple_choice) {
            @Override public View getView(int pos, View conv, ViewGroup parent) {
                View v = super.getView(pos, conv, parent);
                if (pos >= 0 && pos < shown.size()) {
                    ((android.widget.CheckedTextView) v).setChecked(sel.contains(shown.get(pos).id));
                }
                return v;
            }
        };
        final Runnable refresh = () -> {
            adapter.clear();
            for (Db.Fert f : shown) adapter.add(f.name);
            adapter.notifyDataSetChanged();
        };
        refresh.run();
        final ListView lv = new ListView(this);
        lv.setAdapter(adapter);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, (int) (380 * getResources().getDisplayMetrics().density));
        lv.setLayoutParams(lp);
        box.addView(lv);
        // тап по строке = переключить галку
        lv.setOnItemClickListener((p, v, pos, fid) -> {
            if (pos < 0 || pos >= shown.size()) return;
            int fid2 = shown.get(pos).id;
            if (sel.contains(fid2)) sel.remove(fid2); else sel.add(fid2);
            adapter.notifyDataSetChanged();
        });

        btnAll.setOnClickListener(v -> {
            // действует на текущую выборку: с пустым поиском — на все удобрения
            for (Db.Fert f : shown) sel.add(f.id);
            adapter.notifyDataSetChanged();
        });
        btnNone.setOnClickListener(v -> {
            for (Db.Fert f : shown) sel.remove(f.id);
            adapter.notifyDataSetChanged();
        });

        edSearch.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
            public void afterTextChanged(android.text.Editable s) {
                String q = s.toString().toLowerCase(Locale.ROOT).trim();
                shown.clear();
                for (Db.Fert f : all)
                    if (q.isEmpty() || f.name.toLowerCase(Locale.ROOT).contains(q)) shown.add(f);
                refresh.run();
            }
        });

        new AlertDialog.Builder(this)
                .setTitle("Ограничения подбора")
                .setView(box)
                .setPositiveButton(R.string.ok, (d, w) -> {
                    bannedFerts.clear();
                    bannedFerts.addAll(sel);
                    ((Button) findViewById(R.id.btnRestrict)).setText(
                            bannedFerts.isEmpty() ? "Ограничения (все удобрения)"
                                    : "Ограничения (запрещено: " + bannedFerts.size() + ")");
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void renderSolverTargets() {
        reloadModel();
        final ArrayList<Db.El> els = new ArrayList<Db.El>();
        solverTargets.clear();
        for (Db.El e : db.elements()) {
            double t = model.target(cultureId, e.id, phase);
            if (t > 0) {
                els.add(e);
                solverTargets.put(e.id, t);
                if (!solverChecked.containsKey(e.id)) solverChecked.put(e.id, true);
            }
        }
        listSolverTargets.setAdapter(new BaseAdapter() {
            @Override public int getCount() { return els.size(); }
            @Override public Object getItem(int pos) { return els.get(pos); }
            @Override public long getItemId(int pos) { return pos; }
            @Override public View getView(int pos, View conv, ViewGroup parent) {
                View v = conv;
                if (v == null) v = getLayoutInflater().inflate(R.layout.item_target, parent, false);
                final Db.El e = els.get(pos);
                CheckBox chk = v.findViewById(R.id.chkUse);
                TextView name = v.findViewById(R.id.txtElName);
                EditText ed = v.findViewById(R.id.edTarget);
                chk.setOnCheckedChangeListener(null);
                chk.setChecked(solverChecked.containsKey(e.id) && solverChecked.get(e.id));
                chk.setOnCheckedChangeListener((b, on) -> solverChecked.put(e.id, on));
                name.setText(e.name + " — " + e.fullname);
                ed.setText(fmt(solverTargets.get(e.id)));
                if (ed.getTag() == null) {
                    ed.addTextChangedListener(new android.text.TextWatcher() {
                        public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
                        public void onTextChanged(CharSequence s, int a, int b, int c) { }
                        public void afterTextChanged(android.text.Editable s) {
                            try {
                                solverTargets.put(e.id, Double.parseDouble(s.toString().replace(',', '.')));
                            } catch (NumberFormatException ignored) { }
                        }
                    });
                    ed.setTag(true);
                }
                return v;
            }
        });
    }

    private void runSolver() {
        reloadModel();
        HashMap<Integer, Double> targets = new HashMap<Integer, Double>();
        for (HashMap.Entry<Integer, Double> t : solverTargets.entrySet()) {
            if (solverChecked.containsKey(t.getKey()) && solverChecked.get(t.getKey()) && t.getValue() > 0) {
                targets.put(t.getKey(), t.getValue());
            }
        }
        if (targets.isEmpty()) { toast("Отметьте хотя бы один элемент"); return; }
        Solver.Options opt = new Solver.Options();
        opt.banned.addAll(bannedFerts);
        solverSolutions = Solver.variants(model, targets, opt, 3);
        if (solverSolutions == null || solverSolutions.isEmpty()) {
            solverSolutions = null;
            ((TextView) findViewById(R.id.lblSolverStat)).setText("Решение не найдено");
            listSolverResult.setAdapter(new ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, new String[]{}));
            toast("Не удалось подобрать — ослабьте нормы или ограничения");
            return;
        }
        solverVariant = 0;
        showSolverSolution();
    }

    private void showSolverSolution() {
        if (solverSolutions == null || solverSolutions.isEmpty()) return;
        final Solver.Solution s = solverSolutions.get(solverVariant);
        TextView lbl = findViewById(R.id.lblSolverStat);
        StringBuilder sb = new StringBuilder();
        sb.append("Вариант ").append(solverVariant + 1).append("/").append(solverSolutions.size())
          .append(" (").append(s.strategy).append(")")
          .append("\nСоответствие: ").append(fmt(s.matchPct))
          .append("%   Баланс ионов: ±").append(fmt(s.ionBalance))
          .append("%   Всего: ").append(fmt(s.totalMg)).append(" мг/л");
        if (s.totalCost > 0) sb.append("\nСтоимость: ").append(fmt(s.totalCost)).append(" ₽/л (").append(fmt(s.totalCost * 10)).append(" ₽ на 10 л)");
        if (solverSolutions.size() > 1) {
            sb.append("\n(тап здесь — другой вариант)");
            lbl.setOnClickListener(v -> {
                solverVariant = (solverVariant + 1) % solverSolutions.size();
                showSolverSolution();
            });
        } else {
            lbl.setOnClickListener(null);
        }
        lbl.setText(sb.toString());
        listSolverResult.setAdapter(new BaseAdapter() {
            @Override public int getCount() { return s.items.size(); }
            @Override public Object getItem(int pos) { return s.items.get(pos); }
            @Override public long getItemId(int pos) { return pos; }
            @Override public View getView(int pos, View conv, ViewGroup parent) {
                View v = conv;
                if (v == null) v = getLayoutInflater().inflate(R.layout.item_two, parent, false);
                Solver.Item it = s.items.get(pos);
                ((TextView) v.findViewById(R.id.txtName)).setText(it.name);
                ((TextView) v.findViewById(R.id.txtValue)).setText(fmt(it.grams) + " г/л");
                return v;
            }
        });
        listSolverResult.setOnItemClickListener((p, v, pos, id) -> {
            if (pos < 0 || pos >= s.items.size()) return;
            Solver.Item it = s.items.get(pos);
            bottomActions(it.name + " — " + fmt(it.grams) + " г/л", new String[]{
                    "Весь вариант → в расчёт",
                    "Добавить только это удобрение (" + fmt(it.grams) + " г/л)"}, w -> {
                if (w == 0) {
                    solverToCalc();
                } else {
                    solution.add(new Db.SolItem(it.fertId, it.grams));
                    renderSolution();
                    recalc();
                    toast("Добавлено в расчёт: " + it.name);
                }
            });
        });
    }

    private void solverToCalc() {
        if (solverSolutions == null || solverSolutions.isEmpty()) {
            toast("Сначала нажмите «Подобрать»");
            return;
        }
        Solver.Solution s = solverSolutions.get(solverVariant);
        solution.clear();
        for (Solver.Item it : s.items) solution.add(new Db.SolItem(it.fertId, it.grams));
        renderSolution();
        // переключаемся на расчёт и считаем
        ((Button) findViewById(R.id.navCalc)).performClick();
        recalc();
        toast("Рецепт перенесён в расчёт");
    }

    /** 5.3 снапшот расчёта для виджета. */
    private void updateWidgetSnapshot(Calc.Result res) {
        String culture = null;
        for (Db.Kult k : db.cultures()) {
            if (k.id == cultureId) { culture = k.name; break; }
        }
        db.putSetting("w_culture", (culture == null ? "—" : culture)
                + " · " + (phase == 0 ? "вега" : "цвет"));
        StringBuilder l1 = new StringBuilder();
        double vol = volume();
        l1.append("Всего ").append(fmt(res.totalMg)).append(" мг/л");
        if (vol > 0) l1.append(" · ").append(fmt(res.totalMg * vol / 1000)).append(" г на ").append(fmt(vol)).append(" л");
        db.putSetting("w_line1", l1.toString());
        db.putSetting("w_line2", "EC " + String.format(Locale.US, "%.2f", res.ec)
                + " · PPM500 " + String.format(Locale.US, "%.0f", res.ppm500)
                + " · PPM700 " + String.format(Locale.US, "%.0f", res.ppm700));
        NpkWidgetProvider.refresh(this);
    }

    /** 5.1 калькулятор VPD. */
    private void vpdDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad, pad, 0);
        final EditText edT = field(box, "Температура воздуха, °C", "25");
        final EditText edRh = field(box, "Влажность, %", "60");
        Spinner spinPhase = new Spinner(this);
        spinPhase.setAdapter(new ArrayAdapter<String>(this, android.R.layout.simple_spinner_dropdown_item,
                new String[]{"Вега (цель 0.8–1.1 кПа)", "Цветение (цель 1.2–1.6 кПа)"}));
        box.addView(spinPhase);
        TextView lbl = new TextView(this);
        lbl.setTextSize(14f);
        box.addView(lbl);
        final Runnable upd = () -> {
            double t = parse(edT.getText().toString());
            double rh = parse(edRh.getText().toString());
            if (t < -20 || t > 60 || rh <= 0 || rh > 100) {
                lbl.setText("Введите температуру и влажность 1–100%");
                return;
            }
            double v = Vpd.vpd(t, rh);
            int z = Vpd.zone(v);
            int ph = spinPhase.getSelectedItemPosition();
            lbl.setText("VPD = " + String.format(Locale.US, "%.2f", v) + " кПа — " + Vpd.zoneName(z)
                    + "\n\n" + Vpd.advice(z, ph)
                    + "\n\nПри " + fmt(t) + " °C влажность для цели 1.0 кПа: "
                    + fmt(Vpd.rhForVpd(t, 1.0)) + "%");
        };
        edT.addTextChangedListener(simpleWatcher(upd));
        edRh.addTextChangedListener(simpleWatcher(upd));
        spinPhase.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) { upd.run(); }
            @Override public void onNothingSelected(AdapterView<?> p) { }
        });
        upd.run();
        new AlertDialog.Builder(this)
                .setTitle("Калькулятор VPD")
                .setView(wrapScroll(box))
                .setPositiveButton(R.string.ok, null)
                .show();
    }

    // ================= 5.2 скан этикетки удобрения (OCR + ручной ввод) =================

    private void labelScanDialog() {
        new AlertDialog.Builder(this)
                .setTitle("Скан этикетки")
                .setItems(new String[]{
                        "Сделать фото этикетки",
                        "Выбрать снимок из галереи",
                        "Ввести/вставить текст вручную"}, (d, w) -> {
                    if (w == 0) captureLabel();
                    else if (w == 1) galleryLabel();
                    else manualLabel();
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private java.io.File pendingShotFile; // файл снимка (FileProvider)

    private void captureLabel() {
        try {
            java.io.File dir = getExternalFilesDir(android.os.Environment.DIRECTORY_PICTURES);
            if (dir == null) { toast("Нет внешнего хранилища"); return; }
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
            java.io.File f = new java.io.File(dir, "npk_label_shot.jpg");
            Uri uri = androidx.core.content.FileProvider.getUriForFile(this, "ru.npk.calc.fileprovider", f);
            pendingShotFile = f;
            pendingShotUri = uri;
            Intent i = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
            i.putExtra(MediaStore.EXTRA_OUTPUT, uri);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            startActivityForResult(i, REQ_LABEL_CAM);
        } catch (Exception ex) {
            pendingShotFile = null; pendingShotUri = null;
            toast("Ошибка камеры: " + ex.getMessage());
        }
    }

    private void cleanupShot() {
        if (pendingShotFile != null) { //noinspection ResultOfMethodCallIgnored
            pendingShotFile.delete(); pendingShotFile = null; }
        pendingShotUri = null;
    }

    private void galleryLabel() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("image/*");
        startActivityForResult(i, REQ_LABEL_GAL);
    }

    private void manualLabel() {
        final EditText ed = new EditText(this);
        ed.setMinLines(4);
        ed.setGravity(Gravity.TOP);
        ed.setHint("Азот (N) - 12%\nФосфор (P2O5) - 8,5%\nКалий (K2O) - 24%\n...");
        new AlertDialog.Builder(this)
                .setTitle("Текст этикетки")
                .setView(ed)
                .setPositiveButton("Разобрать", (d, w) ->
                        labelEditorDialog(LabelParser.parse(ed.getText().toString())))
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    /** Декодировать изображение с даунскейлом до ~2048 px по большей стороне. */
    private Bitmap decodeScaled(Uri uri) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            java.io.InputStream is = getContentResolver().openInputStream(uri);
            BitmapFactory.decodeStream(is, null, o);
            is.close();
            int sample = 1;
            while (Math.max(o.outWidth, o.outHeight) / (sample * 2) >= 2048) sample *= 2;
            o = new BitmapFactory.Options();
            o.inSampleSize = sample;
            is = getContentResolver().openInputStream(uri);
            Bitmap b = BitmapFactory.decodeStream(is, null, o);
            is.close();
            return b;
        } catch (Exception ex) {
            toast("Не удалось прочитать изображение: " + ex.getMessage());
            return null;
        }
    }

    private void runOcr(final Bitmap bmp) {
        toast("Распознавание...");
        final com.google.mlkit.vision.text.TextRecognizer rec =
                com.google.mlkit.vision.text.TextRecognition.getClient(
                        com.google.mlkit.vision.text.latin.TextRecognizerOptions.DEFAULT_OPTIONS);
        rec.process(com.google.mlkit.vision.common.InputImage.fromBitmap(bmp, 0))
                .addOnSuccessListener(this, out -> {
                    rec.close();
                    String text = out.getText();
                    if (text == null || text.trim().isEmpty()) {
                        toast("Текст не распознан — попробуйте ввести вручную");
                        manualLabel();
                        return;
                    }
                    labelEditorDialog(LabelParser.parse(text));
                })
                .addOnFailureListener(this, e -> {
                    rec.close();
                    toast("OCR ошибка: " + e.getMessage());
                    manualLabel();
                });
    }

    /** Редактор распознанного состава → создание удобрения в базе. */
    private void labelEditorDialog(LabelParser.Label label) {
        final ArrayList<String> tokens = new ArrayList<String>(label.vals.keySet());
        if (tokens.isEmpty()) {
            toast("Не найдено ни одного элемента с процентом");
            manualLabel();
            return;
        }
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (12 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad, pad, 0);

        final EditText edName = new EditText(this);
        edName.setSingleLine(true);
        edName.setHint("Название удобрения");
        edName.setText(label.name == null ? "Удобрение (этикетка)" : label.name);
        box.addView(edName);

        if (label.leftovers.length() > 0) {
            TextView warn = new TextView(this);
            warn.setTextSize(12f);
            warn.setTextColor(Color.rgb(200, 140, 60));
            warn.setText("Пропущено (нет элемента):\n" + label.leftovers.toString().trim());
            box.addView(warn);
        }

        final HashMap<String, EditText> eds = new HashMap<String, EditText>();
        for (final String tok : tokens) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            TextView tv = new TextView(this);
            tv.setText(tok);
            tv.setMinWidth((int) (70 * getResources().getDisplayMetrics().density));
            row.addView(tv);
            EditText ed = new EditText(this);
            ed.setInputType(android.text.InputType.TYPE_CLASS_NUMBER | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
            ed.setText(String.valueOf(label.vals.get(tok)));
            eds.put(tok, ed);
            row.addView(ed, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            box.addView(row);
        }

        new AlertDialog.Builder(this)
                .setTitle("Состав с этикетки")
                .setView(wrapScroll(box))
                .setPositiveButton("Сохранить в удобрения", (d, w) -> {
                    String name = edName.getText().toString().trim();
                    if (name.isEmpty()) { toast("Пустое имя"); return; }
                    int fid = db.insertFert(name, 0);
                    int n = 0;
                    ArrayList<Db.El> els = db.elements();
                    for (String tok : tokens) {
                        double pct = parse(eds.get(tok).getText().toString());
                        if (pct <= 0) continue;
                        boolean found = false;
                        for (Db.El el : els) {
                            if (el.name.equalsIgnoreCase(tok)) {
                                db.putComp(fid, el.id, pct);
                                n++;
                                found = true;
                                break;
                            }
                        }
                        if (!found) toast("Элемент " + tok + " не найден в базе — пропущен");
                    }
                    renderFerts();
                    toast("Удобрение «" + name + "» создано (" + n + " элементов)");
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    // ================= этап 4: профили, WEGA, шеринг, дневник =================

    /** 4.1 библиотека готовых профилей. */
    private void presetLibraryDialog() {
        final ArrayList<Profiles.Preset> presets = Profiles.all();
        ArrayList<String> names = new ArrayList<String>();
        for (Profiles.Preset p : presets) names.add(p.name);
        new AlertDialog.Builder(this)
                .setTitle("Библиотека профилей")
                .setItems(names.toArray(new String[0]), (d, w) -> applyPreset(presets.get(w)))
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void applyPreset(Profiles.Preset p) {
        long id = db.insertKultGetId(p.name + " ★");
        int applied = 0;
        for (HashMap.Entry<String, double[]> e : p.els.entrySet()) {
            for (Db.El el : db.elements()) {
                if (el.name.equalsIgnoreCase(e.getKey())) {
                    db.putTarget((int) id, el.id, e.getValue()[0], e.getValue()[1]);
                    applied++;
                    break;
                }
            }
        }
        renderCultures();
        renderElements();
        cultureId = (int) id;
        renderCultures();
        toast("Профиль «" + p.name + "» добавлен (" + applied + " элементов)");
    }

    /** 4.2 импорт профиля WEGA HPG (.hpg, key=value). */
    private void importWega() {
        android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(android.content.Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        startActivityForResult(i, REQ_WEGA);
    }

    /** Разбор .hpg: элементы мг/л, микро в мкг/л (Fe=2000 → 2 мг/л). */
    private void applyWega(String text, String fileName) {
        Wega.Profile prof = Wega.parse(text,
                fileName != null ? fileName.replaceAll("(?i)\\.hpg$", "") : null);
        HashMap<String, Double> vals = prof.vals;
        if (vals.isEmpty()) { toast("В файле не найдено элементов — это .hpg профиль?"); return; }
        String name = prof.name;
        long id = db.insertKultGetId(name + " (WEGA)");
        int applied = 0;
        for (HashMap.Entry<String, Double> e : vals.entrySet()) {
            for (Db.El el : db.elements()) {
                if (el.name.equalsIgnoreCase(e.getKey())) {
                    db.putTarget((int) id, el.id, e.getValue(), e.getValue());
                    applied++;
                    break;
                }
            }
        }
        renderCultures();
        renderElements();
        cultureId = (int) id;
        renderCultures();
        toast("WEGA профиль «" + name + "»: " + applied + " элементов");
    }

    /** 4.3 шеринг рецепта текстом. */
    private void shareRecipe() {
        if (solution.isEmpty()) { toast("Состав раствора пуст"); return; }
        StringBuilder sb = new StringBuilder();
        sb.append("Рецепт NPK Calculator");
        Db.Kult k = null;
        for (Db.Kult kk : db.cultures()) if (kk.id == cultureId) k = kk;
        if (k != null) sb.append(" — ").append(k.name).append(", ").append(phase == 0 ? "вега" : "цветение");
        double vol = volume();
        if (vol > 0) sb.append("\nОбъём: ").append(fmt(vol)).append(" л");
        sb.append("\n\nСостав:");
        for (Db.SolItem it : solution) {
            Db.Fert f = db.fert(it.fertId);
            sb.append("\n• ").append(f == null ? "?" : f.name)
              .append(" — ").append(fmt(it.kol)).append(" г/л");
            if (vol > 0) sb.append("  (").append(fmt(it.kol * vol)).append(" г)");
        }
        if (lastCalc != null) {
            sb.append("\n\nEC ").append(String.format(Locale.US, "%.2f", lastCalc.ec))
              .append(" мСм/см, PPM500 ").append(String.format(Locale.US, "%.0f", lastCalc.ppm500))
              .append(", PPM700 ").append(String.format(Locale.US, "%.0f", lastCalc.ppm700));
        }
        android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_SEND);
        i.setType("text/plain");
        i.putExtra(android.content.Intent.EXTRA_SUBJECT, "Рецепт NPK");
        i.putExtra(android.content.Intent.EXTRA_TEXT, sb.toString());
        startActivity(android.content.Intent.createChooser(i, "Поделиться рецептом"));
    }

    private void exportRecipe() {
        if (solution.isEmpty()) { toast("Состав раствора пуст"); return; }
        android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(android.content.Intent.CATEGORY_OPENABLE);
        i.setType("application/json");
        i.putExtra(android.content.Intent.EXTRA_TITLE, "recipe.npk.json");
        startActivityForResult(i, REQ_RECIPE_EXP);
    }

    private void importRecipe() {
        android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(android.content.Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        startActivityForResult(i, REQ_RECIPE_IMP);
    }

    private String recipeToJson() {
        try {
            JSONObject root = new JSONObject();
            root.put("app", "npk-calc");
            root.put("type", "recipe");
            double vol = volume();
            if (vol > 0) root.put("volume", vol);
            for (Db.Kult k : db.cultures()) {
                if (k.id == cultureId) { root.put("culture", k.name); break; }
            }
            root.put("phase", phase);
            JSONArray items = new JSONArray();
            for (Db.SolItem it : solution) {
                Db.Fert f = db.fert(it.fertId);
                JSONObject o = new JSONObject();
                o.put("name", f == null ? "?" : f.name);
                o.put("id", it.fertId);
                o.put("kol", it.kol);
                items.put(o);
            }
            root.put("items", items);
            return root.toString(2);
        } catch (Exception ex) {
            throw new RuntimeException(ex);
        }
    }

    /** Импорт рецепта: сопоставление удобрений по id, затем по имени. */
    private void recipeFromJson(String text) {
        try {
            JSONObject root = new JSONObject(text);
            if (!"recipe".equals(root.optString("type"))) {
                toast("Это не файл рецепта (.npk.json)");
                return;
            }
            ArrayList<Db.Fert> ferts = db.ferts();
            JSONArray items = root.getJSONArray("items");
            ArrayList<Db.SolItem> loaded = new ArrayList<Db.SolItem>();
            ArrayList<String> missing = new ArrayList<String>();
            for (int i = 0; i < items.length(); i++) {
                JSONObject o = items.getJSONObject(i);
                int byId = o.optInt("id", -1);
                String name = o.optString("name");
                double kol = o.optDouble("kol", 0);
                int found = -1;
                for (Db.Fert f : ferts) {
                    if (f.id == byId) { found = f.id; break; }
                }
                if (found < 0) {
                    for (Db.Fert f : ferts) {
                        if (f.name.equalsIgnoreCase(name.trim())) { found = f.id; break; }
                    }
                }
                if (found >= 0 && kol > 0) loaded.add(new Db.SolItem(found, kol));
                else missing.add(name);
            }
            solution.clear();
            solution.addAll(loaded);
            renderSolution();
            recalc();
            if (missing.isEmpty()) toast("Рецепт загружен: " + loaded.size() + " поз.");
            else toast("Загружено " + loaded.size() + " поз., не найдено: " + TextUtils.join(", ", missing));
        } catch (Exception ex) {
            toast("Ошибка разбора рецепта: " + ex.getMessage());
        }
    }

    /** 4.4 дневник замеров EC/pH с графиком. */
    private void journalDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (8 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad, pad, pad);

        final JournalChartView chart = new JournalChartView(this);
        box.addView(chart, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, (int) (220 * getResources().getDisplayMetrics().density)));

        final ArrayAdapter<String> listAdapter = new ArrayAdapter<String>(this, android.R.layout.simple_list_item_1);
        final ListView lv = new ListView(this);
        lv.setAdapter(listAdapter);
        box.addView(lv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, (int) (200 * getResources().getDisplayMetrics().density)));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        final EditText edEc = new EditText(this);
        edEc.setHint("EC");
        edEc.setInputType(android.text.InputType.TYPE_CLASS_NUMBER | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
        final EditText edPh = new EditText(this);
        edPh.setHint("pH");
        edPh.setInputType(android.text.InputType.TYPE_CLASS_NUMBER | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
        row.addView(edEc, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(edPh, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        box.addView(row);
        final EditText edNote = new EditText(this);
        edNote.setHint("Заметка (необязательно)");
        edNote.setSingleLine(true);
        box.addView(edNote);
        if (lastCalc != null && lastCalc.ec > 0) {
            edEc.setText(String.format(Locale.US, "%.2f", lastCalc.ec));
        }

        Button btnAdd = new Button(this);
        btnAdd.setText("Добавить замер");
        box.addView(btnAdd);

        final java.text.SimpleDateFormat df = new java.text.SimpleDateFormat("dd.MM HH:mm", Locale.getDefault());

        final Runnable[] refresh = new Runnable[1];
        refresh[0] = () -> {
            ArrayList<Db.JournalEntry> entries = db.journal(); // по возрастанию
            int n = entries.size();
            double[] ecA = new double[n];
            double[] phA = new double[n];
            for (int i = 0; i < n; i++) { ecA[i] = entries.get(i).ec; phA[i] = entries.get(i).ph; }
            chart.setData(ecA, phA);
            listAdapter.clear();
            for (int i = n - 1; i >= 0; i--) { // в списке — свежие сверху
                Db.JournalEntry e = entries.get(i);
                StringBuilder sb = new StringBuilder(df.format(new java.util.Date(e.ts)));
                if (e.ec > 0) sb.append("  EC ").append(fmt(e.ec));
                if (e.ph > 0) sb.append("  pH ").append(fmt(e.ph));
                if (!TextUtils.isEmpty(e.note)) sb.append("\n").append(e.note);
                listAdapter.add(sb.toString());
            }
            listAdapter.notifyDataSetChanged();
        };
        refresh[0].run();

        btnAdd.setOnClickListener(v -> {
            double ec = parse(edEc.getText().toString());
            double ph = parse(edPh.getText().toString());
            if (ec <= 0 && ph <= 0) { toast("Введите EC или pH"); return; }
            db.addJournal(System.currentTimeMillis(), ec, ph, edNote.getText().toString().trim());
            edEc.setText(""); edPh.setText(""); edNote.setText("");
            refresh[0].run();
            toast("Замер записан");
        });

        lv.setOnItemLongClickListener((p, v, pos, id) -> {
            final ArrayList<Db.JournalEntry> entries = db.journal();
            int idx = entries.size() - 1 - pos; // список в обратном порядке
            if (idx < 0 || idx >= entries.size()) return true;
            confirm("Удалить запись?", () -> {
                db.deleteJournal(entries.get(idx).id);
                refresh[0].run();
            });
            return true;
        });

        new AlertDialog.Builder(this)
                .setTitle("Дневник EC/pH")
                .setView(wrapScroll(box))
                .setPositiveButton(R.string.ok, null)
                .show();
    }

    // ================= экран «Ещё» =================

    private void wireMore() {
        ListView listMore = findViewById(R.id.listMore);
        listMore.setOnItemClickListener((p, v, pos, id) -> {
            if (pos < 0 || pos >= MORE_ITEMS.length) return;
            switch (pos) {
                case 0: // программа питания
                    showPage((Button) findViewById(R.id.navMore), findViewById(R.id.pageElements));
                    break;
                case 1: presetLibraryDialog(); break;
                case 2: importWega(); break;
                case 3: journalDialog(); break;
                case 4: vpdDialog(); break;
                case 5: labelScanDialog(); break;
                case 6: shareRecipe(); break;
                case 7: exportRecipe(); break;
                case 8: importRecipe(); break;
                case 9: exportDb(); break;
                case 10: importDb(); break;
            }
        });
    }

    private static final String[][] MORE_ITEMS = {
            {"Программа питания", "Элементы, нормы мг/л по культурам"},
            {"Библиотека профилей", "Готовые программы питания"},
            {"Импорт профиля WEGA", "Файл .hpg с портала"},
            {"Дневник EC/pH", "Замеры и график"},
            {"Калькулятор VPD", "Температура и влажность"},
            {"Скан этикетки (OCR)", "Фото, галерея или текст"},
            {"Поделиться рецептом", "Текстом в мессенджер"},
            {"Экспорт рецепта", "Файл .npk.json"},
            {"Импорт рецепта", "Файл .npk.json"},
            {"Экспорт базы", "Полный бэкап npk_backup.json"},
            {"Импорт базы", "ВНИМАНИЕ: заменит данные!"},
    };

    private void renderMoreMenu() {
        ListView listMore = findViewById(R.id.listMore);
        listMore.setAdapter(new BaseAdapter() {
            @Override public int getCount() { return MORE_ITEMS.length; }
            @Override public Object getItem(int pos) { return MORE_ITEMS[pos]; }
            @Override public long getItemId(int pos) { return pos; }
            @Override public View getView(int pos, View conv, ViewGroup parent) {
                View v = conv;
                if (v == null) v = getLayoutInflater().inflate(R.layout.item_two, parent, false);
                ((TextView) v.findViewById(R.id.txtName)).setText(MORE_ITEMS[pos][0] + "\n" + MORE_ITEMS[pos][1]);
                ((TextView) v.findViewById(R.id.txtValue)).setText("");
                return v;
            }
        });
    }

    private JSONObject dbToJson() {
        try {
            JSONObject root = new JSONObject();
            JSONArray els = new JSONArray();
            for (Db.El e : db.elements()) {
                JSONObject o = new JSONObject();
                o.put("id", e.id); o.put("name", e.name); o.put("fullname", e.fullname);
                o.put("oxide", e.oxide); o.put("id_kof", e.idKof);
                els.put(o);
            }
            root.put("elements", els);
            JSONArray ks = new JSONArray();
            for (Db.Kof k : db.kofs()) {
                JSONObject o = new JSONObject();
                o.put("id", k.id); o.put("factor", k.factor); o.put("target_id", k.targetId); o.put("name", k.name);
                ks.put(o);
            }
            root.put("kof", ks);
            JSONArray ks2 = new JSONArray();
            for (Db.Kult k : db.cultures()) {
                JSONObject o = new JSONObject();
                o.put("id", k.id); o.put("name", k.name); o.put("ph", k.ph);
                ks2.put(o);
            }
            root.put("kult", ks2);
            JSONArray kc = new JSONArray();
            for (Db.Kult k : db.cultures()) {
                for (Db.El e : db.elements()) {
                    double vega = db.target(k.id, e.id, 0);
                    double cvet = db.target(k.id, e.id, 1);
                    if (vega > 0 || cvet > 0) {
                        JSONObject o = new JSONObject();
                        o.put("kult", k.id); o.put("el", e.id); o.put("vega", vega); o.put("cvet", cvet);
                        kc.put(o);
                    }
                }
            }
            root.put("konc", kc);
            JSONArray fs = new JSONArray();
            for (Db.Fert f : db.ferts()) {
                JSONObject o = new JSONObject();
                o.put("id", f.id); o.put("name", f.name); o.put("price", f.price);
                JSONArray cs = new JSONArray();
                for (Db.Comp c : db.composition(f.id)) {
                    JSONObject co = new JSONObject();
                    co.put("el", c.elId); co.put("percent", c.percent);
                    cs.put(co);
                }
                o.put("comp", cs);
                fs.put(o);
            }
            root.put("ferts", fs);
            JSONArray ss = new JSONArray();
            for (Db.Sol s : db.solutions()) {
                JSONObject o = new JSONObject();
                o.put("id", s.id); o.put("name", s.name);
                JSONArray its = new JSONArray();
                for (Db.SolItem it : db.solutionItems(s.id)) {
                    JSONObject io = new JSONObject();
                    io.put("fert", it.fertId); io.put("kol", it.kol);
                    its.put(io);
                }
                o.put("items", its);
                ss.put(o);
            }
            root.put("solutions", ss);
            JSONArray wps = new JSONArray();
            for (Db.WaterProf w : db.waterProfiles()) {
                JSONObject o = new JSONObject();
                o.put("id", w.id); o.put("name", w.name);
                JSONArray mg = new JSONArray();
                for (HashMap.Entry<Integer, Double> e : db.waterMg(w.id).entrySet()) {
                    JSONObject mo = new JSONObject();
                    mo.put("el", e.getKey()); mo.put("mg", e.getValue());
                    mg.put(mo);
                }
                o.put("mg", mg);
                wps.put(o);
            }
            root.put("water", wps);
            JSONArray st = new JSONArray();
            for (String key : new String[]{"coco_on", "coco_ca", "coco_mg"}) {
                String v = db.getSetting(key);
                if (v != null) {
                    JSONObject o = new JSONObject();
                    o.put("key", key); o.put("val", v);
                    st.put(o);
                }
            }
            root.put("settings", st);
            JSONArray jr = new JSONArray();
            for (Db.JournalEntry e : db.journal()) {
                JSONObject o = new JSONObject();
                o.put("ts", e.ts); o.put("ec", e.ec); o.put("ph", e.ph);
                if (e.note != null && !e.note.isEmpty()) o.put("note", e.note);
                jr.put(o);
            }
            root.put("journal", jr);
            return root;
        } catch (Exception ex) {
            throw new RuntimeException(ex);
        }
    }

    private void exportDb() {
        android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(android.content.Intent.CATEGORY_OPENABLE);
        i.setType("application/json");
        i.putExtra(android.content.Intent.EXTRA_TITLE, "npk_backup.json");
        startActivityForResult(i, REQ_EXPORT);
    }

    private void importDb() {
        android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(android.content.Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        startActivityForResult(i, REQ_IMPORT);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, android.content.Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_LABEL_CAM) { // data обычно null при EXTRA_OUTPUT
            if (resultCode != RESULT_OK || pendingShotUri == null) {
                cleanupShot();
                return;
            }
            Bitmap bmp = decodeScaled(pendingShotUri);
            cleanupShot();
            if (bmp != null) runOcr(bmp);
            return;
        }
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        android.net.Uri uri = data.getData();
        try {
            if (requestCode == REQ_EXPORT) {
                String json = dbToJson().toString(2);
                java.io.OutputStream os = getContentResolver().openOutputStream(uri);
                os.write(json.getBytes(StandardCharsets.UTF_8));
                os.close();
                toast("База экспортирована");
            } else if (requestCode == REQ_WEGA) {
                String text = readText(uri);
                if (text != null) {
                    String name = queryFileName(uri);
                    applyWega(text, name);
                }
            } else if (requestCode == REQ_RECIPE_IMP) {
                String text = readText(uri);
                if (text != null) recipeFromJson(text);
            } else if (requestCode == REQ_RECIPE_EXP) {
                java.io.OutputStream os = getContentResolver().openOutputStream(uri);
                os.write(recipeToJson().getBytes(StandardCharsets.UTF_8));
                os.close();
                toast("Рецепт экспортирован");
            } else if (requestCode == REQ_LABEL_GAL) {
                Bitmap bmp = decodeScaled(uri);
                if (bmp != null) runOcr(bmp);
            } else if (requestCode == REQ_IMPORT) {
                java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                java.io.InputStream is = getContentResolver().openInputStream(uri);
                byte[] buf = new byte[8192];
                int n;
                while ((n = is.read(buf)) > 0) bo.write(buf, 0, n);
                is.close();
                restoreFromJson(new JSONObject(new String(bo.toByteArray(), StandardCharsets.UTF_8)));
                toast("База восстановлена");
                renderElements();
                renderFerts();
                renderCultures();
                renderWaterProfiles();
                renderSolution();
                reloadModel();
            }
        } catch (Exception ex) {
            new AlertDialog.Builder(this)
                    .setTitle("Ошибка")
                    .setMessage(String.valueOf(ex))
                    .setPositiveButton(R.string.ok, null).show();
        }
    }

    private String readText(android.net.Uri uri) {
        try {
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            java.io.InputStream is = getContentResolver().openInputStream(uri);
            byte[] buf = new byte[8192];
            int n;
            while ((n = is.read(buf)) > 0) bo.write(buf, 0, n);
            is.close();
            return new String(bo.toByteArray(), StandardCharsets.UTF_8);
        } catch (Exception ex) {
            toast("Не удалось прочитать файл: " + ex.getMessage());
            return null;
        }
    }

    private String queryFileName(android.net.Uri uri) {
        android.database.Cursor c = getContentResolver().query(uri, null, null, null, null);
        String name = null;
        if (c != null) {
            try {
                int col = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME);
                if (c.moveToFirst() && col >= 0) name = c.getString(col);
            } finally {
                c.close();
            }
        }
        return name;
    }

    private void restoreFromJson(JSONObject root) throws org.json.JSONException {
        SQLiteDatabase d = db.getWritableDatabase();
        d.beginTransaction();
        try {
            for (String t : new String[]{"elements", "kof", "kult", "konc", "ferts", "comp",
                    "solutions", "solitems", "water_profiles", "water_mg", "settings", "journal"}) {
                d.delete(t, null, null);
            }
            JSONArray a = root.getJSONArray("elements");
            for (int i = 0; i < a.length(); i++) {
                JSONObject e = a.getJSONObject(i);
                ContentValues v = new ContentValues();
                v.put("id", e.getInt("id"));
                v.put("name", e.getString("name"));
                v.put("fullname", e.optString("fullname", ""));
                v.put("oxide", e.optBoolean("oxide") ? 1 : 0);
                if (e.has("id_kof") && !e.isNull("id_kof")) v.put("id_kof", e.getInt("id_kof"));
                d.insert("elements", null, v);
            }
            a = root.getJSONArray("kof");
            for (int i = 0; i < a.length(); i++) {
                JSONObject e = a.getJSONObject(i);
                ContentValues v = new ContentValues();
                v.put("id", e.getInt("id"));
                v.put("factor", e.getDouble("factor"));
                v.put("target_id", e.getInt("target_id"));
                v.put("name", e.optString("name", ""));
                d.insert("kof", null, v);
            }
            a = root.getJSONArray("kult");
            for (int i = 0; i < a.length(); i++) {
                JSONObject e = a.getJSONObject(i);
                ContentValues v = new ContentValues();
                v.put("id", e.getInt("id"));
                v.put("name", e.getString("name"));
                v.put("ph", e.optString("ph", ""));
                d.insert("kult", null, v);
            }
            a = root.getJSONArray("konc");
            for (int i = 0; i < a.length(); i++) {
                JSONObject e = a.getJSONObject(i);
                ContentValues v = new ContentValues();
                v.put("kult", e.getInt("kult"));
                v.put("el", e.getInt("el"));
                v.put("vega", e.getDouble("vega"));
                v.put("cvet", e.getDouble("cvet"));
                d.insert("konc", null, v);
            }
            a = root.getJSONArray("ferts");
            for (int i = 0; i < a.length(); i++) {
                JSONObject e = a.getJSONObject(i);
                ContentValues v = new ContentValues();
                v.put("id", e.getInt("id"));
                v.put("name", e.getString("name"));
                v.put("price", e.optDouble("price", 0));
                d.insert("ferts", null, v);
                JSONArray cs = e.optJSONArray("comp");
                if (cs != null) {
                    for (int j = 0; j < cs.length(); j++) {
                        JSONObject co = cs.getJSONObject(j);
                        ContentValues cv = new ContentValues();
                        cv.put("fert", e.getInt("id"));
                        cv.put("el", co.getInt("el"));
                        cv.put("percent", co.getDouble("percent"));
                        d.insert("comp", null, cv);
                    }
                }
            }
            a = root.getJSONArray("solutions");
            for (int i = 0; i < a.length(); i++) {
                JSONObject e = a.getJSONObject(i);
                ContentValues v = new ContentValues();
                v.put("id", e.getInt("id"));
                v.put("name", e.getString("name"));
                long sid = d.insert("solutions", null, v);
                JSONArray its = e.optJSONArray("items");
                if (its != null) {
                    for (int j = 0; j < its.length(); j++) {
                        JSONObject io = its.getJSONObject(j);
                        ContentValues sv = new ContentValues();
                        sv.put("sol", sid);
                        sv.put("fert", io.getInt("fert"));
                        sv.put("kol", io.getDouble("kol"));
                        d.insert("solitems", null, sv);
                    }
                }
            }
            a = root.optJSONArray("water");
            if (a != null) {
                for (int i = 0; i < a.length(); i++) {
                    JSONObject e = a.getJSONObject(i);
                    ContentValues v = new ContentValues();
                    v.put("id", e.getInt("id"));
                    v.put("name", e.getString("name"));
                    d.insert("water_profiles", null, v);
                    JSONArray mg = e.optJSONArray("mg");
                    if (mg != null) {
                        for (int j = 0; j < mg.length(); j++) {
                            JSONObject mo = mg.getJSONObject(j);
                            ContentValues mv = new ContentValues();
                            mv.put("profile", e.getInt("id"));
                            mv.put("el", mo.getInt("el"));
                            mv.put("mg", mo.getDouble("mg"));
                            d.insert("water_mg", null, mv);
                        }
                    }
                }
            }
            JSONArray st = root.optJSONArray("settings");
            if (st != null) {
                for (int i = 0; i < st.length(); i++) {
                    JSONObject e = st.getJSONObject(i);
                    ContentValues v = new ContentValues();
                    v.put("key", e.getString("key"));
                    v.put("val", e.getString("val"));
                    d.insertWithOnConflict("settings", null, v, SQLiteDatabase.CONFLICT_REPLACE);
                }
            }
            JSONArray jr = root.optJSONArray("journal");
            if (jr != null) {
                for (int i = 0; i < jr.length(); i++) {
                    JSONObject e = jr.getJSONObject(i);
                    ContentValues v = new ContentValues();
                    v.put("ts", e.getLong("ts"));
                    v.put("ec", e.optDouble("ec", 0));
                    v.put("ph", e.optDouble("ph", 0));
                    v.put("note", e.optString("note", ""));
                    d.insert("journal", null, v);
                }
            }
            d.setTransactionSuccessful();
        } finally {
            d.endTransaction();
        }
    }

    private void renderCultures() {
        ArrayList<String> names = new ArrayList<String>();
        for (Db.Kult k : db.cultures()) names.add(k.name);
        Spinner spinCulture = findViewById(R.id.spinCulture);
        int selPos = -1;
        for (int i = 0; i < db.cultures().size(); i++)
            if (db.cultures().get(i).id == cultureId) selPos = i;
        ArrayAdapter<String> a = new ArrayAdapter<String>(this, android.R.layout.simple_spinner_dropdown_item, names);
        spinCulture.setAdapter(a);
        if (selPos >= 0) spinCulture.setSelection(selPos);
        Spinner spinCulture2 = findViewById(R.id.spinCulture2);
        spinCulture2.setAdapter(new ArrayAdapter<String>(this, android.R.layout.simple_spinner_dropdown_item, names));
        if (selPos >= 0) spinCulture2.setSelection(selPos);
    }

    private void renderSolution() {
        listSolution.setAdapter(new BaseAdapter() {
            @Override public int getCount() { return solution.size(); }
            @Override public Object getItem(int pos) { return solution.get(pos); }
            @Override public long getItemId(int pos) { return pos; }
            @Override public View getView(int pos, View conv, ViewGroup parent) {
                View v = conv;
                if (v == null) v = getLayoutInflater().inflate(R.layout.item_sol, parent, false);
                Db.SolItem it = solution.get(pos);
                Db.Fert f = db.fert(it.fertId);
                ((TextView) v.findViewById(R.id.txtName)).setText(f == null ? "?" : f.name);
                ((TextView) v.findViewById(R.id.txtValue)).setText(fmt(it.kol) + " г/л");
                v.findViewById(R.id.btnDel).setOnClickListener(vv -> {
                    solution.remove(pos);
                    renderSolution();
                    recalc();
                });
                return v;
            }
        });
    }

    private void recalc() {
        reloadModel();
        ArrayList<Calc.Dose> doses = new ArrayList<Calc.Dose>();
        for (Db.SolItem it : solution) doses.add(new Calc.Dose(it.fertId, it.kol));
        Calc.Result res = Calc.calculate(model, doses, cultureId, phase);
        applyCoco(res);
        lastCalc = res;
        renderResults(res);
        updateWidgetSnapshot(res);
    }

    private void renderResults(final Calc.Result res) {
        TextView lblTotal = findViewById(R.id.lblTotal);
        double vol = parse(((EditText) findViewById(R.id.edVolume)).getText().toString());
        StringBuilder sb = new StringBuilder("Всего: ");
        sb.append(fmt(res.totalMg)).append(" мг/л");
        if (vol > 0) sb.append("  (на ").append(fmt(vol)).append(" л: ").append(fmt(res.totalMg * vol)).append(" мг)");
        sb.append("\nEC ").append(String.format(Locale.US, "%.2f", res.ec))
          .append(" мСм/см   PPM500 ").append(String.format(Locale.US, "%.0f", res.ppm500))
          .append("   PPM700 ").append(String.format(Locale.US, "%.0f", res.ppm700));
        if (useWater) sb.append("   (с водой)");
        lblTotal.setText(sb.toString());
        listResult.setAdapter(new BaseAdapter() {
            @Override public int getCount() { return res.rows.size(); }
            @Override public Object getItem(int pos) { return res.rows.get(pos); }
            @Override public long getItemId(int pos) { return pos; }
            @Override public View getView(int pos, View conv, ViewGroup parent) {
                View v = conv;
                if (v == null) v = getLayoutInflater().inflate(R.layout.item_two, parent, false);
                Calc.Row r = res.rows.get(pos);
                TextView name = v.findViewById(R.id.txtName);
                TextView val = v.findViewById(R.id.txtValue);
                String nm = r.name;
                if (r.waterMg > 0 && r.fertMg > 0) nm += " (из воды " + fmt(r.waterMg) + ")";
                else if (r.waterMg > 0 && r.fertMg <= 0) nm += " (только вода)";
                name.setText(nm);
                String t = r.target > 0
                        ? "  (норма " + fmt(r.target) + (r.delta() >= 0 ? ", +" : ", −") + fmt(Math.abs(r.delta())) + ")"
                        : "";
                val.setText(fmt(r.mg) + t);
                switch (r.colorKind) {
                    case 1: v.setBackgroundColor(0x33FFB300); break; // дефицит
                    case 2: v.setBackgroundColor(0x3364DD17); break; // норма
                    case 3: v.setBackgroundColor(0x33E53935); break; // перебор
                    case 4: v.setBackgroundColor(0x334285F4); break; // вне программы
                    default: v.setBackgroundColor(Color.TRANSPARENT);
                }
                return v;
            }
        });
        listResult.setOnItemClickListener((p, v, pos, id) -> {
            if (pos < 0 || pos >= res.rows.size()) return;
            suggestDialog(res.rows.get(pos));
        });
    }

    /** Этап 1.4: чем добрать дефицит элемента. */
    private void suggestDialog(Calc.Row row) {
        if (row.target <= 0 || row.delta() >= 0) {
            toast(row.delta() >= 0 && row.target > 0 ? "Элемент «" + row.name + "» в норме или с избытком" : "Норма не задана");
            return;
        }
        double deficit = -row.delta();
        ArrayList<Calc.Suggestion> sugg = Calc.suggestForDeficit(model, row.elId, deficit);
        if (sugg.isEmpty()) { toast("Нет удобрений с элементом " + row.name); return; }
        StringBuilder sb = new StringBuilder("Дефицит «" + row.name + "»: " + fmt(deficit) + " мг/л\n\nЧем добрать (г/л):");
        int n = Math.min(6, sugg.size());
        for (int i = 0; i < n; i++) {
            Calc.Suggestion s = sugg.get(i);
            sb.append("\n• ").append(s.name).append(" — ").append(fmt(s.grams)).append(" г/л");
        }
        new AlertDialog.Builder(this)
                .setTitle("До нормы по " + row.name)
                .setMessage(sb.toString())
                .setPositiveButton(R.string.ok, null)
                .show();
    }

    private void loadDialog() {
        final ArrayList<Db.Sol> sols = db.solutions();
        if (sols.isEmpty()) { toast("Нет сохранённых растворов"); return; }
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (8 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad, pad, pad);
        TextView hint = new TextView(this);
        hint.setText("Нажмите — загрузить. Долгое нажатие — удалить.");
        hint.setTextSize(12f);
        box.addView(hint);
        final ListView lv = new ListView(this);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, (int) (300 * getResources().getDisplayMetrics().density));
        lv.setLayoutParams(lp);
        box.addView(lv);
        final ArrayAdapter<String> adapter = new ArrayAdapter<String>(this, android.R.layout.simple_list_item_1);
        for (Db.Sol s : sols) adapter.add(s.name);
        lv.setAdapter(adapter);
        final AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle("Мои растворы")
                .setView(box)
                .setNegativeButton(R.string.cancel, null)
                .create();
        lv.setOnItemClickListener((p, v, pos, id) -> {
            solution.clear();
            solution.addAll(db.solutionItems(sols.get(pos).id));
            renderSolution();
            recalc();
            dlg.dismiss();
            toast("Загружено: " + sols.get(pos).name);
        });
        lv.setOnItemLongClickListener((p, v, pos, id) -> {
            confirm("Удалить раствор «" + sols.get(pos).name + "»?", () -> {
                db.deleteSolution(sols.get(pos).id);
                adapter.remove(adapter.getItem(pos));
                adapter.notifyDataSetChanged();
            });
            return true;
        });
        dlg.show();
    }
}
