package vn.medremind.app;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.app.NotificationManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Insets;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.style.RelativeSizeSpan;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;

import static vn.medremind.app.Plans.*;
import static vn.medremind.app.Ui.*;

public final class MainActivity extends Activity {
    enum Page { WELCOME, TODAY, CABINET, MEDICINE, PLAN, HISTORY, SETTINGS }

    private static final int NOTIFICATION_ACCESS = 11;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable refreshToday = new Runnable() {
        @Override public void run() {
            if (page == Page.TODAY && getWindow().getDecorView().hasWindowFocus()) {
                store.recordDue(System.currentTimeMillis());
                refreshInPlace();
            }
            handler.postDelayed(this, 30_000);
        }
    };

    Store store;
    Ui ui;
    LinearLayout content;
    private FrameLayout fixedHeader;
    private LinearLayout navigation;
    private ScrollView scroll;
    private Page page;
    private Page returnFromWelcome = Page.TODAY;
    private Page formReturn = Page.CABINET;
    private long selectedMedicine;
    private boolean hadExactAccess;
    private boolean requestedNotificationAccess;
    private int historyStatus = -1;
    private LocalDate historyDay;
    private MediaPlayer preview;
    private OnBackInvokedCallback platformBack;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_main);
        store = new Store(this);
        ui = new Ui(this);
        content = findViewById(R.id.content);
        fixedHeader = findViewById(R.id.fixed_header);
        navigation = findViewById(R.id.navigation);
        scroll = findViewById(R.id.scroll);
        applyInsets();

        boolean started = Reminders.preferences(this).getBoolean("started", false);
        page = started ? Page.TODAY : Page.WELCOME;
        if (state != null) {
            page = Page.valueOf(state.getString("page", page.name()));
            if (page == Page.MEDICINE || page == Page.PLAN) page = Page.CABINET;
        }
        hadExactAccess = Reminders.exact(this);
        store.recordDue(System.currentTimeMillis());
        Reminders.scheduleAll(this, store);
        render();
        acceptNotification(getIntent());
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        acceptNotification(intent);
    }

    @Override protected void onResume() {
        super.onResume();
        store.recordDue(System.currentTimeMillis());
        if (hadExactAccess != Reminders.exact(this)) {
            hadExactAccess = Reminders.exact(this);
            Reminders.scheduleAll(this, store);
        }
        if (page == Page.TODAY || page == Page.SETTINGS || page == Page.HISTORY) refreshInPlace();
        handler.postDelayed(refreshToday, 30_000);
    }

    @Override protected void onPause() {
        handler.removeCallbacks(refreshToday);
        stopPreview();
        super.onPause();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("page", page.name());
    }

    @Override protected void onDestroy() {
        store.close();
        if (Build.VERSION.SDK_INT >= 33 && platformBack != null) {
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(platformBack);
        }
        super.onDestroy();
    }

    private boolean handlesBack() {
        return switch (page) {
            case TODAY -> false;
            case WELCOME -> Reminders.preferences(this).getBoolean("started", false);
            default -> true;
        };
    }

    private void navigateBack() {
        switch (page) {
            case MEDICINE, PLAN -> open(formReturn);
            case WELCOME -> open(returnFromWelcome);
            default -> open(Page.TODAY);
        }
    }

    // Android 12 and earlier deliver Back through Activity.onBackPressed().
    @SuppressLint("GestureBackNavigation")
    @Override public void onBackPressed() {
        if (Build.VERSION.SDK_INT < 33 && handlesBack()) navigateBack();
        else super.onBackPressed();
    }

    private void updateBackCallback() {
        if (Build.VERSION.SDK_INT < 33) return;
        if (handlesBack() && platformBack == null) {
            platformBack = this::navigateBack;
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT, platformBack);
        } else if (!handlesBack() && platformBack != null) {
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(platformBack);
            platformBack = null;
        }
    }

    void open(Page destination) {
        hideKeyboard();
        stopPreview();
        page = destination;
        scroll.scrollTo(0, 0);
        render();
    }

    void openPlan(long medicineId) {
        formReturn = Page.CABINET;
        selectedMedicine = medicineId;
        open(Page.PLAN);
    }

    void changePlans() {
        Reminders.scheduleAll(this, store);
    }

    void maybeAskNotifications() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                && !Reminders.preferences(this).getBoolean("asked_notification", false)) {
            Reminders.preferences(this).edit().putBoolean("asked_notification", true).apply();
            requestedNotificationAccess = true;
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, NOTIFICATION_ACCESS);
        }
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == NOTIFICATION_ACCESS && requestedNotificationAccess) {
            requestedNotificationAccess = false;
            if (page == Page.SETTINGS || page == Page.TODAY) refreshInPlace();
        }
    }

    void message(String value) {
        Toast.makeText(this, value, Toast.LENGTH_SHORT).show();
    }

    void refreshInPlace() {
        int position = scroll.getScrollY();
        render();
        scroll.post(() -> scroll.scrollTo(0, position));
    }

    private void applyInsets() {
        View root = findViewById(R.id.root);
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            getWindow().getInsetsController().setSystemBarsAppearance(
                    android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                            | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
                    android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                            | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
            root.setOnApplyWindowInsetsListener((view, insets) -> {
                Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                Insets keyboard = insets.getInsets(WindowInsets.Type.ime());
                view.setPadding(bars.left, bars.top, bars.right, Math.max(bars.bottom, keyboard.bottom));
                return insets;
            });
            root.requestApplyInsets();
        } else {
            getWindow().setStatusBarColor(0xfff5f7f9);
            getWindow().setNavigationBarColor(0xfff5f7f9);
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                    | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        }
    }

    private void render() {
        updateBackCallback();
        content.removeAllViews();
        fixedHeader.removeAllViews();
        fixedHeader.setVisibility(View.GONE);
        navigation.removeAllViews();
        boolean showNavigation = page == Page.TODAY || page == Page.CABINET
                || page == Page.HISTORY || page == Page.SETTINGS;
        navigation.setVisibility(showNavigation ? View.VISIBLE : View.GONE);
        if (showNavigation) navigation();
        switch (page) {
            case WELCOME -> welcome();
            case TODAY -> today();
            case CABINET -> cabinet();
            case MEDICINE -> new FormScreens(this).medicine(selectedMedicine, formReturn);
            case PLAN -> new FormScreens(this).plan(selectedMedicine);
            case HISTORY -> history();
            case SETTINGS -> settings();
        }
    }

    private void navigation() {
        String[] icons = {"⌂", "✚", "◷", "⚙"};
        String[] labels = {"Hôm nay", "Tủ thuốc", "Lịch sử", "Cài đặt"};
        Page[] destinations = {Page.TODAY, Page.CABINET, Page.HISTORY, Page.SETTINGS};
        navigation.setPadding(ui.dp(6), ui.dp(6), ui.dp(6), ui.dp(6));
        for (int i = 0; i < icons.length; i++) {
            Page destination = destinations[i];
            boolean active = page == destination;

            String icon = icons[i];
            String label = labels[i];
            String fullText = icon + "\n" + label;
            SpannableString spannable = new SpannableString(fullText);
            spannable.setSpan(new RelativeSizeSpan(1.45f), 0, icon.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);

            Button nav = ui.button("", active ? PALE_BLUE : SURFACE,
                    active ? BLUE : MUTED, 0, 66, () -> open(destination));
            nav.setText(spannable);
            nav.setSelected(active);
            nav.setContentDescription(label);
            nav.setTextSize(14);
            nav.setLineSpacing(ui.dp(2), 1.0f);
            nav.setPadding(0, ui.dp(6), 0, ui.dp(6));
            ui.cell(navigation, nav, i == 0 ? 0 : 3);
        }
    }

    private void welcome() {
        View layout = getLayoutInflater().inflate(R.layout.screen_welcome, content, false);
        content.addView(layout, new LinearLayout.LayoutParams(-1, -1));
        LinearLayout buttons = layout.findViewById(R.id.welcome_actions);
        ui.add(buttons, ui.primary("BẮT ĐẦU SỬ DỤNG", () -> {
            Reminders.preferences(this).edit().putBoolean("started", true).apply();
            open(Page.TODAY);
        }), 0);
    }

    private void today() {
        LocalDate day = LocalDate.now();
        List<Dose> doses = store.today(day);
        long taken = doses.stream().filter(dose -> dose.status() == TAKEN).count();
        long pending = doses.stream().filter(dose -> dose.status() == PENDING).count();

        LinearLayout summary = new LinearLayout(this);
        summary.setOrientation(LinearLayout.VERTICAL);
        summary.setPadding(ui.dp(16), ui.dp(8), ui.dp(16), ui.dp(8));
        fixedHeader.addView(summary);
        fixedHeader.setVisibility(View.VISIBLE);
        ui.header(summary, "Hôm nay", day.format(DateTimeFormatter.ofPattern("EEEE, dd/MM/uuuu", VI)));
        LinearLayout count = ui.card(summary, PALE_BLUE, 0);
        ui.text(count, "Hôm nay bạn có " + doses.size() + " lần uống thuốc", 22, INK, true, 0);
        ui.text(count, "✓ Đã uống " + taken + "     ◷ Còn lại " + pending, 18, BLUE, true, 6);

        ui.add(summary, ui.primary("+ THÊM THUỐC MỚI", () -> editMedicine(0, Page.TODAY)), 12);
        if (doses.isEmpty()) {
            ui.empty(content, "Chưa có lịch hôm nay", "Thêm thuốc và đặt giờ để bắt đầu.");
            return;
        }
        for (Dose dose : doses) doseCard(dose, false);
    }

    private void cabinet() {
        List<Medicine> medicines = store.medicines();
        ui.header(content, "Tủ thuốc của tôi", "Đang có " + medicines.size() + " loại thuốc");
        ui.add(content, ui.primary("+ THÊM THUỐC MỚI", () -> editMedicine(0, Page.CABINET)), 13);
        if (medicines.isEmpty()) {
            ui.empty(content, "Tủ thuốc đang trống", "Thuốc bạn thêm sẽ xuất hiện ở đây.");
            return;
        }
        for (Medicine medicine : medicines) {
            List<Rule> rules = store.rules(medicine.id());
            LinearLayout card = ui.card(content, SURFACE, BORDER);
            LinearLayout top = ui.row(card, 0);
            ui.cell(top, ui.label(medicine.active() ? "● Đang dùng" : "Ⅱ Đang tạm ngừng",
                    17, medicine.active() ? GREEN : MUTED, true), 0);
            top.addView(ui.secondary("◷ Đặt giờ", () -> openPlan(medicine.id())));
            ui.text(card, medicine.name(), 23, INK, true, 9);
            if (!medicine.note().isEmpty()) ui.text(card, "Ghi chú  " + medicine.note(), 18, MUTED, false, 5);
            ui.text(card, "Giờ uống  " + times(rules), 18, BLUE, true, 7);
            LinearLayout first = ui.row(card, 12);
            ui.cell(first, ui.secondary("Xem chi tiết", () -> medicineDetails(medicine, rules)), 0);
            ui.cell(first, ui.secondary("Sửa thuốc", () -> editMedicine(medicine.id(), Page.CABINET)), 8);
            LinearLayout second = ui.row(card, 8);
            ui.cell(second, ui.secondary(medicine.active() ? "Tạm ngừng" : "Tiếp tục", () -> {
                long now = System.currentTimeMillis();
                store.recordDue(now);
                store.setActive(medicine.id(), !medicine.active(), now);
                changePlans();
                refreshInPlace();
            }), 0);
            ui.cell(second, ui.danger("Xóa thuốc", () -> deleteMedicine(medicine, rules)), 8);
        }
    }

    private void editMedicine(long id, Page back) {
        formReturn = back;
        selectedMedicine = id;
        open(Page.MEDICINE);
    }

    private void medicineDetails(Medicine medicine, List<Rule> rules) {
        String details = "Ghi chú\n" + orEmpty(medicine.note())
                + "\n\nHướng dẫn sử dụng\n" + orEmpty(medicine.instructions())
                + "\n\nNgày bắt đầu  " + date(medicine.start())
                + "\nNgày kết thúc  " + date(medicine.end())
                + "\n\nGiờ uống  " + times(rules)
                + "\n\n" + (medicine.active() ? "Đang dùng" : "Đang tạm ngừng");
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(medicine.name()).setMessage(details)
                .setPositiveButton("Đóng", null).setNeutralButton("Đặt giờ",
                        (ignored, which) -> openPlan(medicine.id())).show();
        enlargeDialog(dialog);
    }

    private void deleteMedicine(Medicine medicine, List<Rule> rules) {
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Xóa thuốc?")
                .setMessage("Lịch nhắc của " + medicine.name() + " sẽ bị xóa. Các lần đã ghi vào lịch sử vẫn được lưu.")
                .setNegativeButton("Quay lại", null)
                .setPositiveButton("Xóa thuốc", (ignored, which) -> {
                    store.recordDue(System.currentTimeMillis());
                    store.delete(medicine.id());
                    for (Rule rule : rules) Reminders.cancel(this, rule.id());
                    refreshInPlace();
                }).show();
        enlargeDialog(dialog);
    }

    private String times(List<Rule> rules) {
        if (rules.isEmpty()) return "Chưa đặt giờ";
        StringBuilder result = new StringBuilder();
        for (Rule rule : rules) {
            if (result.length() > 0) result.append(", ");
            result.append(time(rule.minute()));
        }
        return result.toString();
    }

    private void history() {
        ui.header(content, "Lịch sử uống thuốc", "Xem lại các lần nhắc theo ngày");
        LinearLayout first = ui.row(content, 12);
        historyFilter(first, "Tất cả", -1, 0);
        historyFilter(first, "✓ Đã uống", TAKEN, 8);
        LinearLayout second = ui.row(content, 8);
        historyFilter(second, "✕ Đã bỏ qua", SKIPPED, 0);
        historyFilter(second, "◷ Chưa uống", PENDING, 8);

        LinearLayout dates = ui.row(content, 8);
        ui.cell(dates, ui.secondary(historyDay == null ? "Lọc theo ngày" : date(historyDay),
                () -> pickDate(historyDay, selected -> {
                    historyDay = selected;
                    render();
                })), 0);
        if (historyDay != null) ui.cell(dates, ui.secondary("Mọi ngày", () -> {
            historyDay = null;
            render();
        }), 8);

        boolean found = false;
        for (Dose dose : store.history(historyDay)) {
            if (historyStatus >= 0 && dose.status() != historyStatus) continue;
            found = true;
            doseCard(dose, true);
        }
        if (!found) ui.empty(content, "Chưa có kết quả", "Các lần nhắc phù hợp sẽ xuất hiện ở đây.");
    }

    private void historyFilter(LinearLayout row, String title, int filter, int gap) {
        Button button = ui.choice(title, filter == historyStatus, () -> {
            historyStatus = filter;
            render();
        });
        button.setSelected(filter == historyStatus);
        ui.cell(row, button, gap);
    }

    private void doseCard(Dose dose, boolean history) {
        LinearLayout card = ui.card(content, SURFACE, BORDER);
        String timeLabel = time(dose.minute());
        if (history) {
            ui.text(card, date(dose.day()), 18, MUTED, true, 0);
        } else {
            int hour = dose.minute() / 60;
            String period = hour < 11 ? "Buổi sáng" : hour < 14 ? "Buổi trưa"
                    : hour < 18 ? "Buổi chiều" : "Buổi tối";
            timeLabel += "  " + period;
        }
        LinearLayout top = ui.row(card, history ? 8 : 0);
        ui.cell(top, ui.label(timeLabel, 19, BLUE, true), 0);
        TextView badge = ui.label(status(dose.status()), 16, statusColor(dose), true);
        badge.setPadding(ui.dp(8), ui.dp(5), ui.dp(8), ui.dp(5));
        badge.setBackground(ui.box(statusFill(dose), 0, 11));
        top.addView(badge);
        ui.text(card, dose.name(), 23, INK, true, 8);
        if (!dose.note().isEmpty()) ui.text(card, dose.note(), 18, MUTED, false, 5);
        if (!dose.instructions().isEmpty()) ui.text(card, dose.instructions(), 18, MUTED, false, 4);
        if (dose.status() == TAKEN && dose.actionAt() > 0) {
            ui.text(card, "✓ Đã uống lúc " + actionTime(dose.actionAt()), 18, GREEN, true, 8);
        }
        if (!history && dose.status() == PENDING) {
            ui.add(card, ui.button("✓ ĐÃ UỐNG THUỐC", GREEN, SURFACE, 0, 58,
                    () -> applyStatus(dose, TAKEN)), 12);
            ui.add(card, ui.secondary("Bỏ qua", () -> applyStatus(dose, SKIPPED)), 7);
        } else {
            ui.add(card, ui.secondary("Cập nhật trạng thái", () -> statusDialog(dose)), 10);
        }
    }

    private int statusColor(Dose dose) {
        return dose.status() == TAKEN ? GREEN : dose.status() == SKIPPED ? RED : BLUE;
    }

    private int statusFill(Dose dose) {
        return dose.status() == TAKEN ? PALE_GREEN : dose.status() == SKIPPED ? PALE_RED : PALE_BLUE;
    }

    private void statusDialog(Dose dose) {
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(dose.name())
                .setSingleChoiceItems(new String[]{"Chưa uống", "Đã uống thuốc", "Bỏ qua"},
                        dose.status(), (choice, which) -> {
                            choice.dismiss();
                            applyStatus(dose, which);
                        }).setNegativeButton("Đóng", null).show();
        enlargeDialog(dialog);
    }

    private void applyStatus(Dose dose, int status) {
        store.setStatus(dose, status);
        Reminders.clear(this, dose.key());
        message("Đã lưu trạng thái");
        refreshInPlace();
    }

    private void acceptNotification(Intent intent) {
        if (intent == null) return;
        String key = intent.getStringExtra(Reminders.EXTRA_DOSE);
        if (key == null) return;
        intent.removeExtra(Reminders.EXTRA_DOSE);
        Dose dose = store.savedDose(key);
        if (dose == null) return;
        historyDay = dose.day();
        historyStatus = -1;
        open(Page.HISTORY);
        statusDialog(dose);
    }

    private void settings() {
        ui.header(content, "Cài đặt", "Tùy chỉnh chuông báo và thông tin");
        LinearLayout enable = ui.card(content, SURFACE, BORDER);
        Switch toggle = new Switch(this);
        toggle.setText(R.string.notification_toggle);
        toggle.setTextSize(21);
        toggle.setTextColor(INK);
        toggle.setMinHeight(ui.dp(58));
        toggle.setSwitchPadding(ui.dp(10));
        toggle.setChecked(Reminders.enabled(this));
        ui.add(enable, toggle, 0);
        ui.text(enable, toggle.isChecked() ? "Đang BẬT" : "Đang TẮT", 18,
                toggle.isChecked() ? GREEN : MUTED, true, 0);
        toggle.setOnCheckedChangeListener((view, checked) -> {
            Reminders.preferences(this).edit().putBoolean("enabled", checked).apply();
            changePlans();
            if (!checked) getSystemService(NotificationManager.class).cancelAll();
            refreshInPlace();
            if (checked) maybeAskNotifications();
        });

        LinearLayout tones = ui.card(content, SURFACE, BORDER);
        ui.text(tones, "Âm thanh chuông", 23, INK, true, 0);
        int selected = Reminders.tone(this);
        for (int i = 0; i < Reminders.TONE_NAMES.length; i++) {
            int tone = i;
            Button choice = ui.choice((i == selected ? "● " : "○ ") + Reminders.TONE_NAMES[i],
                    i == selected, () -> {
                        stopPreview();
                        Reminders.preferences(this).edit().putInt("tone", tone).apply();
                        refreshInPlace();
                    });
            choice.setSelected(i == selected);
            ui.add(tones, choice, 8);
        }
        ui.add(tones, ui.primary("Nghe thử chuông", this::playPreview), 12);

        LinearLayout permissions = ui.card(content, SURFACE, BORDER);
        ui.text(permissions, "Quyền thông báo", 23, INK, true, 0);
        boolean allowed = Reminders.notificationsAllowed(this);
        ui.text(permissions, allowed ? "✓ Đã cho phép" : "Chưa cho phép", 18, allowed ? GREEN : RED, true, 7);
        ui.add(permissions, ui.secondary("Kiểm tra / Đổi quyền thông báo", () ->
                startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()))), 10);
        ui.text(permissions, "Nhắc đúng giờ", 21, INK, true, 15);
        boolean exact = Reminders.exact(this);
        ui.text(permissions, exact ? "✓ Đã cho phép" : "Chưa cho phép. Android có thể báo trễ.",
                18, exact ? GREEN : RED, false, 5);
        if (Build.VERSION.SDK_INT >= 31) ui.add(permissions,
                ui.secondary("Đổi quyền nhắc đúng giờ", () ->
                        startActivity(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                                Uri.parse("package:" + getPackageName())))), 10);

        LinearLayout info = ui.card(content, SURFACE, BORDER);
        ui.text(info, "Thông tin ứng dụng", 23, INK, true, 0);
        ui.text(info, "Nhắc Uống Thuốc (MedRemind)\nPhiên bản 1.0.0", 18, MUTED, false, 8);
        ui.add(info, ui.secondary("Xem lại màn hình chào", () -> {
            returnFromWelcome = Page.SETTINGS;
            open(Page.WELCOME);
        }), 10);
    }

    private void playPreview() {
        stopPreview();
        try {
            preview = new MediaPlayer();
            preview.setAudioAttributes(Reminders.AUDIO);
            preview.setDataSource(this, Reminders.sound(this, Reminders.tone(this)));
            preview.setOnCompletionListener(player -> stopPreview());
            preview.prepare();
            preview.start();
        } catch (java.io.IOException | RuntimeException failure) {
            stopPreview();
            message("Không thể phát âm thanh");
        }
    }

    private void stopPreview() {
        if (preview == null) return;
        preview.release();
        preview = null;
    }

    void pickDate(LocalDate value, java.util.function.Consumer<LocalDate> picked) {
        LocalDate day = value == null ? LocalDate.now() : value;
        new DatePickerDialog(this, (picker, year, month, date) ->
                picked.accept(LocalDate.of(year, month + 1, date)),
                day.getYear(), day.getMonthValue() - 1, day.getDayOfMonth()).show();
    }

    void hideKeyboard() {
        getSystemService(InputMethodManager.class).hideSoftInputFromWindow(content.getWindowToken(), 0);
        content.requestFocus();
    }

    void enlargeDialog(AlertDialog dialog) {
        TextView message = dialog.findViewById(android.R.id.message);
        if (message != null) message.setTextSize(19);
        for (int index : new int[]{AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEGATIVE,
                AlertDialog.BUTTON_NEUTRAL}) {
            Button button = dialog.getButton(index);
            if (button != null) button.setTextSize(16);
        }
    }

    private String orEmpty(String value) {
        return value.isEmpty() ? "Không có" : value;
    }
}
