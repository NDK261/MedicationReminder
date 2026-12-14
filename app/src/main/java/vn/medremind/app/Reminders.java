package vn.medremind.app;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.net.Uri;
import android.os.Build;

import static vn.medremind.app.Plans.*;

final class Reminders {
    static final String EXTRA_RULE = "rule";
    static final String EXTRA_TIME = "time";
    static final String EXTRA_DOSE = "dose";
    static final String[] TONE_NAMES = {
            "Chuông ngân vang rõ", "Tiếng chuông nhẹ nhàng", "Chuông báo khẩn cấp"
    };
    private static final int[] TONES = {R.raw.bell_clear, R.raw.bell_soft, R.raw.bell_urgent};
    static final AudioAttributes AUDIO = new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build();

    static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("settings", Context.MODE_PRIVATE);
    }

    static boolean enabled(Context context) {
        return preferences(context).getBoolean("enabled", true);
    }

    static int tone(Context context) {
        return preferences(context).getInt("tone", 0);
    }

    static Uri sound(Context context, int tone) {
        return Uri.parse("android.resource://" + context.getPackageName() + "/raw/"
                + context.getResources().getResourceEntryName(TONES[tone]));
    }

    static boolean exact(Context context) {
        return Build.VERSION.SDK_INT < 31
                || context.getSystemService(AlarmManager.class).canScheduleExactAlarms();
    }

    static void scheduleAll(Context context, Store store) {
        long now = System.currentTimeMillis();
        for (Rule rule : store.rules()) schedule(context, rule, now);
    }

    static void schedule(Context context, Rule rule, long after) {
        long next = rule.next(after);
        if (next < 0 || !enabled(context)) {
            cancel(context, rule.id());
            return;
        }
        AlarmManager alarms = context.getSystemService(AlarmManager.class);
        PendingIntent receiver = PendingIntent.getBroadcast(context, 0, alarmIntent(context, rule.id())
                .putExtra(EXTRA_TIME, next), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        if (exact(context)) {
            try {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, receiver);
                return;
            } catch (SecurityException ignored) {
                // The user may revoke alarm access while the app is running.
            }
        }
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, receiver);
    }

    static void cancel(Context context, long ruleId) {
        PendingIntent receiver = PendingIntent.getBroadcast(context, 0, alarmIntent(context, ruleId),
                PendingIntent.FLAG_NO_CREATE | PendingIntent.FLAG_IMMUTABLE);
        if (receiver != null) {
            context.getSystemService(AlarmManager.class).cancel(receiver);
            receiver.cancel();
        }
    }

    static boolean notificationsAllowed(Context context) {
        return context.getSystemService(NotificationManager.class).areNotificationsEnabled();
    }

    static void notify(Context context, Dose dose) {
        if (!enabled(context) || !notificationsAllowed(context) || dose.status() != PENDING) return;
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        int tone = tone(context);
        String channelId = "reminders_" + tone;
        NotificationChannel channel = new NotificationChannel(channelId,
                TONE_NAMES[tone], NotificationManager.IMPORTANCE_HIGH);
        channel.setSound(sound(context, tone), AUDIO);
        channel.enableVibration(true);
        manager.createNotificationChannel(channel);

        Intent open = new Intent(context, MainActivity.class)
                .setData(Uri.parse("medremind://dose/" + Uri.encode(dose.key())))
                .putExtra(EXTRA_DOSE, dose.key())
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent tap = PendingIntent.getActivity(context, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        String details = time(dose.minute()) + "  " + dose.name();
        if (!dose.instructions().trim().isEmpty()) details += "\n" + dose.instructions();
        Notification notification = new Notification.Builder(context, channelId)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("Đến giờ uống thuốc")
                .setContentText(details)
                .setStyle(new Notification.BigTextStyle().bigText(details))
                .setCategory(Notification.CATEGORY_REMINDER)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setContentIntent(tap)
                .setAutoCancel(true)
                .build();
        manager.notify(dose.key(), 1, notification);
    }

    static void clear(Context context, String key) {
        context.getSystemService(NotificationManager.class).cancel(key, 1);
    }

    private static Intent alarmIntent(Context context, long id) {
        return new Intent(context, ReminderReceiver.class)
                .setData(Uri.parse("medremind://rule/" + id)).putExtra(EXTRA_RULE, id);
    }

    private Reminders() {}
}
