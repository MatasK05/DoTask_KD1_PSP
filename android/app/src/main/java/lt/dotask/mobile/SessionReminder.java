package lt.dotask.mobile;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.os.Build;
import java.time.Instant;

public class SessionReminder extends BroadcastReceiver {
    private static final String CHANNEL = "work_sessions";
    private static final int ID = 143;

    static boolean allowed(Context context) {
        return Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED;
    }

    private static PendingIntent alarm(Context context, String title) {
        return PendingIntent.getBroadcast(context, ID, new Intent(context, SessionReminder.class).putExtra("title", title),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    static void cancel(Context context) {
        context.getSystemService(AlarmManager.class).cancel(alarm(context, ""));
        context.getSystemService(NotificationManager.class).cancel(ID);
    }

    static void schedule(Context context, Instant start, String title) {
        cancel(context);
        if (!allowed(context) || !start.isAfter(Instant.now())) return;
        long notifyAt = start.minusSeconds(15 * 60).toEpochMilli();
        if (notifyAt <= System.currentTimeMillis()) {
            notify(context, title);
        } else {
            context.getSystemService(AlarmManager.class).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, notifyAt, alarm(context, title));
        }
    }

    @Override public void onReceive(Context context, Intent intent) {
        if (allowed(context)) notify(context, intent.getStringExtra("title"));
    }

    private static void notify(Context context, String title) {
        var manager = context.getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(CHANNEL, "Darbo sesijos", NotificationManager.IMPORTANCE_DEFAULT));
        manager.notify(ID, new Notification.Builder(context, CHANNEL).setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("Artėja darbo sesija").setContentText(title).setAutoCancel(true).build());
    }
}
