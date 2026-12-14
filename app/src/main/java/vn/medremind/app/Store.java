package vn.medremind.app;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static vn.medremind.app.Plans.*;

final class Store extends SQLiteOpenHelper {
    Store(Context context) {
        super(context, "medremind.db", null, 1);
    }

    @Override public void onConfigure(SQLiteDatabase db) {
        db.setForeignKeyConstraintsEnabled(true);
    }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE medicine (id INTEGER PRIMARY KEY AUTOINCREMENT, "
                + "name TEXT NOT NULL, note TEXT NOT NULL, instructions TEXT NOT NULL, "
                + "start_day TEXT NOT NULL, end_day TEXT, active INTEGER NOT NULL)");
        db.execSQL("CREATE TABLE reminder (id INTEGER PRIMARY KEY AUTOINCREMENT, "
                + "medicine_id INTEGER NOT NULL REFERENCES medicine(id) ON DELETE CASCADE, "
                + "minute INTEGER NOT NULL CHECK(minute BETWEEN 0 AND 1439), "
                + "days INTEGER NOT NULL CHECK(days BETWEEN 1 AND 127), "
                + "start_day TEXT NOT NULL, end_day TEXT, through_ms INTEGER NOT NULL, "
                + "UNIQUE(medicine_id, minute))");
        db.execSQL("CREATE TABLE reminder_history (dose_key TEXT PRIMARY KEY, "
                + "reminder_id INTEGER REFERENCES reminder(id) ON DELETE SET NULL, "
                + "day TEXT NOT NULL, minute INTEGER NOT NULL, name TEXT NOT NULL, "
                + "note TEXT NOT NULL, instructions TEXT NOT NULL, "
                + "status INTEGER NOT NULL, action_at INTEGER NOT NULL)");
        db.execSQL("CREATE INDEX history_day ON reminder_history(day DESC, minute DESC)");
    }

    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        throw new IllegalStateException("Chưa có bản nâng cấp cho cơ sở dữ liệu này");
    }

    List<Medicine> medicines() {
        List<Medicine> entries = new ArrayList<>();
        try (Cursor cursor = getReadableDatabase().rawQuery(
                "SELECT * FROM medicine ORDER BY name COLLATE NOCASE, id", null)) {
            while (cursor.moveToNext()) entries.add(readMedicine(cursor, 0));
        }
        return entries;
    }

    Medicine medicine(long id) {
        try (Cursor cursor = getReadableDatabase().rawQuery(
                "SELECT * FROM medicine WHERE id=?", args(id))) {
            return cursor.moveToFirst() ? readMedicine(cursor, 0) : null;
        }
    }

    long save(Medicine item) {
        ContentValues values = new ContentValues();
        values.put("name", item.name());
        values.put("note", item.note());
        values.put("instructions", item.instructions());
        values.put("start_day", item.start().toString());
        values.put("end_day", iso(item.end()));
        values.put("active", item.active() ? 1 : 0);
        SQLiteDatabase db = getWritableDatabase();
        if (item.id() == 0) return db.insertOrThrow("medicine", null, values);
        db.update("medicine", values, "id=?", args(item.id()));
        return item.id();
    }

    void delete(long id) {
        getWritableDatabase().delete("medicine", "id=?", args(id));
    }

    void setActive(long id, boolean active, long now) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            ContentValues values = new ContentValues();
            values.put("active", active ? 1 : 0);
            db.update("medicine", values, "id=?", args(id));
            ContentValues checkpoint = new ContentValues();
            checkpoint.put("through_ms", now);
            db.update("reminder", checkpoint, "medicine_id=?", args(id));
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    List<Rule> rules() {
        return readRules(null, null);
    }

    List<Rule> rules(long medicineId) {
        return readRules("r.medicine_id=?", args(medicineId));
    }

    Rule rule(long ruleId) {
        List<Rule> found = readRules("r.id=?", args(ruleId));
        return found.isEmpty() ? null : found.get(0);
    }

    private List<Rule> readRules(String condition, String[] arguments) {
        String sql = "SELECT r.id, r.minute, r.days, r.start_day, r.end_day, r.through_ms, m.* "
                + "FROM reminder r JOIN medicine m ON r.medicine_id=m.id";
        if (condition != null) sql += " WHERE " + condition;
        List<Rule> entries = new ArrayList<>();
        try (Cursor cursor = getReadableDatabase().rawQuery(sql + " ORDER BY r.minute", arguments)) {
            while (cursor.moveToNext()) {
                entries.add(new Rule(cursor.getLong(0), readMedicine(cursor, 6), cursor.getInt(1),
                        cursor.getInt(2), day(cursor.getString(3)), day(cursor.getString(4)),
                        cursor.getLong(5)));
            }
        }
        return entries;
    }

    List<Long> saveRules(long medicineId, Set<Integer> minutes, int days, LocalDate start,
                         LocalDate end, long now) {
        List<Long> removed = new ArrayList<>();
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            Map<Integer, Rule> previous = new LinkedHashMap<>();
            for (Rule existing : rules(medicineId)) previous.put(existing.minute(), existing);
            for (Rule existing : previous.values()) {
                if (!minutes.contains(existing.minute())) {
                    db.delete("reminder", "id=?", args(existing.id()));
                    removed.add(existing.id());
                }
            }
            for (int minute : minutes) {
                Rule existing = previous.get(minute);
                if (existing != null && existing.days() == days && existing.start().equals(start)
                        && java.util.Objects.equals(existing.end(), end)) continue;
                ContentValues values = new ContentValues();
                values.put("medicine_id", medicineId);
                values.put("minute", minute);
                values.put("days", days);
                values.put("start_day", start.toString());
                values.put("end_day", iso(end));
                values.put("through_ms", now);
                if (existing == null) db.insertOrThrow("reminder", null, values);
                else db.update("reminder", values, "id=?", args(existing.id()));
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        return removed;
    }

    // Save elapsed occurrences even when Android could not deliver their notifications.
    void recordDue(long now) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            for (Rule rule : rules()) {
                if (rule.through() == now) continue;
                if (rule.through() < now && rule.medicine().active()) {
                    LocalDate first = dateAt(rule.through());
                    if (first.isBefore(rule.firstDay())) first = rule.firstDay();
                    LocalDate last = dateAt(now);
                    if (rule.lastDay() != null && last.isAfter(rule.lastDay())) last = rule.lastDay();
                    for (LocalDate day = first; !day.isAfter(last); day = day.plusDays(1)) {
                        if (rule.applies(day) && rule.at(day) > rule.through() && rule.at(day) <= now) {
                            db.insertWithOnConflict("reminder_history", null,
                                    doseValues(rule.dose(day), PENDING, 0), SQLiteDatabase.CONFLICT_IGNORE);
                        }
                    }
                }
                ContentValues checkpoint = new ContentValues();
                checkpoint.put("through_ms", now);
                db.update("reminder", checkpoint, "id=?", args(rule.id()));
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    void setStatus(Dose dose, int status) {
        SQLiteDatabase db = getWritableDatabase();
        long actionAt = status == PENDING ? 0 : System.currentTimeMillis();
        ContentValues changes = new ContentValues();
        changes.put("status", status);
        changes.put("action_at", actionAt);
        db.beginTransaction();
        try {
            if (db.update("reminder_history", changes, "dose_key=?", new String[]{dose.key()}) == 0) {
                db.insertOrThrow("reminder_history", null, doseValues(dose, status, actionAt));
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    Dose savedDose(String key) {
        try (Cursor cursor = getReadableDatabase().rawQuery(
                "SELECT * FROM reminder_history WHERE dose_key=?", new String[]{key})) {
            return cursor.moveToFirst() ? readDose(cursor) : null;
        }
    }

    List<Dose> today(LocalDate day) {
        return dayList(day, false);
    }

    List<Dose> history(LocalDate onlyDay) {
        return dayList(onlyDay, true);
    }

    private List<Dose> dayList(LocalDate filter, boolean descending) {
        SQLiteDatabase db = getReadableDatabase();
        Map<String, Dose> entries = new LinkedHashMap<>();
        LocalDate today = LocalDate.now();
        if (filter == null || filter.equals(today)) {
            for (Rule rule : rules()) {
                if (rule.applies(today)) {
                    Dose dose = rule.dose(today);
                    entries.put(dose.key(), dose);
                }
            }
        }
        try (Cursor cursor = db.query("reminder_history", null, filter == null ? null : "day=?",
                filter == null ? null : new String[]{filter.toString()}, null, null, null)) {
            while (cursor.moveToNext()) {
                Dose dose = readDose(cursor);
                entries.put(dose.key(), dose);
            }
        }
        List<Dose> result = new ArrayList<>(entries.values());
        Comparator<Dose> order = Comparator.comparing(Dose::day).thenComparingInt(Dose::minute);
        result.sort((descending ? order.reversed() : order).thenComparing(Dose::name));
        return result;
    }

    private static ContentValues doseValues(Dose dose, int status, long actionAt) {
        ContentValues values = new ContentValues();
        values.put("dose_key", dose.key());
        if (dose.ruleId() > 0) values.put("reminder_id", dose.ruleId());
        values.put("day", dose.day().toString());
        values.put("minute", dose.minute());
        values.put("name", dose.name());
        values.put("note", dose.note());
        values.put("instructions", dose.instructions());
        values.put("status", status);
        values.put("action_at", actionAt);
        return values;
    }

    private static Medicine readMedicine(Cursor c, int o) {
        return new Medicine(c.getLong(o), c.getString(o + 1), c.getString(o + 2),
                c.getString(o + 3), day(c.getString(o + 4)), day(c.getString(o + 5)),
                c.getInt(o + 6) != 0);
    }

    private static Dose readDose(Cursor c) {
        return new Dose(c.getString(0), c.isNull(1) ? 0 : c.getLong(1), day(c.getString(2)),
                c.getInt(3), c.getString(4), c.getString(5), c.getString(6),
                c.getInt(7), c.getLong(8));
    }

    private static String[] args(long id) {
        return new String[]{Long.toString(id)};
    }

    private static LocalDate day(String value) {
        return value == null ? null : LocalDate.parse(value);
    }

    private static String iso(LocalDate day) {
        return day == null ? null : day.toString();
    }
}
