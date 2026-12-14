package vn.medremind.app;

import android.app.AlertDialog;
import android.app.TimePickerDialog;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

import static vn.medremind.app.Plans.*;
import static vn.medremind.app.Ui.*;
import static vn.medremind.app.MainActivity.Page;

final class FormScreens {
    private static final String[] DAYS = {"T2", "T3", "T4", "T5", "T6", "T7", "CN"};
    private static final String[] DAY_NAMES = {"Thứ Hai", "Thứ Ba", "Thứ Tư", "Thứ Năm",
            "Thứ Sáu", "Thứ Bảy", "Chủ Nhật"};

    private final MainActivity activity;
    private final Store store;
    private final Ui ui;
    private final LinearLayout content;

    FormScreens(MainActivity activity) {
        this.activity = activity;
        store = activity.store;
        ui = activity.ui;
        content = activity.content;
    }

    void medicine(long id, Page back) {
        Medicine previous = id == 0 ? null : store.medicine(id);
        ui.add(content, ui.secondary("← Quay lại", () -> activity.open(back)), 0);
        ui.text(content, previous == null ? "Thêm thuốc mới" : "Sửa thuốc",
                31, INK, true, 14);

        EditText name = ui.field(content, "Tên thuốc (bắt buộc)", "Ví dụ: Thuốc huyết áp",
                previous == null ? "" : previous.name(), false);
        EditText note = ui.field(content, "Ghi chú nhận biết", "Ví dụ: Viên màu trắng",
                previous == null ? "" : previous.note(), true);
        EditText instructions = ui.field(content, "Hướng dẫn sử dụng", "Nhập hướng dẫn của bạn",
                previous == null ? "" : previous.instructions(), true);
        DateField start = new DateField("Ngày bắt đầu uống", previous == null ? LocalDate.now() : previous.start(), false);
        DateField end = new DateField("Ngày kết thúc", previous == null ? null : previous.end(), true);
        TextView error = errorView();
        ui.add(content, ui.primary("LƯU THUỐC", () -> {
            String value = name.getText().toString().trim();
            if (value.isEmpty()) {
                name.setError("Nhập tên thuốc");
                name.requestFocus();
                showError(error, "Tên thuốc không được để trống.");
                return;
            }
            if (end.value != null && end.value.isBefore(start.value)) {
                showError(error, "Ngày kết thúc phải bằng hoặc sau ngày bắt đầu.");
                return;
            }

            store.recordDue(System.currentTimeMillis());
            long medicineId = store.save(new Medicine(id, value,
                    note.getText().toString().trim(), instructions.getText().toString().trim(),
                    start.value, end.value, previous == null || previous.active()));
            activity.changePlans();
            activity.message("Đã lưu thuốc");
            if (previous == null) activity.openPlan(medicineId);
            else activity.open(Page.CABINET);
        }), 16);
    }

    void plan(long id) {
        List<Medicine> medicines = store.medicines();
        ui.add(content, ui.secondary("← Quay lại", () -> activity.open(Page.CABINET)), 0);
        ui.text(content, "Đặt giờ nhắc", 31, INK, true, 14);
        if (medicines.isEmpty()) {
            ui.empty(content, "Chưa có thuốc", "Hãy thêm thuốc trong Tủ thuốc trước khi đặt giờ.");
            return;
        }
        Medicine medicine = store.medicine(id);
        if (medicine == null) medicine = medicines.get(0);
        Medicine selected = medicine;
        List<Rule> existing = store.rules(selected.id());
        Rule first = existing.isEmpty() ? null : existing.get(0);

        ui.section(content, "Chọn loại thuốc");
        ui.add(content, ui.secondary(selected.name() + "  ▾",
                () -> chooseMedicine(medicines, selected.id())), 6);
        ui.section(content, "Chọn Giờ và Phút");
        TimeFields times = new TimeFields(existing);
        ui.section(content, "Chọn ngày trong tuần");
        WeekFields week = new WeekFields(first == null ? 127 : first.days());
        ui.section(content, "Khoảng thời gian áp dụng");
        LocalDate today = LocalDate.now();
        LocalDate defaultStart = today.isBefore(selected.start()) ? selected.start() : today;
        if (selected.end() != null && defaultStart.isAfter(selected.end())) defaultStart = selected.start();
        DateField start = new DateField("Từ ngày", first == null ? defaultStart : first.start(), false);
        DateField end = new DateField("Đến ngày", first == null ? selected.end() : first.end(), true);

        TextView error = errorView();
        ui.add(content, ui.primary("✓ LƯU LỊCH NHẮC", () -> {
            if (times.minutes.isEmpty()) {
                showError(error, "Hãy thêm ít nhất một giờ uống.");
                return;
            }
            if (week.mask == 0) {
                showError(error, "Hãy chọn ít nhất một ngày trong tuần.");
                return;
            }
            if ((end.value != null && end.value.isBefore(start.value))
                    || (selected.end() != null && start.value.isAfter(selected.end()))
                    || (end.value != null && end.value.isBefore(selected.start()))) {
                showError(error, "Khoảng ngày nhắc phải hợp lệ và nằm trong thời gian dùng thuốc.");
                return;
            }
            long now = System.currentTimeMillis();
            store.recordDue(now);
            List<Long> removed = store.saveRules(selected.id(), times.minutes, week.mask,
                    start.value, end.value, now);
            for (long ruleId : removed) Reminders.cancel(activity, ruleId);
            activity.changePlans();
            activity.open(Page.CABINET);
            activity.message("Đã lưu lịch nhắc");
            activity.maybeAskNotifications();
        }), 16);
        if (!existing.isEmpty()) ui.add(content, ui.danger("HỦY TẤT CẢ LỊCH NHẮC", () -> {
            AlertDialog dialog = new AlertDialog.Builder(activity).setTitle("Hủy lịch nhắc?")
                    .setMessage("Bạn vẫn có thể đặt giờ mới cho " + selected.name() + ".")
                    .setNegativeButton("Quay lại", null)
                    .setPositiveButton("Hủy lịch nhắc", (ignored, which) -> {
                        long now = System.currentTimeMillis();
                        store.recordDue(now);
                        for (long ruleId : store.saveRules(selected.id(), java.util.Collections.emptySet(),
                                week.mask, start.value, end.value, now)) Reminders.cancel(activity, ruleId);
                        activity.open(Page.CABINET);
                        activity.message("Đã hủy lịch nhắc");
                    }).show();
            activity.enlargeDialog(dialog);
        }), 10);
    }

    private void chooseMedicine(List<Medicine> medicines, long selectedId) {
        String[] names = new String[medicines.size()];
        int checked = 0;
        for (int i = 0; i < medicines.size(); i++) {
            Medicine entry = medicines.get(i);
            names[i] = entry.name();
            if (entry.id() == selectedId) checked = i;
        }
        new AlertDialog.Builder(activity).setTitle("Chọn loại thuốc")
                .setSingleChoiceItems(names, checked, (dialog, which) -> {
                    dialog.dismiss();
                    if (medicines.get(which).id() != selectedId) activity.openPlan(medicines.get(which).id());
                }).setNegativeButton("Đóng", null).show();
    }

    private TextView errorView() {
        TextView error = ui.text(content, "", 18, RED, true, 12);
        error.setBackground(ui.box(PALE_RED, 0, 13));
        error.setPadding(ui.dp(12), ui.dp(10), ui.dp(12), ui.dp(10));
        error.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_ASSERTIVE);
        error.setVisibility(View.GONE);
        return error;
    }

    private void showError(TextView error, String message) {
        error.setText(message);
        error.setVisibility(View.VISIBLE);
    }

    private final class DateField {
        private LocalDate value;
        private final Button button;

        DateField(String label, LocalDate initial, boolean optional) {
            value = initial;
            ui.text(content, label, 19, INK, true, 13);
            LinearLayout row = ui.row(content, 6);
            button = ui.secondary(date(value), () -> activity.pickDate(value, chosen -> {
                value = chosen;
                update(label);
            }));
            ui.cell(row, button, 0);
            if (optional) {
                Button clear = ui.secondary("Bỏ ngày", () -> {
                    value = null;
                    update(label);
                });
                clear.setContentDescription("Bỏ " + label.toLowerCase(VI));
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
                params.setMarginStart(ui.dp(8));
                row.addView(clear, params);
            }
            update(label);
        }

        private void update(String label) {
            button.setText(date(value));
            button.setContentDescription(label + ", " + date(value));
        }
    }

    private final class TimeFields {
        private final TreeSet<Integer> minutes = new TreeSet<>();
        private final LinearLayout list;
        private final TextView hours;
        private final TextView mins;
        private final Button addTime;
        private int hour;
        private int minute;

        TimeFields(List<Rule> existing) {
            for (Rule rule : existing) minutes.add(rule.minute());
            LocalTime initial = minutes.isEmpty() ? LocalTime.now().plusMinutes(2)
                    : LocalTime.of(minutes.first() / 60, minutes.first() % 60);
            hour = initial.getHour();
            minute = initial.getMinute();

            LinearLayout card = ui.card(content, PALE_BLUE, 0);
            LinearLayout columns = ui.row(card, 0);
            hours = timeColumn(columns, true, 0);
            mins = timeColumn(columns, false, 12);
            addTime = ui.secondary("", () -> {
                int latest = hour * 60 + minute;
                if (!minutes.add(latest)) activity.message("Giờ này đã có trong lịch");
                renderList();
            });
            ui.add(card, addTime, 12);
            list = new LinearLayout(activity);
            list.setOrientation(LinearLayout.VERTICAL);
            ui.add(card, list, 5);
            display();
            renderList();
        }

        private TextView timeColumn(LinearLayout columns, boolean isHour, int gap) {
            LinearLayout column = new LinearLayout(activity);
            column.setOrientation(LinearLayout.VERTICAL);
            ui.cell(columns, column, gap);
            String name = isHour ? "giờ" : "phút";
            Button plus = ui.secondary("+", () -> adjust(isHour, 1));
            plus.setContentDescription("Tăng " + name);
            ui.add(column, plus, 0);
            TextView value = ui.text(column, "", 34, BLUE, true, 4);
            value.setGravity(Gravity.CENTER);
            value.setMinHeight(ui.dp(54));
            value.setOnClickListener(view -> new TimePickerDialog(activity, (picker, h, m) -> {
                hour = h;
                minute = m;
                display();
            }, hour, minute, true).show());
            TextView unit = ui.text(column, isHour ? "GIỜ" : "PHÚT", 16, INK, true, 0);
            unit.setGravity(Gravity.CENTER);
            Button minus = ui.secondary("−", () -> adjust(isHour, -1));
            minus.setContentDescription("Giảm " + name);
            ui.add(column, minus, 5);
            return value;
        }

        private void adjust(boolean isHour, int step) {
            if (isHour) hour = Math.floorMod(hour + step, 24);
            else minute = Math.floorMod(minute + step, 60);
            display();
        }

        private void display() {
            hours.setText(String.format(VI, "%02d", hour));
            hours.setContentDescription(hour + " giờ. Mở bộ chọn thời gian");
            mins.setText(String.format(VI, "%02d", minute));
            mins.setContentDescription(minute + " phút. Mở bộ chọn thời gian");
            addTime.setText(activity.getString(R.string.add_dose_time, time(hour * 60 + minute)));
        }

        private void renderList() {
            list.removeAllViews();
            ui.text(list, minutes.isEmpty() ? "Chưa chọn giờ uống"
                    : "Đã chọn " + minutes.size() + " giờ uống", 18, INK, true, 5);
            for (int entry : new ArrayList<>(minutes)) {
                LinearLayout row = ui.row(list, 4);
                ui.cell(row, ui.label("◷ " + time(entry), 20, BLUE, true), 0);
                Button remove = ui.danger("Xóa", () -> {
                    minutes.remove(entry);
                    renderList();
                });
                remove.setContentDescription("Xóa giờ " + time(entry));
                row.addView(remove);
            }
        }
    }

    private final class WeekFields {
        private final LinearLayout controls;
        private int mask;

        WeekFields(int mask) {
            this.mask = mask;
            controls = new LinearLayout(activity);
            controls.setOrientation(LinearLayout.VERTICAL);
            ui.add(content, controls, 4);
            render();
        }

        private void render() {
            controls.removeAllViews();
            LinearLayout row = null;
            for (int i = 0; i < DAYS.length; i++) {
                if (i == 0 || i == 4) row = ui.row(controls, 7);
                int flag = 1 << i;
                boolean selected = (mask & flag) != 0;
                Button button = ui.choice(DAYS[i], selected, () -> {
                    mask ^= flag;
                    render();
                });
                button.setContentDescription(DAY_NAMES[i]);
                button.setSelected(selected);
                ui.cell(row, button, i == 0 || i == 4 ? 0 : 7);
            }
        }
    }
}
