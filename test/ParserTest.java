import app.masareef.SmsParser;

public class ParserTest {
    static int fail = 0;

    static void check(String name, String body, String type, double total, String merchant, String card) {
        SmsParser.Parsed p = SmsParser.parse(body);
        boolean ok;
        if (type == null) ok = (p == null);
        else ok = p != null && p.type.equals(type) && Math.abs(p.total - total) < 0.005
                && p.merchant.equals(merchant) && (card == null || p.card.equals(card));
        System.out.println((ok ? "PASS " : "FAIL ") + name + " -> " + p);
        if (!ok) fail++;
    }

    public static void main(String[] a) {
        check("mada POS", "شراء عبر نقاط البيع\nبـ SAR 147.00\nمن ALDREES DMM\nمدى *1111 من خلال أبل\nفي 26-01-05 09:48",
                "purchase", 147.00, "ALDREES DMM", "1111");
        check("mada POS no space", "شراء عبر نقاط البيع\nبـSAR 16.00\nمن TAFANI AL SHARQ TRADIN\nمدى 1111* من خلال أبل\nفي26-01-06 07:20",
                "purchase", 16.00, "TAFANI AL SHARQ TRADIN", "1111");
        check("credit intl", "شراء عبر نقاط البيع-دولي بـ SAR 117.24\nسعر تحويل العملات : 1.0\nالرسوم العمليات الدولية: SAR 2.34\nرسوم العملية:0.00\nمن PAYPAL *THINKHUGELI\nفي هونغ كونغ\nبطاقة ائتمانية 2222*\nالمبلغ الاجمالي المستحق SAR 94.87\nالرصيد المتوفر : SAR 2005.13\nفي26-01-05 12:46",
                "purchase", 119.58, "PAYPAL THINKHUGELI", "2222");
        check("internet SAR", "شراء إنترنت\nبـ SAR 79.98\nمن Uptal\nبطاقة ائتمانية 2222*\nحساب 5555*\nإجمالي المبلغ المستحق SAR 1005.75\nرصيد متبقي من الحد الائتماني: SAR 1094.25\nفي26-01-26 05:03",
                "purchase", 79.98, "Uptal", "2222");
        check("neteller USD", "شراء إنترنت\nبـ USD 1025.00\nمن Neteller.com\nفي بريطانيا\nسعر تحويل العملات : 3.7511\nالرسوم العمليات الدولية: SAR 76.90\nرسوم العملية:0.00\nبطاقة ائتمانية 2222*\nحساب 5555*\nإجمالي المبلغ المستحق SAR 5000.00\nفي26-01-26 10:00",
                "purchase", 3921.78, "Neteller.com", "2222");
        check("bahrain BHD", "شراء عبر نقاط البيع-دولي بـ BHD 4.000\nسعر تحويل العملات : 9.95\nالرسوم العمليات الدولية: SAR 0.80\nمن STC BAHRAIN BSC CLOSED\nفي البحرين\nبطاقة ائتمانية 2222*\nفي26-02-12 10:00",
                "purchase", 40.60, "STC BAHRAIN BSC CLOSED", "2222");
        check("outgoing transfer", "عملية حوالة مالية صادرة مقبولة\nخصمت من حساب ****4444\nإلى فلان الفلاني\nالبنك الأهلي السعودي\nآيبان ****9999\nالقيمة SAR 1000.00\nالرسوم SAR 0.00\nفي 2026-01-01 09:12:38",
                "transfer_out", 1000.00, "فلان الفلاني", null);
        check("school transfer", "عملية حوالة مالية صادرة مقبولة\nخصمت من حساب ****4444\nإلى روضة الأطفال***\nالبنك الأهلي السعودي\nآيبان ****8888\nالقيمة SAR 1500.00\nالرسوم SAR 0.00\nفي2026-11-01 10:15:37",
                "transfer_out", 1500.00, "روضة الأطفال", null);
        check("OTP transfer", "لا تشارك رمز التحقق 9653\nتحويل لبنك محلي SAR 1,500.00\nفي01-11-2026 10:15", null, 0, "", null);
        check("OTP bills", "كلمة مرور صالحة لمرة واحدة\nرمز: 6435\nل: مدفوعات الفواتير من الحساب\nفي: 01-01-2026 09:13\nلا تشارك هذا الرمز", null, 0, "", null);
        check("card repayment", "تسديد بطاقة ائتمانية\nبـ SAR 538.45\nبطاقة ائتمانية 2222*\nرقم حساب 4444*\nرصيد 2100.00\nفي26-01-01 09:15",
                "card_payment", 538.45, "", "2222");
        check("SEC bill", "سداد فاتورة\nبـ SAR 313.05\nمفوتر 002\nالخدمة: الشركة السعودية للكهرباء\nرقم الفاتورة 30033177958\nفي26-01-01 09:13",
                "bill", 313.05, "الشركة السعودية للكهرباء", null);
        check("MOI fine", "مدفوعات وزارة الداخلية\nبـ SAR 225.00\nالجهة المخالفات المرورية\nالخدمة سداد مخالفة (برقم الهوية)\nفاتورة 1054356652\nفي26-01-01 09:12",
                "bill", 225.00, "وزارة الداخلية - المخالفات المرورية", null);
        check("arabic digits", "شراء عبر نقاط البيع\nبـ SAR ٦٩٫٤١\nمن Abrahyam Altoygary\nمدى *1111 من خلال أبل\nفي26-01-01 15:28",
                "purchase", 69.41, "Abrahyam Altoygary", "1111");
        check("thousands", "شراء عبر نقاط البيع\nبـ SAR 1,850.00\nمن THE GULF MAYSSAN FOR W\nبطاقة ائتمانية *3333\nفي26-09-21 10:00",
                "purchase", 1850.00, "THE GULF MAYSSAN FOR W", "3333");
        check("salary", "إيداع راتب\nبـ SAR 28080.00\nإلى حساب *4444\nرصيد 30000.00\nفي26-01-27 08:00", "salary", 28080.00, "", null);
        check("incoming", "حوالة واردة\nمن محمد علي\nبـ SAR 500.00\nإلى حساب *4444\nفي26-01-27 08:00", "income", 500.00, "محمد علي", null);
        check("ATM", "سحب صراف آلي\nبـ SAR 500.00\nمن ATM CITY\nمدى *1111\nرصيد SAR 2000.00\nفي26-01-27 08:00", "cash", 500.00, "ATM CITY", "1111");
        check("english other bank", "Purchase\nAmount: SAR 45.50\nAt: STARBUCKS\nCard: *1234\nBalance: SAR 1000", "purchase", 45.50, "STARBUCKS", "1234");
        check("refund", "استرداد مبلغ\nبـ SAR 343.61\nمن AMAZON\nبطاقة ائتمانية *3333\nفي26-07-03 10:00", "refund", 343.61, "AMAZON", "3333");
        check("promo", "عروض حصرية مع بطاقات BSF خصم 20% في المطاعم", null, 0, "", null);
        System.out.println(fail == 0 ? "ALL PASSED" : (fail + " FAILED"));
        System.exit(fail == 0 ? 0 : 1);
    }
}
