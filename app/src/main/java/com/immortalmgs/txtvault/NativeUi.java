package com.immortalmgs.txtvault;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Small native-view helpers keep the interface consistent in both themes. */
final class NativeUi {
    private NativeUi() {}

    static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    static int color(Context context, boolean dark, String light, String darkValue) {
        return Color.parseColor(dark ? darkValue : light);
    }

    static GradientDrawable box(Context context, int radius, int fill, int stroke, int strokeWidth) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fill);
        drawable.setCornerRadius(dp(context, radius));
        drawable.setStroke(dp(context, strokeWidth), stroke);
        return drawable;
    }

    static TextView text(Context context, String value, float size, int color) {
        TextView view = new TextView(context);
        view.setText(value == null ? "" : value);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setTextIsSelectable(false);
        view.setLongClickable(false);
        return view;
    }

    static EditText input(Context context, String hint, boolean dark, boolean multiline) {
        EditText view = new EditText(context);
        view.setHint(hint);
        view.setTextSize(16);
        view.setTextColor(NativeUi.color(context, dark, "#0F172A", "#E2E8F0"));
        view.setHintTextColor(NativeUi.color(context, dark, "#94A3B8", "#8291A7"));
        view.setBackground(box(context, 12,
                NativeUi.color(context, dark, "#FFFFFF", "#0F172A"),
                NativeUi.color(context, dark, "#CBD5E1", "#334155"), 1));
        view.setPadding(dp(context, 14), dp(context, 12), dp(context, 14), dp(context, 12));
        view.setSingleLine(!multiline);
        view.setMinLines(multiline ? 3 : 1);
        return view;
    }

    static Button button(Context context, String label, boolean primary, boolean dark) {
        Button view = new Button(context);
        view.setText(label);
        view.setAllCaps(false);
        view.setTextSize(14);
        view.setTextColor(primary ? Color.WHITE : NativeUi.color(context, dark, "#1D4ED8", "#93C5FD"));
        view.setBackground(box(context, 12,
                primary ? NativeUi.color(context, dark, "#2563EB", "#2563EB")
                        : NativeUi.color(context, dark, "#EFF6FF", "#172554"),
                primary ? NativeUi.color(context, dark, "#2563EB", "#2563EB")
                        : NativeUi.color(context, dark, "#BFDBFE", "#294466"), 1));
        view.setPadding(dp(context, 14), dp(context, 10), dp(context, 14), dp(context, 10));
        view.setMinHeight(dp(context, 44));
        return view;
    }

    static LinearLayout column(Context context) {
        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    static LinearLayout row(Context context) {
        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.HORIZONTAL);
        layout.setGravity(Gravity.CENTER_VERTICAL);
        return layout;
    }

    static void padding(Context context, View view, int horizontal, int vertical) {
        view.setPadding(dp(context, horizontal), dp(context, vertical),
                dp(context, horizontal), dp(context, vertical));
    }

    static void margins(Context context, View view, int left, int top, int right, int bottom) {
        ViewGroup.MarginLayoutParams params = (ViewGroup.MarginLayoutParams) view.getLayoutParams();
        if (params != null) params.setMargins(dp(context, left), dp(context, top), dp(context, right), dp(context, bottom));
    }

    static LinearLayout.LayoutParams width(Context context, int width, int height, int weight) {
        return new LinearLayout.LayoutParams(dp(context, width), dp(context, height), weight);
    }
}
