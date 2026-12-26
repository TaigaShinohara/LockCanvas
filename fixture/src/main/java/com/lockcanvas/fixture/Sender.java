package com.lockcanvas.fixture;

import android.app.*;
import android.content.*;

/** Debug emulator only. No real communication, alarms or arbitrary message content. */
public class Sender extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent command) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        int id = command.getIntExtra("id", 1);
        String kind = command.getStringExtra("kind");
        if (kind == null) return;
        Intent open = new Intent(c, SampleActivity.class).putExtra("id", id);
        PendingIntent tap = PendingIntent.getActivity(c, id, open, PendingIntent.FLAG_IMMUTABLE);
        if ("remove".equals(kind)) { nm.cancel(id); return; }
        if ("expire".equals(kind)) { tap.cancel(); return; }
        String channel = command.getBooleanExtra("shared", false) ? "general" : kind;
        String text;
        switch (kind) {
            case "offer": text = "週末のお知らせ"; break;
            case "chat": text = "待ち合わせ"; break;
            case "call": text = "模擬着信"; break;
            case "alarm": text = "模擬アラーム"; break;
            case "delivery": text = "本日配達予定"; break;
            case "update": text = "配達完了"; channel = "delivery"; break;
            default: return;
        }
        boolean silent = command.getBooleanExtra("quiet", false);
        if (silent) channel = "quiet-" + channel;
        nm.createNotificationChannel(new NotificationChannel(channel, channel,
            silent ? NotificationManager.IMPORTANCE_LOW : NotificationManager.IMPORTANCE_DEFAULT));
        Notification.Builder b = new Notification.Builder(c, channel)
            .setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle(text)
            .setContentText("サンプル " + id).setContentIntent(tap);
        if (kind.equals("alarm")) b.setCategory(Notification.CATEGORY_ALARM);
        if (kind.equals("call")) b.setCategory(Notification.CATEGORY_CALL);
        nm.notify(id, b.build());
    }
}
