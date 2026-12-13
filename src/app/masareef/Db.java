package app.masareef;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** On-device SQLite store. Nothing here ever leaves the phone (the app has no internet permission). */
public class Db extends SQLiteOpenHelper {

    // name, kind (spend / income / ignore), colour
    static final String[][] CATEGORIES = {
            {"Groceries", "spend", "#2E7D32"},
            {"Restaurants & cafes", "spend", "#EF6C00"},
            {"Fuel & car", "spend", "#5D4037"},
            {"Household goods", "spend", "#00838F"},
            {"Shopping", "spend", "#AD1457"},
            {"Health & pharmacy", "spend", "#C62828"},
            {"Laundry, salon & tailoring", "spend", "#6A1B9A"},
            {"Sports & fitness", "spend", "#1565C0"},
            {"Education & books", "spend", "#283593"},
            {"School fees", "spend", "#3949AB"},
            {"Travel", "spend", "#0277BD"},
            {"Delivery & shipping", "spend", "#6D4C41"},
            {"Subscriptions & software", "spend", "#4527A0"},
            {"Utilities & telecom", "spend", "#F9A825"},
            {"Government & fees", "spend", "#455A64"},
            {"Bills (other)", "spend", "#78909C"},
            {"Trading deposits", "spend", "#00695C"},
            {"Loan payment", "spend", "#B71C1C"},
            {"Family transfers", "spend", "#D81B60"},
            {"Housemaid salary", "spend", "#8E24AA"},
            {"Transfers out", "spend", "#546E7A"},
            {"Cash withdrawals", "spend", "#827717"},
            {"Other shops", "spend", "#9E9E9E"},
            {"Salary", "income", "#1B5E20"},
            {"Incoming transfers", "income", "#33691E"},
            {"Refunds & cashback", "income", "#558B2F"},
            {"Credit card payment", "ignore", "#BDBDBD"},
            {"Not an expense", "ignore", "#BDBDBD"},
    };

    private final Context ctx;

    public Db(Context c) {
        super(c, "masareef.db", null, 2);
        ctx = c.getApplicationContext();
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE tx (_id INTEGER PRIMARY KEY AUTOINCREMENT, sms_id INTEGER UNIQUE, ts INTEGER, sender TEXT,"
                + " body TEXT, type TEXT, category TEXT, merchant TEXT, card TEXT, currency TEXT, amount REAL, rate REAL,"
                + " sar REAL, fee REAL, total REAL, note TEXT DEFAULT '', manual INTEGER DEFAULT 0, alias TEXT DEFAULT '')");
        db.execSQL("CREATE INDEX tx_ts ON tx(ts)");
        db.execSQL("CREATE TABLE categories (name TEXT PRIMARY KEY, kind TEXT, color TEXT, sort INTEGER)");
        db.execSQL("CREATE TABLE rules (_id INTEGER PRIMARY KEY AUTOINCREMENT, pattern TEXT UNIQUE, category TEXT, user INTEGER, name TEXT DEFAULT '')");
        db.execSQL("CREATE TABLE settings (k TEXT PRIMARY KEY, v TEXT)");
        for (int i = 0; i < CATEGORIES.length; i++) {
            ContentValues v = new ContentValues();
            v.put("name", CATEGORIES[i][0]);
            v.put("kind", CATEGORIES[i][1]);
            v.put("color", CATEGORIES[i][2]);
            v.put("sort", i);
            db.insert("categories", null, v);
        }
        try {
            BufferedReader r = new BufferedReader(new InputStreamReader(ctx.getAssets().open("seed_rules.tsv"), "UTF-8"));
            String line;
            while ((line = r.readLine()) != null) {
                String[] p = line.split("\t");
                if (p.length < 2) continue;
                ContentValues v = new ContentValues();
                v.put("pattern", p[0]);
                v.put("category", p[1]);
                v.put("name", p.length > 2 ? p[2] : "");
                v.put("user", 0);
                db.insertWithOnConflict("rules", null, v, SQLiteDatabase.CONFLICT_IGNORE);
            }
            r.close();
        } catch (Exception ignored) {
        }
        ContentValues s = new ContentValues();
        s.put("k", "senders");
        s.put("v", "BSF");
        db.insert("settings", null, s);
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int o, int n) {
        if (o < 2) {
            // v2: rules can rename a shop (display name), transactions keep that name in "alias"
            db.execSQL("ALTER TABLE rules ADD COLUMN name TEXT DEFAULT ''");
            db.execSQL("ALTER TABLE tx ADD COLUMN alias TEXT DEFAULT ''");
            String[][] aliases = {{"TAFANI AL SHARQ", "RATIO Speciality Coffee"}, {"FOODICS", "RATIO Speciality Coffee"}};
            for (String[] a : aliases) {
                ContentValues v = new ContentValues();
                v.put("pattern", a[0]);
                v.put("category", "Restaurants & cafes");
                v.put("name", a[1]);
                v.put("user", 1);
                db.insertWithOnConflict("rules", null, v, SQLiteDatabase.CONFLICT_REPLACE);
                db.execSQL("UPDATE tx SET alias=?, category='Restaurants & cafes' WHERE upper(merchant) LIKE ?",
                        new Object[]{a[1], "%" + a[0] + "%"});
            }
        }
    }

    public String getSetting(String k, String def) {
        Cursor c = getReadableDatabase().rawQuery("SELECT v FROM settings WHERE k=?", new String[]{k});
        try {
            return c.moveToFirst() ? c.getString(0) : def;
        } finally {
            c.close();
        }
    }

    public void setSetting(String k, String v) {
        ContentValues cv = new ContentValues();
        cv.put("k", k);
        cv.put("v", v);
        getWritableDatabase().insertWithOnConflict("settings", null, cv, SQLiteDatabase.CONFLICT_REPLACE);
    }

    static class Rule {
        String pattern, category, name;
        boolean user;
    }

    public List<Rule> rules() {
        List<Rule> out = new ArrayList<Rule>();
        // user rules first, then longest pattern first so specific names win over generic words
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT pattern, category, user, name FROM rules ORDER BY user DESC, length(pattern) DESC", null);
        while (c.moveToNext()) {
            Rule r = new Rule();
            r.pattern = c.getString(0);
            r.category = c.getString(1);
            r.user = c.getInt(2) == 1;
            r.name = c.isNull(3) ? "" : c.getString(3);
            out.add(r);
        }
        c.close();
        return out;
    }

    static boolean matches(String merchantUpper, String pattern) {
        if (pattern.length() <= 4) {
            // short keys such as STC or KFC must be a whole word
            return (" " + merchantUpper.replaceAll("[^\\p{L}\\p{N}]+", " ") + " ").contains(" " + pattern + " ");
        }
        return merchantUpper.contains(pattern);
    }

    public static String defaultCategory(SmsParser.Parsed p) {
        String t = p.type;
        if (t.equals("card_payment")) return "Credit card payment";
        if (t.equals("refund")) return "Refunds & cashback";
        if (t.equals("salary")) return "Salary";
        if (t.equals("income")) return "Incoming transfers";
        if (t.equals("cash")) return "Cash withdrawals";
        if (t.equals("transfer_out")) return "Transfers out";
        if (t.equals("bill")) return "Bills (other)";
        if (!p.currency.equals("SAR") && !p.currency.equals("USD")) return "Travel";
        return "Other shops";
    }

    /** Display name for a shop, from the first matching rule that renames it ("" = keep the SMS name). */
    public static String aliasFor(List<Rule> rules, String merchant) {
        String mu = merchant == null ? "" : merchant.toUpperCase(Locale.US);
        if (mu.length() == 0) return "";
        for (Rule r : rules) if (r.name != null && r.name.length() > 0 && matches(mu, r.pattern)) return r.name;
        return "";
    }

    public static String categorize(List<Rule> rules, SmsParser.Parsed p) {
        String def = defaultCategory(p);
        // income, refunds and card repayments keep their type-based category
        if (def.equals("Credit card payment") || def.equals("Salary") || def.equals("Refunds & cashback")
                || def.equals("Incoming transfers")) return def;
        String mu = p.merchant.toUpperCase(Locale.US);
        if (mu.length() > 0) {
            for (Rule r : rules) if (matches(mu, r.pattern)) return r.category;
        }
        return def;
    }
}
