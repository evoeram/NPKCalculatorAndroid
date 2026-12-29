package ru.npk.calc;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;

/** База данных: портирована из base.mdb (Access) оригинальной программы. */
public class Db extends SQLiteOpenHelper {

    public static class El {
        public int id;
        public String name;
        public String fullname;
        public boolean oxide;
        public int idKof; // -1 если нет
        public El(int id, String name, String fullname, boolean oxide, int idKof) {
            this.id = id; this.name = name; this.fullname = fullname;
            this.oxide = oxide; this.idKof = idKof;
        }
    }

    public static class Kof {
        public int id;
        public double factor;
        public int targetId;
        public String name;
        public Kof(int id, double factor, int targetId, String name) {
            this.id = id; this.factor = factor; this.targetId = targetId; this.name = name;
        }
    }

    public static class Fert {
        public int id;
        public String name;
        public double price; // ₽/кг, 0 = не задана
        public Fert(int id, String name) { this.id = id; this.name = name; }
        @Override public String toString() { return name; }
    }

    public static class Comp {
        public int fertId;
        public int elId;
        public double percent;
        public Comp(int fertId, int elId, double percent) {
            this.fertId = fertId; this.elId = elId; this.percent = percent;
        }
    }

    public static class Kult {
        public int id;
        public String name;
        public String ph;
        public Kult(int id, String name, String ph) { this.id = id; this.name = name; this.ph = ph; }
    }

    public static class Sol {
        public int id;
        public String name;
        public Sol(int id, String name) { this.id = id; this.name = name; }
    }

    public static class SolItem {
        public int fertId;
        public double kol;
        public SolItem(int fertId, double kol) { this.fertId = fertId; this.kol = kol; }
    }

    private static final String DB_NAME = "npk.db";
    private static final int DB_VERSION = 5;
    private static Db instance;

    public static synchronized Db get(Context ctx) {
        if (instance == null) instance = new Db(ctx.getApplicationContext());
        return instance;
    }

    private Db(Context ctx) { super(ctx, DB_NAME, null, DB_VERSION); this.ctx = ctx; }

    @Override
    public void onCreate(SQLiteDatabase d) {
        createTables(d);
        importSeed(d);
    }

    private static void createTables(SQLiteDatabase d) {
        d.execSQL("CREATE TABLE IF NOT EXISTS elements(id INTEGER PRIMARY KEY, name TEXT, fullname TEXT, oxide INTEGER, id_kof INTEGER)");
        d.execSQL("CREATE TABLE IF NOT EXISTS kof(id INTEGER PRIMARY KEY, factor REAL, target_id INTEGER, name TEXT)");
        d.execSQL("CREATE TABLE IF NOT EXISTS kult(id INTEGER PRIMARY KEY, name TEXT, ph TEXT)");
        d.execSQL("CREATE TABLE IF NOT EXISTS konc(kult INTEGER, el INTEGER, vega REAL, cvet REAL)");
        d.execSQL("CREATE TABLE IF NOT EXISTS ferts(id INTEGER PRIMARY KEY, name TEXT, price REAL DEFAULT 0)");
        d.execSQL("CREATE TABLE IF NOT EXISTS comp(id INTEGER PRIMARY KEY AUTOINCREMENT, fert INTEGER, el INTEGER, percent REAL)");
        d.execSQL("CREATE TABLE IF NOT EXISTS solutions(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT)");
        d.execSQL("CREATE TABLE IF NOT EXISTS solitems(id INTEGER PRIMARY KEY AUTOINCREMENT, sol INTEGER, fert INTEGER, kol REAL)");
        d.execSQL("CREATE TABLE IF NOT EXISTS water_profiles(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT)");
        d.execSQL("CREATE TABLE IF NOT EXISTS water_mg(id INTEGER PRIMARY KEY AUTOINCREMENT, profile INTEGER, el INTEGER, mg REAL)");
        d.execSQL("CREATE TABLE IF NOT EXISTS settings(key TEXT PRIMARY KEY, val TEXT)");
        d.execSQL("CREATE TABLE IF NOT EXISTS journal(id INTEGER PRIMARY KEY AUTOINCREMENT, ts INTEGER, ec REAL, ph REAL, note TEXT)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase d, int o, int n) {
        if (o < 2) createTables(d); // v2: water_profiles, water_mg
        if (o < 3) { // v3: цена удобрений, ₽/кг
            try {
                d.execSQL("ALTER TABLE ferts ADD COLUMN price REAL DEFAULT 0");
            } catch (Exception ignored) { } // колонка уже есть
        }
        if (o < 4) { // v4: настройки (кокос и пр.)
            d.execSQL("CREATE TABLE IF NOT EXISTS settings(key TEXT PRIMARY KEY, val TEXT)");
        }
        if (o < 5) { // v5: дневник замеров EC/pH
            d.execSQL("CREATE TABLE IF NOT EXISTS journal(id INTEGER PRIMARY KEY AUTOINCREMENT, ts INTEGER, ec REAL, ph REAL, note TEXT)");
        }
    }

    // ---- settings (этап 3.5) ----

    public String getSetting(String key) {
        Cursor c = getReadableDatabase().rawQuery("SELECT val FROM settings WHERE key=?",
                new String[]{key});
        String v = null;
        if (c.moveToFirst()) v = c.getString(0);
        c.close();
        return v;
    }

    public void putSetting(String key, String val) {
        ContentValues v = new ContentValues();
        v.put("key", key);
        v.put("val", val);
        getWritableDatabase().insertWithOnConflict("settings", null, v, SQLiteDatabase.CONFLICT_REPLACE);
    }

    private void importSeed(SQLiteDatabase d) {        try {
            InputStream in = null;
            try {
                in = ctx.getAssets().open("seed.json");
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                JSONObject root = new JSONObject(new String(bo.toByteArray(), StandardCharsets.UTF_8));

                JSONArray a = root.getJSONArray("elements");
                for (int i = 0; i < a.length(); i++) {
                    JSONObject e = a.getJSONObject(i);
                    ContentValues v = new ContentValues();
                    v.put("id", e.getInt("id"));
                    v.put("name", e.getString("name"));
                    v.put("fullname", e.optString("fullname", ""));
                    v.put("oxide", e.optInt("oxide", 0));
                    if (e.has("id_kof") && !e.isNull("id_kof")) v.put("id_kof", e.getInt("id_kof"));
                    else v.put("id_kof", (Integer) null);
                    d.insert("elements", null, v);
                }
                a = root.getJSONArray("kof");
                for (int i = 0; i < a.length(); i++) {
                    JSONObject e = a.getJSONObject(i);
                    if (e.isNull("id") || e.isNull("target_id")) continue;
                    ContentValues v = new ContentValues();
                    v.put("id", e.getInt("id"));
                    v.put("factor", e.getDouble("factor"));
                    v.put("target_id", e.getInt("target_id"));
                    v.put("name", e.getString("name"));
                    d.insert("kof", null, v);
                }
                a = root.getJSONArray("cultures");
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
                    if (e.isNull("kult") || e.isNull("el")) continue;
                    ContentValues v = new ContentValues();
                    v.put("kult", e.getInt("kult"));
                    v.put("el", e.getInt("el"));
                    v.put("vega", e.getDouble("vega"));
                    v.put("cvet", e.getDouble("cvet"));
                    d.insert("konc", null, v);
                }
                a = root.getJSONArray("fertilizers");
                for (int i = 0; i < a.length(); i++) {
                    JSONObject e = a.getJSONObject(i);
                    ContentValues v = new ContentValues();
                    v.put("id", e.getInt("id"));
                    v.put("name", e.getString("name"));
                    d.insert("ferts", null, v);
                }
                a = root.getJSONArray("composition");
                d.beginTransaction();
                for (int i = 0; i < a.length(); i++) {
                    JSONObject e = a.getJSONObject(i);
                    if (e.isNull("fert") || e.isNull("el")) continue;
                    ContentValues v = new ContentValues();
                    v.put("fert", e.getInt("fert"));
                    v.put("el", e.getInt("el"));
                    if (!e.isNull("percent")) v.put("percent", e.getDouble("percent"));
                    d.insert("comp", null, v);
                }
                d.setTransactionSuccessful();
                d.endTransaction();

                a = root.getJSONArray("solutions");
                for (int i = 0; i < a.length(); i++) {
                    JSONObject e = a.getJSONObject(i);
                    if (e.isNull("id")) continue;
                    ContentValues v = new ContentValues();
                    v.put("id", e.getInt("id"));
                    v.put("name", e.getString("name"));
                    long sid = d.insert("solutions", null, v);
                    JSONArray it = e.optJSONArray("items");
                    if (it == null) continue;
                    for (int j = 0; j < it.length(); j++) {
                        JSONObject s = it.getJSONObject(j);
                        if (s.isNull("fert")) continue;
                        ContentValues sv = new ContentValues();
                        sv.put("sol", sid);
                        sv.put("fert", s.getInt("fert"));
                        sv.put("kol", s.getDouble("kol"));
                        d.insert("solitems", null, sv);
                    }
                }
            } finally {
                if (in != null) in.close();
            }
        } catch (Exception ex) {
            throw new RuntimeException("seed import failed", ex);
        }
    }

    private final android.content.Context ctx;

    // ---- elements ----
    public ArrayList<El> elements() {
        ArrayList<El> r = new ArrayList<El>();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT id,name,fullname,oxide,id_kof FROM elements ORDER BY id", null);
        while (c.moveToNext()) {
            int idk = c.isNull(4) ? -1 : c.getInt(4);
            r.add(new El(c.getInt(0), c.getString(1), c.getString(2), c.getInt(3) != 0, idk));
        }
        c.close();
        return r;
    }

    public El element(int id) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT id,name,fullname,oxide,id_kof FROM elements WHERE id=?", new String[]{String.valueOf(id)});
        El e = null;
        if (c.moveToFirst()) {
            int idk = c.isNull(4) ? -1 : c.getInt(4);
            e = new El(c.getInt(0), c.getString(1), c.getString(2), c.getInt(3) != 0, idk);
        }
        c.close();
        return e;
    }

    public int nextElementId() {
        Cursor c = getReadableDatabase().rawQuery("SELECT MAX(id) FROM elements", null);
        int id = 100;
        if (c.moveToFirst() && !c.isNull(0)) id = c.getInt(0) + 1;
        c.close();
        return id;
    }

    public void insertElement(El e) {
        ContentValues v = new ContentValues();
        v.put("id", e.id); v.put("name", e.name); v.put("fullname", e.fullname);
        v.put("oxide", e.oxide ? 1 : 0);
        v.put("id_kof", e.idKof > 0 ? (Integer) e.idKof : (Integer) null);
        getWritableDatabase().insert("elements", null, v);
    }

    public void updateElement(El e) {
        ContentValues v = new ContentValues();
        v.put("name", e.name); v.put("fullname", e.fullname);
        v.put("oxide", e.oxide ? 1 : 0);
        v.put("id_kof", e.idKof > 0 ? (Integer) e.idKof : (Integer) null);
        getWritableDatabase().update("elements", v, "id=?", new String[]{String.valueOf(e.id)});
    }

    public void deleteElement(int id) {
        SQLiteDatabase d = getWritableDatabase();
        d.delete("elements", "id=?", new String[]{String.valueOf(id)});
        d.delete("konc", "el=?", new String[]{String.valueOf(id)});
        d.delete("comp", "el=?", new String[]{String.valueOf(id)});
    }

    // ---- kof ----
    public ArrayList<Kof> kofs() {
        ArrayList<Kof> r = new ArrayList<Kof>();
        Cursor c = getReadableDatabase().rawQuery("SELECT id,factor,target_id,name FROM kof ORDER BY id", null);
        while (c.moveToNext()) r.add(new Kof(c.getInt(0), c.getDouble(1), c.getInt(2), c.getString(3)));
        c.close();
        return r;
    }

    public Kof kof(int id) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT factor,target_id,name FROM kof WHERE id=?", new String[]{String.valueOf(id)});
        Kof k = null;
        if (c.moveToFirst()) k = new Kof(id, c.getDouble(0), c.getInt(1), c.getString(2));
        c.close();
        return k;
    }

    public int nextKofId() {
        Cursor c = getReadableDatabase().rawQuery("SELECT MAX(id) FROM kof", null);
        int id = 100;
        if (c.moveToFirst() && !c.isNull(0)) id = c.getInt(0) + 1;
        c.close();
        return id;
    }

    public void putKof(Kof k) {
        ContentValues v = new ContentValues();
        v.put("id", k.id); v.put("factor", k.factor); v.put("target_id", k.targetId); v.put("name", k.name);
        getWritableDatabase().insertWithOnConflict("kof", null, v, SQLiteDatabase.CONFLICT_REPLACE);
    }

    // ---- cultures / targets ----
    public ArrayList<Kult> cultures() {
        ArrayList<Kult> r = new ArrayList<Kult>();
        Cursor c = getReadableDatabase().rawQuery("SELECT id,name,ph FROM kult ORDER BY id", null);
        while (c.moveToNext()) r.add(new Kult(c.getInt(0), c.getString(1), c.getString(2)));
        c.close();
        return r;
    }

    public void insertKult(String name) {
        ContentValues v = new ContentValues();
        v.put("name", name);
        getWritableDatabase().insert("kult", null, v);
    }

    /** Вставить культуру и вернуть её id (для библиотеки профилей/импорта WEGA). */
    public long insertKultGetId(String name) {
        ContentValues v = new ContentValues();
        v.put("name", name);
        return getWritableDatabase().insert("kult", null, v);
    }

    /** target: 0=vega, 1=cvet */
    public double target(int kultId, int elId, int target) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT vega,cvet FROM konc WHERE kult=? AND el=?",
                new String[]{String.valueOf(kultId), String.valueOf(elId)});
        double t = 0;
        if (c.moveToFirst()) t = target == 0 ? c.getDouble(0) : c.getDouble(1);
        c.close();
        return t;
    }

    public void putTarget(int kultId, int elId, double vega, double cvet) {
        SQLiteDatabase d = getWritableDatabase();
        ContentValues v = new ContentValues();
        v.put("kult", kultId); v.put("el", elId); v.put("vega", vega); v.put("cvet", cvet);
        int n = d.update("konc", v, "kult=? AND el=?",
                new String[]{String.valueOf(kultId), String.valueOf(elId)});
        if (n == 0) d.insert("konc", null, v);
    }

    // ---- fertilizers ----
    public ArrayList<Fert> ferts() {
        ArrayList<Fert> r = new ArrayList<Fert>();
        Cursor c = getReadableDatabase().rawQuery("SELECT id,name,price FROM ferts ORDER BY name COLLATE NOCASE", null);
        while (c.moveToNext()) {
            Fert f = new Fert(c.getInt(0), c.getString(1));
            f.price = c.isNull(2) ? 0 : c.getDouble(2);
            r.add(f);
        }
        c.close();
        return r;
    }

    public Fert fert(int id) {
        Cursor c = getReadableDatabase().rawQuery("SELECT name,price FROM ferts WHERE id=?", new String[]{String.valueOf(id)});
        Fert f = null;
        if (c.moveToFirst()) {
            f = new Fert(id, c.getString(0));
            f.price = c.isNull(1) ? 0 : c.getDouble(1);
        }
        c.close();
        return f;
    }

    public int insertFert(String name, double price) {
        ContentValues v = new ContentValues();
        v.put("name", name);
        v.put("price", price);
        return (int) getWritableDatabase().insert("ferts", null, v);
    }

    public void updateFert(int id, String name, double price) {
        ContentValues v = new ContentValues();
        v.put("name", name);
        v.put("price", price);
        getWritableDatabase().update("ferts", v, "id=?", new String[]{String.valueOf(id)});
    }

    public void deleteFert(int id) {
        SQLiteDatabase d = getWritableDatabase();
        d.delete("ferts", "id=?", new String[]{String.valueOf(id)});
        d.delete("comp", "fert=?", new String[]{String.valueOf(id)});
    }

    public ArrayList<Comp> composition(int fertId) {
        ArrayList<Comp> r = new ArrayList<Comp>();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT fert,el,percent FROM comp WHERE fert=? ORDER BY id",
                new String[]{String.valueOf(fertId)});
        while (c.moveToNext()) r.add(new Comp(c.getInt(0), c.getInt(1), c.getDouble(2)));
        c.close();
        return r;
    }

    public void putComp(int fertId, int elId, double percent) {
        SQLiteDatabase d = getWritableDatabase();
        ContentValues v = new ContentValues();
        v.put("fert", fertId); v.put("el", elId); v.put("percent", percent);
        d.insertWithOnConflict("comp", null, v, SQLiteDatabase.CONFLICT_REPLACE);
    }

    public void deleteComp(int fertId, int elId) {
        getWritableDatabase().delete("comp", "fert=? AND el=?",
                new String[]{String.valueOf(fertId), String.valueOf(elId)});
    }

    // ---- saved solutions ----
    public ArrayList<Sol> solutions() {
        ArrayList<Sol> r = new ArrayList<Sol>();
        Cursor c = getReadableDatabase().rawQuery("SELECT id,name FROM solutions ORDER BY id", null);
        while (c.moveToNext()) r.add(new Sol(c.getInt(0), c.getString(1)));
        c.close();
        return r;
    }

    public ArrayList<SolItem> solutionItems(int solId) {
        ArrayList<SolItem> r = new ArrayList<SolItem>();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT fert,kol FROM solitems WHERE sol=?", new String[]{String.valueOf(solId)});
        while (c.moveToNext()) r.add(new SolItem(c.getInt(0), c.getDouble(1)));
        c.close();
        return r;
    }

    public long insertSolution(String name, ArrayList<SolItem> items) {
        SQLiteDatabase d = getWritableDatabase();
        ContentValues v = new ContentValues();
        v.put("name", name);
        long sid = d.insert("solutions", null, v);
        for (SolItem it : items) {
            ContentValues sv = new ContentValues();
            sv.put("sol", sid); sv.put("fert", it.fertId); sv.put("kol", it.kol);
            d.insert("solitems", null, sv);
        }
        return sid;
    }

    public void deleteSolution(int id) {
        SQLiteDatabase d = getWritableDatabase();
        d.delete("solutions", "id=?", new String[]{String.valueOf(id)});
        d.delete("solitems", "sol=?", new String[]{String.valueOf(id)});
    }

    // ================= модель для Calc (этап 0.1/0.2) =================

    /** Полный снимок данных для расчёта; waterProfileId = -1 — без воды. */
    public Calc.Model loadModel(int waterProfileId) {
        Calc.Model m = new Calc.Model();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT id,name,oxide,id_kof FROM elements", null);
        while (c.moveToNext()) {
            int idk = c.isNull(3) ? -1 : c.getInt(3);
            m.els.put(c.getInt(0), new Calc.El(c.getInt(0), c.getString(1), c.getInt(2) != 0, idk));
        }
        c.close();
        c = getReadableDatabase().rawQuery("SELECT id,factor,target_id FROM kof", null);
        while (c.moveToNext()) m.kofs.put(c.getInt(0), new Calc.Kof(c.getInt(0), c.getDouble(1), c.getInt(2)));
        c.close();
        c = getReadableDatabase().rawQuery("SELECT fert,el,percent FROM comp", null);
        while (c.moveToNext()) {
            int f = c.getInt(0);
            ArrayList<Calc.Comp> list = m.comps.get(f);
            if (list == null) { list = new ArrayList<Calc.Comp>(); m.comps.put(f, list); }
            list.add(new Calc.Comp(f, c.getInt(1), c.getDouble(2)));
        }
        c.close();
        c = getReadableDatabase().rawQuery("SELECT id,name,price FROM ferts", null);
        while (c.moveToNext()) {
            m.fertNames.put(c.getInt(0), c.getString(1));
            m.fertPrices.put(c.getInt(0), c.isNull(2) ? 0 : c.getDouble(2));
        }
        c.close();
        c = getReadableDatabase().rawQuery("SELECT kult,el,vega,cvet FROM konc", null);
        while (c.moveToNext()) {
            m.putTarget(c.getInt(0), c.getInt(1), 0, c.getDouble(2));
            m.putTarget(c.getInt(0), c.getInt(1), 1, c.getDouble(3));
        }
        c.close();
        if (waterProfileId > 0) {
            c = getReadableDatabase().rawQuery("SELECT el,mg FROM water_mg WHERE profile=?",
                    new String[]{String.valueOf(waterProfileId)});
            while (c.moveToNext()) m.water.put(c.getInt(0), c.getDouble(1));
            c.close();
        }
        return m;
    }

    // ================= профили исходной воды (этап 1.2) =================

    public static class WaterProf {
        public int id;
        public String name;
        public WaterProf(int id, String name) { this.id = id; this.name = name; }
    }

    public ArrayList<WaterProf> waterProfiles() {
        ArrayList<WaterProf> r = new ArrayList<WaterProf>();
        Cursor c = getReadableDatabase().rawQuery("SELECT id,name FROM water_profiles ORDER BY id", null);
        while (c.moveToNext()) r.add(new WaterProf(c.getInt(0), c.getString(1)));
        c.close();
        return r;
    }

    public HashMap<Integer, Double> waterMg(int profileId) {
        HashMap<Integer, Double> r = new HashMap<Integer, Double>();
        Cursor c = getReadableDatabase().rawQuery("SELECT el,mg FROM water_mg WHERE profile=?",
                new String[]{String.valueOf(profileId)});
        while (c.moveToNext()) r.put(c.getInt(0), c.getDouble(1));
        c.close();
        return r;
    }

    public long insertWaterProfile(String name, HashMap<Integer, Double> mg) {
        SQLiteDatabase d = getWritableDatabase();
        ContentValues v = new ContentValues();
        v.put("name", name);
        long pid = d.insert("water_profiles", null, v);
        saveWaterMg(d, pid, mg);
        return pid;
    }

    public void updateWaterProfile(int profileId, String name, HashMap<Integer, Double> mg) {
        SQLiteDatabase d = getWritableDatabase();
        ContentValues v = new ContentValues();
        v.put("name", name);
        d.update("water_profiles", v, "id=?", new String[]{String.valueOf(profileId)});
        d.delete("water_mg", "profile=?", new String[]{String.valueOf(profileId)});
        saveWaterMg(d, profileId, mg);
    }

    private static void saveWaterMg(SQLiteDatabase d, long profileId, HashMap<Integer, Double> mg) {
        for (HashMap.Entry<Integer, Double> e : mg.entrySet()) {
            if (e.getValue() == null || e.getValue() <= 0) continue;
            ContentValues v = new ContentValues();
            v.put("profile", profileId);
            v.put("el", e.getKey());
            v.put("mg", e.getValue());
            d.insert("water_mg", null, v);
        }
    }

    public void deleteWaterProfile(int profileId) {
        SQLiteDatabase d = getWritableDatabase();
        d.delete("water_profiles", "id=?", new String[]{String.valueOf(profileId)});
        d.delete("water_mg", "profile=?", new String[]{String.valueOf(profileId)});
    }

    /** Имя элемента по id (для поиска макро-ионов воды). */
    public String elementName(int id) {
        Db.El e = element(id);
        return e != null ? e.name : null;
    }

    // ================= дневник замеров EC/pH (этап 4.4) =================

    public static class JournalEntry {
        public final long id;
        public final long ts;      // unix time, мс
        public final double ec;
        public final double ph;
        public final String note;
        public JournalEntry(long id, long ts, double ec, double ph, String note) {
            this.id = id; this.ts = ts; this.ec = ec; this.ph = ph; this.note = note;
        }
    }

    public long addJournal(long ts, double ec, double ph, String note) {
        ContentValues v = new ContentValues();
        v.put("ts", ts);
        v.put("ec", ec);
        v.put("ph", ph);
        v.put("note", note == null ? "" : note);
        return getWritableDatabase().insert("journal", null, v);
    }

    /** Записи по возрастанию времени (для графика). */
    public ArrayList<JournalEntry> journal() {
        ArrayList<JournalEntry> r = new ArrayList<JournalEntry>();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT id,ts,ec,ph,note FROM journal ORDER BY ts", null);
        while (c.moveToNext()) {
            r.add(new JournalEntry(c.getLong(0), c.getLong(1),
                    c.getDouble(2), c.getDouble(3), c.getString(4)));
        }
        c.close();
        return r;
    }

    public void deleteJournal(long id) {
        getWritableDatabase().delete("journal", "id=?", new String[]{String.valueOf(id)});
    }
}
