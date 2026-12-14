package vn.medremind.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import java.time.LocalDate;
import static vn.medremind.app.Plans.*;

public final class ReminderReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        long id = intent.getLongExtra(Reminders.EXTRA_RULE, -1);
        long due = intent.getLongExtra(Reminders.EXTRA_TIME, -1);
        long now = System.currentTimeMillis();
        if (id < 0 || due < 0) return;
        try (Store store = new Store(context)) {
            Rule rule = store.rule(id);
            if (rule == null) return;
            LocalDate day = dateAt(due);
            store.recordDue(now);
            Reminders.schedule(context, rule, now);
            if (due <= now && day.equals(dateAt(now)) && rule.applies(day) && rule.at(day) == due) {
                Dose dose = store.savedDose(rule.dose(day).key());
                if (dose != null) Reminders.notify(context, dose);
            }
        }
    }
}
