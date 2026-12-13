package app.masareef;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Reads bank SMS from the phone's inbox, stores parsed transactions, and answers the UI. */
public class Repo {
    private final Db db;
    private final Context ctx;

    public Repo(Context c) {
        ctx = c.getApplicationContext();
        db = new Db(ctx);
    }

    public Db db() {
        return db;
    }

    public List<String> senders() {
        List<String> out = new ArrayList<String>();
        for (String s : db.getSetting("senders", "BSF").split(",")) {
            s = s.trim();
            if (s.length() > 0) out.add(s.toUpperCase(Locale.US));
        }
        return out;
    }

    public boolean isBankSender(String address) {
        if (address == null) return false;
        String a = address.toUpperCase(Locale.US).replace(" ", "");
        for (String s : senders()) if (a.contains(s.replace(" ", ""))) return true;
        return false;
    }

    /** Scans the SMS inbox for bank messages not seen before. Returns the newly added transactions. */
    public synchronized List<JSONObject> sync() {
        List<JSONObject> added = new ArrayList<JSONObject>();
        SQLiteDatabase w = db.getWritableDatabase();
        long maxSeen = 0;
        Cursor mc = w.rawQuery("SELECT v FROM settings WHERE k='max_sms_id'", null);
        if (mc.moveToFirst()) {
            try { maxSeen = Long.parseLong(mc.getString(0)); } catch (Exception ignored) { }
        }
        mc.close();

        List<Db.Rule> rules = db.rules();
        Cursor c;
        try {
            c = ctx.getContentResolver().query(Uri.parse("content://sms/inbox"),
                    new String[]{"_id", "address", "body", "date"}, "_id > ?", new String[]{String.valueOf(maxSeen)}, "_id ASC");
        } catch (SecurityException e) {
            return added;
        }
        if (c == null) return added;
        long newMax = maxSeen;
        w.beginTransaction();
        try {
            while (c.moveToNext()) {
                long id = c.getLong(0);
                if (id > newMax) newMax = id;
                String addr = c.getString(1);
                if (!isBankSender(addr)) continue;
                String body = c.getString(2);
                long ts = c.getLong(3);
                SmsParser.Parsed p = SmsParser.parse(body);
                if (p == null) continue;
                ContentValues v = new ContentValues();
                v.put("sms_id", id);
                v.put("ts", ts);
                v.put("sender", addr);
                v.put("body", body);
                v.put("type", p.type);
                v.put("category", Db.categorize(rules, p));
                v.put("merchant", p.merchant);
                v.put("alias", Db.aliasFor(rules, p.merchant));
                v.put("card", p.card);
                v.put("currency", p.currency);
                v.put("amount", p.amount);
                v.put("rate", p.rate);
                v.put("sar", p.sar);
                v.put("fee", p.fee);
                v.put("total", p.total);
                long row = w.insertWithOnConflict("tx", null, v, SQLiteDatabase.CONFLICT_IGNORE);
                if (row > 0) {
                    try {
                        JSONObject o = new JSONObject();
                        String al = v.getAsString("alias");
                        o.put("merchant", al != null && al.length() > 0 ? al : p.merchant);
                        o.put("total", p.total);
                        o.put("category", v.getAsString("category"));
                        o.put("type", p.type);
                        added.add(o);
                    } catch (Exception ignored) { }
                }
            }
            ContentValues s = new ContentValues();
            s.put("k", "max_sms_id");
            s.put("v", String.valueOf(newMax));
            w.insertWithOnConflict("settings", null, s, SQLiteDatabase.CONFLICT_REPLACE);
            w.setTransactionSuccessful();
        } finally {
            w.endTransaction();
            c.close();
        }
        return added;
    }

    /** Forget the scan position and parse every bank SMS again (keeps manual categories and notes). */
    public synchronized void rescanAll() {
        SQLiteDatabase w = db.getWritableDatabase();
        w.delete("tx", "manual=0 AND (note IS NULL OR note='')", null);
        db.setSetting("max_sms_id", "0");
        sync();
    }

    public String allTx() {
        JSONArray a = new JSONArray();
        Cursor c = db.getReadableDatabase().rawQuery("SELECT _id, ts, type, category, merchant, card, currency, amount, rate,"
                + " sar, fee, total, note, manual, body, sender, alias FROM tx ORDER BY ts DESC", null);
        try {
            while (c.moveToNext()) {
                JSONObject o = new JSONObject();
                o.put("id", c.getLong(0));
                o.put("ts", c.getLong(1));
                o.put("type", c.getString(2));
                o.put("cat", c.getString(3));
                o.put("m", c.getString(4));
                o.put("card", c.getString(5));
                o.put("cur", c.getString(6));
                o.put("amt", c.getDouble(7));
                o.put("rate", c.getDouble(8));
                o.put("sar", c.getDouble(9));
                o.put("fee", c.getDouble(10));
                o.put("total", c.getDouble(11));
                o.put("note", c.getString(12));
                o.put("manual", c.getInt(13));
                o.put("body", c.getString(14));
                o.put("sender", c.getString(15));
                o.put("alias", c.isNull(16) ? "" : c.getString(16));
                a.put(o);
            }
        } catch (Exception ignored) {
        } finally {
            c.close();
        }
        return a.toString();
    }

    public String categories() {
        JSONArray a = new JSONArray();
        Cursor c = db.getReadableDatabase().rawQuery("SELECT name, kind, color FROM categories ORDER BY sort", null);
        try {
            while (c.moveToNext()) {
                JSONObject o = new JSONObject();
                o.put("name", c.getString(0));
                o.put("kind", c.getString(1));
                o.put("color", c.getString(2));
                a.put(o);
            }
        } catch (Exception ignored) {
        } finally {
            c.close();
        }
        return a.toString();
    }

    public void addCategory(String name, String kind, String color) {
        ContentValues v = new ContentValues();
        v.put("name", name.trim());
        v.put("kind", kind);
        v.put("color", color);
        v.put("sort", 500);
        db.getWritableDatabase().insertWithOnConflict("categories", null, v, SQLiteDatabase.CONFLICT_IGNORE);
    }

    public String rulesJson() {
        JSONArray a = new JSONArray();
        Cursor c = db.getReadableDatabase().rawQuery("SELECT _id, pattern, category, user, name FROM rules ORDER BY user DESC, pattern", null);
        try {
            while (c.moveToNext()) {
                JSONObject o = new JSONObject();
                o.put("id", c.getLong(0));
                o.put("pattern", c.getString(1));
                o.put("cat", c.getString(2));
                o.put("user", c.getInt(3));
                o.put("name", c.isNull(4) ? "" : c.getString(4));
                a.put(o);
            }
        } catch (Exception ignored) {
        } finally {
            c.close();
        }
        return a.toString();
    }

    public void deleteRule(long id) {
        db.getWritableDatabase().delete("rules", "_id=?", new String[]{String.valueOf(id)});
        reapplyRules();
    }

    /** Set one transaction's category; optionally remember it for every transaction with the same merchant. */
    public int setCategory(long id, String cat, boolean allSameMerchant) {
        SQLiteDatabase w = db.getWritableDatabase();
        ContentValues v = new ContentValues();
        v.put("category", cat);
        v.put("manual", 1);
        w.update("tx", v, "_id=?", new String[]{String.valueOf(id)});
        if (!allSameMerchant) return 1;
        String merchant = null;
        Cursor c = w.rawQuery("SELECT merchant FROM tx WHERE _id=?", new String[]{String.valueOf(id)});
        if (c.moveToFirst()) merchant = c.getString(0);
        c.close();
        if (merchant == null || merchant.trim().isEmpty()) return 1;
        String pattern = merchant.toUpperCase(Locale.US).trim();
        upsertRule(w, pattern, cat, null);
        ContentValues u = new ContentValues();
        u.put("category", cat);
        return w.update("tx", u, "manual=0 AND upper(merchant)=?", new String[]{pattern}) + 1;
    }

    /** Insert or update a user rule; a null category or name keeps the existing value. */
    private void upsertRule(SQLiteDatabase w, String pattern, String cat, String name) {
        Cursor c = w.rawQuery("SELECT category, name FROM rules WHERE pattern=?", new String[]{pattern});
        String oldCat = null, oldName = "";
        if (c.moveToFirst()) { oldCat = c.getString(0); oldName = c.isNull(1) ? "" : c.getString(1); }
        c.close();
        ContentValues r = new ContentValues();
        r.put("pattern", pattern);
        r.put("category", cat != null ? cat : oldCat);
        r.put("name", name != null ? name : oldName);
        r.put("user", 1);
        w.insertWithOnConflict("rules", null, r, SQLiteDatabase.CONFLICT_REPLACE);
    }

    /** Rename the shop shown for one transaction, or for every transaction from the same SMS merchant name. */
    public int setAlias(long id, String name, boolean allSameMerchant) {
        SQLiteDatabase w = db.getWritableDatabase();
        name = name == null ? "" : name.trim();
        String merchant = null, cat = null;
        Cursor c = w.rawQuery("SELECT merchant, category FROM tx WHERE _id=?", new String[]{String.valueOf(id)});
        if (c.moveToFirst()) { merchant = c.getString(0); cat = c.getString(1); }
        c.close();
        if (name.equalsIgnoreCase(merchant == null ? "" : merchant.trim())) name = "";
        ContentValues v = new ContentValues();
        v.put("alias", name);
        if (!allSameMerchant || merchant == null || merchant.trim().isEmpty())
            return w.update("tx", v, "_id=?", new String[]{String.valueOf(id)});
        String pattern = merchant.toUpperCase(Locale.US).trim();
        Cursor rc = w.rawQuery("SELECT 1 FROM rules WHERE pattern=?", new String[]{pattern});
        boolean exists = rc.moveToFirst();
        rc.close();
        upsertRule(w, pattern, exists ? null : cat, name);
        return w.update("tx", v, "upper(merchant)=?", new String[]{pattern});
    }

    public void setNote(long id, String note) {
        ContentValues v = new ContentValues();
        v.put("note", note);
        db.getWritableDatabase().update("tx", v, "_id=?", new String[]{String.valueOf(id)});
    }

    public void deleteTx(long id) {
        // keep the row so the SMS is not imported again, but move it out of every total
        setCategory(id, "Not an expense", false);
    }

    /** Re-categorise every transaction the user has not set by hand, using the current rules. */
    public void reapplyRules() {
        SQLiteDatabase w = db.getWritableDatabase();
        List<Db.Rule> rules = db.rules();
        Cursor c = w.rawQuery("SELECT _id, body FROM tx WHERE manual=0", null);
        w.beginTransaction();
        try {
            while (c.moveToNext()) {
                SmsParser.Parsed p = SmsParser.parse(c.getString(1));
                if (p == null) continue;
                ContentValues v = new ContentValues();
                v.put("category", Db.categorize(rules, p));
                v.put("alias", Db.aliasFor(rules, p.merchant));
                w.update("tx", v, "_id=?", new String[]{String.valueOf(c.getLong(0))});
            }
            w.setTransactionSuccessful();
        } finally {
            w.endTransaction();
            c.close();
        }
    }

    public String csv() {
        StringBuilder b = new StringBuilder("﻿date,time,kind,category,merchant,sms_name,card,currency,amount,rate,fee_sar,total_sar,note\n");
        java.text.SimpleDateFormat d = new java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US);
        java.text.SimpleDateFormat t = new java.text.SimpleDateFormat("HH:mm", Locale.US);
        Cursor c = db.getReadableDatabase().rawQuery("SELECT t.ts, t.type, t.category, CASE WHEN t.alias<>'' THEN t.alias ELSE t.merchant END, t.card, t.currency, t.amount,"
                + " t.rate, t.fee, t.total, t.note, k.kind, t.merchant FROM tx t LEFT JOIN categories k ON k.name=t.category ORDER BY t.ts", null);
        while (c.moveToNext()) {
            java.util.Date when = new java.util.Date(c.getLong(0));
            b.append(d.format(when)).append(',').append(t.format(when)).append(',')
                    .append(c.getString(11) == null ? "spend" : c.getString(11)).append(',')
                    .append(q(c.getString(2))).append(',').append(q(c.getString(3))).append(',').append(q(c.getString(12))).append(',')
                    .append(q(c.getString(4))).append(',').append(c.getString(5)).append(',')
                    .append(String.format(Locale.US, "%.2f,%s,%.2f,%.2f,", c.getDouble(6), c.getDouble(7), c.getDouble(8), c.getDouble(9)))
                    .append(q(c.getString(10))).append('\n');
        }
        c.close();
        return b.toString();
    }

    private static String q(String s) {
        if (s == null) return "";
        return "\"" + s.replace("\"", "\"\"") + "\"";
    }

    /** Text report for Claude: bank SMS the app could not read, and the biggest uncategorised shops. */
    public String report(String version) {
        StringBuilder b = new StringBuilder();
        b.append("Masareef report, version ").append(version).append(", ")
                .append(new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(new java.util.Date())).append("\n");
        Cursor n = db.getReadableDatabase().rawQuery("SELECT count(*), min(ts), max(ts) FROM tx", null);
        if (n.moveToFirst()) b.append("Transactions stored: ").append(n.getInt(0)).append("\n");
        n.close();
        b.append("Senders: ").append(db.getSetting("senders", "BSF")).append("\n\n== Bank SMS the app could not read ==\n");
        int skipped = 0;
        try {
            Cursor c = ctx.getContentResolver().query(Uri.parse("content://sms/inbox"),
                    new String[]{"address", "body", "date"}, null, null, "date DESC");
            java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US);
            if (c != null) {
                while (c.moveToNext() && skipped < 150) {
                    if (!isBankSender(c.getString(0))) continue;
                    String body = c.getString(1);
                    if (SmsParser.isOtp(SmsParser.normalize(body)) || SmsParser.parse(body) != null) continue;
                    skipped++;
                    b.append("--- ").append(f.format(new java.util.Date(c.getLong(2)))).append(" ").append(c.getString(0))
                            .append("\n").append(body).append("\n");
                }
                c.close();
            }
        } catch (SecurityException e) {
            b.append("(no SMS permission)\n");
        }
        if (skipped == 0) b.append("None.\n");
        b.append("\n== Shops in Other shops / Transfers out, by total ==\n");
        Cursor o = db.getReadableDatabase().rawQuery("SELECT merchant, category, count(*), sum(total) FROM tx WHERE category IN"
                + " ('Other shops','Transfers out','Bills (other)') AND manual=0 GROUP BY upper(merchant) ORDER BY sum(total) DESC LIMIT 40", null);
        while (o.moveToNext())
            b.append(String.format(Locale.US, "%s | %s | %d | %.2f\n", o.getString(0), o.getString(1), o.getInt(2), o.getDouble(3)));
        o.close();
        b.append("\n== Your own rules ==\n");
        Cursor r = db.getReadableDatabase().rawQuery("SELECT pattern, category FROM rules WHERE user=1", null);
        while (r.moveToNext()) b.append(r.getString(0)).append(" -> ").append(r.getString(1)).append("\n");
        r.close();
        return b.toString();
    }
}
