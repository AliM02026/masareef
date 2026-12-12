package app.masareef;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns a bank SMS (BSF Arabic format first, plus common English wording used by
 * other Saudi banks) into a transaction. Pure Java so it can be tested off-device.
 */
public class SmsParser {

    public static class Parsed {
        /** purchase, bill, transfer_out, cash, card_payment, salary, income, refund, debit */
        public String type;
        public String currency = "SAR";
        public double amount;      // in original currency
        public double rate = 1;    // to SAR
        public double fee;         // SAR fees (international fee, transfer fee)
        public double sar;         // amount converted to SAR, without fee
        public double total;       // sar + fee
        public boolean rateEstimated;
        public String merchant = "";
        public String card = "";

        public String toString() {
            return type + " | " + currency + " " + amount + " -> SAR " + String.format(Locale.US, "%.2f", total)
                    + (fee > 0 ? " (fee " + fee + ")" : "") + " | " + merchant + " | card " + card;
        }
    }

    private static final String CUR = "(SAR|USD|EUR|GBP|BHD|QAR|AED|KWD|OMR|EGP|JOD|TRY|INR|ر\\.\\s?س|ريال)";
    private static final String NUM = "([0-9][0-9,]*(?:\\.[0-9]+)?)";
    private static final Pattern CUR_NUM = Pattern.compile(CUR + "[ \\t]*" + NUM, Pattern.CASE_INSENSITIVE);
    private static final Pattern NUM_CUR = Pattern.compile(NUM + "[ \\t]*" + CUR, Pattern.CASE_INSENSITIVE);
    private static final Pattern RATE = Pattern.compile("(?:سعر تحويل العملات|سعر الصرف|exchange rate)\\s*:?\\s*" + NUM, Pattern.CASE_INSENSITIVE);
    private static final Pattern CARD = Pattern.compile("\\*\\s?(\\d{4})(?!\\d)|(?<!\\d)(\\d{4})\\s?\\*");

    private static final String[] PRIORITY = {"بـ", "ب ", "القيمة", "المبلغ", "مبلغ", "amount", " for ", "of "};
    private static final String[] NOT_AMOUNT = {"رصيد", "الرسوم", "رسوم", "الاجمالي", "الإجمالي", "اجمالي", "إجمالي",
            "المتوفر", "الحد", "متبقي", "ضريبة", "balance", "fee", "available", "limit", "vat"};
    private static final String[] FEE_WORDS = {"رسوم", "الرسوم", "ضريبة", "fee", "vat"};

    public static String normalize(String s) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= '٠' && c <= '٩') c = (char) ('0' + (c - '٠'));
            else if (c >= '۰' && c <= '۹') c = (char) ('0' + (c - '۰'));
            else if (c == '٫') c = '.';
            else if (c == '٬') c = ',';
            else if (c == ' ') c = ' ';
            else if (c == '\r') continue;
            else if (c == '‎' || c == '‏' || c == '؜' || (c >= '‪' && c <= '‮')
                    || (c >= '⁦' && c <= '⁩')) continue;
            b.append(c);
        }
        return b.toString();
    }

    private static boolean has(String text, String... words) {
        String low = text.toLowerCase(Locale.US);
        for (String w : words) if (low.contains(w.toLowerCase(Locale.US))) return true;
        return false;
    }

    static class Amt {
        int pos, end; String cur; double val; String ctx;
    }

    private static double num(String s) {
        try { return Double.parseDouble(s.replace(",", "")); } catch (Exception e) { return -1; }
    }

    private static List<Amt> amounts(String t) {
        List<Amt> out = new ArrayList<Amt>();
        Pattern[] ps = {CUR_NUM, NUM_CUR};
        for (int k = 0; k < 2; k++) {
            Matcher m = ps[k].matcher(t);
            while (m.find()) {
                Amt a = new Amt();
                a.pos = m.start();
                a.cur = (k == 0 ? m.group(1) : m.group(2));
                a.val = num(k == 0 ? m.group(2) : m.group(1));
                if (a.val < 0) continue;
                if (a.cur.startsWith("ر")) a.cur = "SAR";
                a.cur = a.cur.toUpperCase(Locale.US);
                int ls = t.lastIndexOf('\n', a.pos - 1) + 1;
                a.ctx = t.substring(Math.max(ls, a.pos - 40), a.pos);
                a.end = m.end();
                boolean dup = false;
                for (Amt o : out) if (a.pos < o.end && o.pos < a.end) dup = true;
                if (!dup) out.add(a);
            }
        }
        java.util.Collections.sort(out, new java.util.Comparator<Amt>() {
            public int compare(Amt x, Amt y) { return x.pos - y.pos; }
        });
        return out;
    }

    private static String lineValue(String[] lines, String... prefixes) {
        for (String raw : lines) {
            String l = raw.trim();
            for (String p : prefixes) {
                if (l.toLowerCase(Locale.US).startsWith(p.toLowerCase(Locale.US))) {
                    String v = l.substring(p.length()).trim();
                    if (v.startsWith(":")) v = v.substring(1).trim();
                    if (v.length() > 0) return v;
                }
            }
        }
        return "";
    }

    private static String clean(String m) {
        m = m.replaceAll("\\*+", " ").replaceAll("\\s+", " ").trim();
        m = m.replaceAll("^[.:\\-\\s]+|[.:\\-\\s]+$", "");
        return m;
    }

    private static double peg(String cur) {
        if (cur.equals("USD")) return 3.75;
        if (cur.equals("BHD")) return 9.95;
        if (cur.equals("QAR")) return 1.03;
        if (cur.equals("AED")) return 1.02;
        if (cur.equals("KWD")) return 12.2;
        if (cur.equals("OMR")) return 9.74;
        if (cur.equals("JOD")) return 5.29;
        if (cur.equals("EUR")) return 4.1;
        if (cur.equals("GBP")) return 4.8;
        if (cur.equals("EGP")) return 0.077;
        if (cur.equals("TRY")) return 0.1;
        if (cur.equals("INR")) return 0.044;
        return 1;
    }

    public static boolean isOtp(String t) {
        return has(t, "رمز التحقق", "كلمة مرور", "كلمة المرور", "رمز التفعيل", "OTP", "verification code",
                "one time password", "one-time password", "لا تشارك");
    }

    /** Returns null when the SMS is not a money movement (OTP, promo, notice...). */
    public static Parsed parse(String body) {
        String t = normalize(body).trim();
        if (t.isEmpty() || isOtp(t)) return null;
        String[] lines = t.split("\n");
        String first = lines[0].trim();

        String type;
        if (has(t, "تسديد بطاقة", "سداد بطاقة", "credit card payment", "card repayment")) type = "card_payment";
        else if (has(t, "استرداد", "عكس عملية", "مرتجع", "refund", "reversal", "reversed", "كاش باك", "cashback")) type = "refund";
        else if (has(t, "راتب", "salary", "payroll")) type = "salary";
        else if (has(t, "واردة", "وارده", "إيداع", "ايداع", "أضيف", "اضافة", "إضافة", "credited", "deposited", "received", "incoming")) type = "income";
        else if (has(t, "سحب", "صراف", "atm", "withdrawal", "cash withdraw")) type = "cash";
        else if (has(t, "شراء", "purchase", "pos ", "point of sale", "mada pay", "apple pay")) type = "purchase";
        else if (has(t, "صادرة", "صادره", "حوالة", "حواله", "تحويل", "transfer")) type = "transfer_out";
        else if (has(t, "سداد", "فاتورة", "مدفوعات", "bill", "sadad")) type = "bill";
        else if (has(t, "خصم", "خصمت", "debited", "debit")) type = "debit";
        else return null;

        List<Amt> all = amounts(t);
        if (all.isEmpty()) return null;
        Amt main = null;
        for (Amt a : all) if (!has(a.ctx, NOT_AMOUNT) && has(a.ctx, PRIORITY)) { main = a; break; }
        if (main == null) for (Amt a : all) if (!has(a.ctx, NOT_AMOUNT)) { main = a; break; }
        if (main == null || main.val <= 0) return null;

        Parsed p = new Parsed();
        p.type = type;
        p.currency = main.cur;
        p.amount = main.val;
        for (Amt a : all) {
            if (a == main) continue;
            if (has(a.ctx, FEE_WORDS) && !has(a.ctx, "الاجمالي", "الإجمالي", "اجمالي", "إجمالي", "total") && a.cur.equals("SAR"))
                p.fee += a.val;
        }
        if (!p.currency.equals("SAR")) {
            Matcher r = RATE.matcher(t);
            double rate = r.find() ? num(r.group(1)) : -1;
            if (rate > 0 && !(rate == 1.0 && !p.currency.equals("SAR"))) p.rate = rate;
            else { p.rate = peg(p.currency); p.rateEstimated = true; }
        }
        p.sar = Math.round(p.amount * p.rate * 100) / 100.0;
        p.fee = Math.round(p.fee * 100) / 100.0;
        p.total = Math.round((p.sar + p.fee) * 100) / 100.0;

        // card / account
        Matcher cm = CARD.matcher(t);
        String acct = "";
        for (String l : lines) {
            Matcher m = CARD.matcher(l);
            if (m.find()) {
                String d = m.group(1) != null ? m.group(1) : m.group(2);
                if (has(l, "مدى", "بطاقة", "card", "mada")) { p.card = d; break; }
                if (acct.isEmpty()) acct = d;
            }
        }
        if (p.card.isEmpty()) p.card = acct;
        if (p.card.isEmpty() && cm.find()) p.card = cm.group(1) != null ? cm.group(1) : cm.group(2);

        // merchant / counterparty
        String m = "";
        if (type.equals("transfer_out")) {
            m = lineValue(lines, "إلى", "الى", "إلي", "الي", "to ", "المستفيد", "beneficiary");
        } else if (type.equals("income") || type.equals("salary")) {
            m = lineValue(lines, "من", "from ", "المرسل", "sender");
            if (m.startsWith("حساب") || m.startsWith("account")) m = "";
        } else if (type.equals("bill")) {
            if (first.startsWith("مدفوعات ")) {
                m = first.substring("مدفوعات ".length());
                String side = lineValue(lines, "الجهة");
                if (!side.isEmpty()) m = m + " - " + side;
            } else {
                m = lineValue(lines, "الخدمة", "المفوتر", "الجهة", "biller", "service");
                if (m.isEmpty()) m = lineValue(lines, "مفوتر");
            }
        } else {
            m = lineValue(lines, "من ", "لدى", "at:", "at ", "from ", "merchant");
            if (m.startsWith("خلال") || m.startsWith("حساب")) m = "";
        }
        if (m.isEmpty() && lines.length == 1) {
            Matcher mm = Pattern.compile("(?:من|لدى|إلى|الى|at|to)\\s+(.+?)(?=\\s+(?:مدى|بطاقة|في|on|بتاريخ|\\*|\\d{2}[-/])|$)",
                    Pattern.CASE_INSENSITIVE).matcher(t);
            if (mm.find()) m = mm.group(1);
        }
        if (type.equals("cash") && m.isEmpty()) m = "ATM";
        p.merchant = clean(m);
        if (p.merchant.matches("(?i)(خلال|حساب).*")) p.merchant = "";
        return p;
    }
}
