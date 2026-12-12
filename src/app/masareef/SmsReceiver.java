package app.masareef;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.telephony.SmsMessage;

import org.json.JSONObject;

import java.util.List;
import java.util.Locale;

/** When a bank SMS arrives, waits for the messages app to save it, then imports it and shows a short notification. */
public class SmsReceiver extends BroadcastReceiver {
    private static final String CHANNEL = "spend";

    @Override
    public void onReceive(Context context, Intent intent) {
        final Context ctx = context.getApplicationContext();
        final Repo repo = new Repo(ctx);
        boolean bank = false;
        try {
            Object[] pdus = (Object[]) intent.getExtras().get("pdus");
            String format = intent.getStringExtra("format");
            if (pdus != null) for (Object pdu : pdus) {
                SmsMessage m = Build.VERSION.SDK_INT >= 23 ? SmsMessage.createFromPdu((byte[]) pdu, format) : SmsMessage.createFromPdu((byte[]) pdu);
                if (m != null && repo.isBankSender(m.getOriginatingAddress())) bank = true;
            }
        } catch (Exception e) {
            bank = true; // when unsure, just run a scan
        }
        if (!bank) return;
        final PendingResult pr = goAsync();
        new Thread(new Runnable() {
            public void run() {
                try {
                    List<JSONObject> added = null;
                    for (int i = 0; i < 4 && (added == null || added.isEmpty()); i++) {
                        Thread.sleep(2000);
                        added = repo.sync();
                    }
                    if (added != null && "1".equals(repo.db().getSetting("notify", "1")))
                        for (JSONObject o : added) showNote(ctx, o);
                } catch (Exception ignored) {
                } finally {
                    pr.finish();
                }
            }
        }).start();
    }

    private static void showNote(Context ctx, JSONObject o) {
        try {
            String type = o.optString("type");
            boolean in = type.equals("salary") || type.equals("income") || type.equals("refund");
            if (type.equals("card_payment")) return;
            String title = String.format(Locale.US, "%s SAR %,.2f", in ? "+" : "−", o.optDouble("total"));
            String text = (o.optString("merchant").isEmpty() ? "" : o.optString("merchant") + " · ") + o.optString("category");
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            Notification.Builder b;
            if (Build.VERSION.SDK_INT >= 26) {
                // NotificationChannel via reflection: the app is compiled against an older SDK
                Class<?> chc = Class.forName("android.app.NotificationChannel");
                Object ch = chc.getConstructor(String.class, CharSequence.class, int.class).newInstance(CHANNEL, "New expenses", 2);
                NotificationManager.class.getMethod("createNotificationChannel", chc).invoke(nm, ch);
                b = Notification.Builder.class.getConstructor(Context.class, String.class).newInstance(ctx, CHANNEL);
            } else {
                b = new Notification.Builder(ctx);
            }
            Intent open = new Intent(ctx, MainActivity.class);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? 0x04000000 /* FLAG_IMMUTABLE */ : 0);
            b.setSmallIcon(R.drawable.ic_stat)
                    .setContentTitle(title)
                    .setContentText(text)
                    .setAutoCancel(true)
                    .setContentIntent(PendingIntent.getActivity(ctx, 0, open, flags));
            nm.notify((int) (System.currentTimeMillis() & 0xfffffff), b.build());
        } catch (Exception ignored) {
        }
    }
}
