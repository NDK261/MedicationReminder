package vn.medremind.app;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

final class Ui {
    static final int INK = 0xff111c2d;
    static final int MUTED = 0xff465365;
    static final int BLUE = 0xff006990;
    static final int PALE_BLUE = 0xffe6f4fb;
    static final int GREEN = 0xff087253;
    static final int PALE_GREEN = 0xffdcf5e9;
    static final int RED = 0xffa42632;
    static final int PALE_RED = 0xffffedf0;
    static final int BORDER = 0xffc7d0db;
    static final int SURFACE = Color.WHITE;

    private final Activity context;

    Ui(Activity context) {
        this.context = context;
    }

    int dp(int value) {
        return Math.round(context.getResources().getDisplayMetrics().density * value);
    }

    GradientDrawable box(int color, int stroke, int radius) {
        GradientDrawable background = new GradientDrawable();
        background.setColor(color);
        background.setCornerRadius(dp(radius));
        if (stroke != 0) background.setStroke(dp(1), stroke);
        return background;
    }

    void add(LinearLayout parent, View view, int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(top);
        parent.addView(view, params);
    }

    LinearLayout row(LinearLayout parent, int top) {
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        add(parent, row, top);
        return row;
    }

    void cell(LinearLayout row, View view, int gap) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1f);
        params.setMarginStart(dp(gap));
        row.addView(view, params);
    }

    TextView label(String value, int size, int color, boolean bold) {
        TextView view = new TextView(context);
        view.setText(value);
        view.setTextColor(color);
        view.setTextSize(size);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return view;
    }

    TextView text(LinearLayout parent, String value, int size, int color, boolean bold, int top) {
        TextView view = label(value, size, color, bold);
        add(parent, view, top);
        return view;
    }

    void header(LinearLayout parent, String title, String subtitle) {
        TextView heading = text(parent, title, 31, INK, true, 0);
        if (android.os.Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
        if (subtitle != null) text(parent, subtitle, 18, MUTED, false, 4);
    }

    void section(LinearLayout parent, String title) {
        text(parent, title, 20, INK, true, 18);
    }

    LinearLayout card(LinearLayout parent, int color, int stroke) {
        LinearLayout card = (LinearLayout) context.getLayoutInflater()
                .inflate(R.layout.view_card, parent, false);
        card.setBackground(box(color, stroke, 19));
        add(parent, card, 13);
        return card;
    }

    Button button(String label, int fill, int ink, int stroke, int height, Runnable action) {
        Button button = new Button(context);
        button.setAllCaps(false);
        button.setMinHeight(dp(height));
        button.setMinimumHeight(dp(height));
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setPadding(dp(9), dp(8), dp(9), dp(8));
        button.setText(label);
        button.setTextColor(ink);
        button.setTextSize(18);
        button.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        button.setGravity(Gravity.CENTER);
        button.setStateListAnimator(null);
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x26006990),
                box(fill, stroke, 13), null));
        button.setOnClickListener(view -> action.run());
        return button;
    }

    Button primary(String label, Runnable action) {
        return button(label, BLUE, Color.WHITE, 0, 60, action);
    }

    Button secondary(String label, Runnable action) {
        return button(label, SURFACE, BLUE, BORDER, 54, action);
    }

    Button choice(String label, boolean selected, Runnable action) {
        return button(label, selected ? PALE_BLUE : SURFACE, selected ? BLUE : INK,
                selected ? BLUE : BORDER, 54, action);
    }

    Button danger(String label, Runnable action) {
        return button(label, PALE_RED, RED, 0, 54, action);
    }

    EditText field(LinearLayout parent, String title, String hint, String value, boolean multiline) {
        ViewGroup field = (ViewGroup) context.getLayoutInflater()
                .inflate(R.layout.view_field, parent, false);
        TextView label = field.findViewById(R.id.field_label);
        EditText input = field.findViewById(R.id.field_input);
        input.setId(View.generateViewId());
        label.setText(title);
        label.setLabelFor(input.getId());
        input.setBackground(box(SURFACE, BORDER, 13));
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                | (multiline ? InputType.TYPE_TEXT_FLAG_MULTI_LINE : 0));
        input.setHint(hint);
        input.setText(value);
        add(parent, field, 15);
        return input;
    }

    void empty(LinearLayout parent, String title, String description) {
        LinearLayout card = card(parent, SURFACE, BORDER);
        text(card, title, 23, INK, true, 0);
        text(card, description, 18, MUTED, false, 8);
    }
}
