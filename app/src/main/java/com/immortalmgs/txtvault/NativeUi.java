package com.immortalmgs.txtvault;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;
import androidx.core.graphics.drawable.DrawableCompat;

import java.util.Locale;

/** Native-view helpers for the original white-and-blue design. */
final class NativeUi {
    private NativeUi() {}

    static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    static int color(Context context, boolean dark, String light, String darkValue) {
        return Color.parseColor(dark ? darkValue : light);
    }

    static int blue(Context context, boolean dark) {
        return color(context, dark, "#2563EB", "#60A5FA");
    }

    static int primaryText(Context context, boolean dark) {
        return color(context, dark, "#0F172A", "#E2E8F0");
    }

    static int mutedText(Context context, boolean dark) {
        return color(context, dark, "#64748B", "#94A3B8");
    }

    static int subtleText(Context context, boolean dark) {
        return color(context, dark, "#94A3B8", "#8291A7");
    }

    static int cardBackground(Context context, boolean dark) {
        return color(context, dark, "#FFFFFF", "#111C33");
    }

    static int blueSurface(Context context, boolean dark) {
        return color(context, dark, "#F0F7FF", "#111C33");
    }

    static int blueSurfaceStrong(Context context, boolean dark) {
        return color(context, dark, "#EFF6FF", "#172554");
    }

    static int border(Context context, boolean dark) {
        return color(context, dark, "#E2E8F0", "#334155");
    }

    static int blueBorder(Context context, boolean dark) {
        return color(context, dark, "#D6E6FF", "#294466");
    }

    static GradientDrawable box(Context context, int radius, int fill, int stroke, int strokeWidth) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fill);
        drawable.setCornerRadius(dp(context, radius));
        if (strokeWidth > 0) drawable.setStroke(dp(context, strokeWidth), stroke);
        return drawable;
    }

    static GradientDrawable pill(Context context, int fill, int stroke, int strokeWidth) {
        return box(context, 999, fill, stroke, strokeWidth);
    }

    static GradientDrawable dashedBox(Context context, int radius, int fill, int stroke,
                                      int strokeWidth) {
        GradientDrawable drawable = box(context, radius, fill, stroke, 0);
        drawable.setStroke(dp(context, strokeWidth), stroke, dp(context, 8), dp(context, 5));
        return drawable;
    }

    static TextView text(Context context, String value, float size, int color) {
        TextView view = new TextView(context);
        view.setText(value == null ? "" : value);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setTextIsSelectable(false);
        view.setLongClickable(false);
        view.setIncludeFontPadding(false);
        view.setLineSpacing(0, 1.15f);
        return view;
    }

    static EditText input(Context context, String hint, boolean dark, boolean multiline) {
        EditText view = new EditText(context);
        view.setHint(hint);
        view.setTextSize(15);
        view.setTextColor(primaryText(context, dark));
        view.setHintTextColor(subtleText(context, dark));
        view.setBackground(box(context, 12,
                color(context, dark, "#FFFFFF", "#0F172A"), border(context, dark), 1));
        view.setPadding(dp(context, 14), dp(context, 12), dp(context, 14), dp(context, 12));
        view.setSingleLine(!multiline);
        view.setMinLines(multiline ? 3 : 1);
        view.setIncludeFontPadding(false);
        view.setOnFocusChangeListener((v, hasFocus) -> v.setBackground(box(context, 12,
                color(context, dark, "#FFFFFF", "#0F172A"),
                hasFocus ? blue(context, dark) : border(context, dark), hasFocus ? 2 : 1)));
        return view;
    }

    private static StateListDrawable buttonBackground(Context context, int radius, boolean primary,
                                                       boolean dark) {
        int fill = primary ? color(context, dark, "#2563EB", "#2563EB") : blueSurfaceStrong(context, dark);
        int pressedFill = primary ? color(context, dark, "#1D4ED8", "#1D4ED8") : blueSurface(context, dark);
        int stroke = primary ? color(context, dark, "#2563EB", "#2563EB") : blueBorder(context, dark);
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_pressed},
                box(context, radius, pressedFill, stroke, primary ? 0 : 1));
        states.addState(new int[]{}, box(context, radius, fill, stroke, primary ? 0 : 1));
        return states;
    }

    static Button button(Context context, String label, boolean primary, boolean dark) {
        Button view = new Button(context);
        view.setText(label);
        view.setAllCaps(false);
        view.setTextSize(14);
        view.setTypeface(Typeface.DEFAULT_BOLD);
        view.setTextColor(primary ? Color.WHITE : blue(context, dark));
        view.setGravity(Gravity.CENTER);
        view.setBackground(buttonBackground(context, primary ? 999 : 14, primary, dark));
        view.setPadding(dp(context, 16), dp(context, 12), dp(context, 16), dp(context, 12));
        view.setMinWidth(0);
        view.setMinHeight(dp(context, 48));
        view.setElevation(primary ? dp(context, 4) : 0);
        return view;
    }

    static Button buttonWithIcon(Context context, String label, boolean primary, boolean dark, int iconRes) {
        Button view = button(context, label, primary, dark);
        setIcon(view, iconRes, primary ? Color.WHITE : blue(context, dark), 20);
        return view;
    }

    static Button smallButton(Context context, String label, boolean primary, boolean dark) {
        Button view = new Button(context);
        view.setText(label);
        view.setAllCaps(false);
        view.setTextSize(12);
        view.setTypeface(Typeface.DEFAULT_BOLD);
        view.setTextColor(primary ? Color.WHITE : blue(context, dark));
        view.setGravity(Gravity.CENTER);
        view.setBackground(buttonBackground(context, 12, primary, dark));
        view.setPadding(dp(context, 12), dp(context, 8), dp(context, 12), dp(context, 8));
        view.setMinWidth(0);
        view.setMinHeight(dp(context, 40));
        return view;
    }

    /** Compact outlined action used by password and generator controls. */
    static Button outlineButton(Context context, String label, boolean dark, int iconRes) {
        Button view = button(context, label, false, dark);
        view.setTextColor(primaryText(context, dark));
        view.setBackground(box(context, 12, cardBackground(context, dark), blueBorder(context, dark), 1));
        view.setMinHeight(dp(context, 40));
        view.setPadding(dp(context, 12), dp(context, 8), dp(context, 12), dp(context, 8));
        if (iconRes != 0) setIcon(view, iconRes, blue(context, dark), 18);
        return view;
    }

    /** Equal-height Show/Copy style action used inside password panels. */
    static Button passwordAction(Context context, String label, boolean primary, boolean dark, int iconRes) {
        Button view = button(context, label, primary, dark);
        view.setTextSize(13);
        view.setMinHeight(dp(context, 40));
        view.setPadding(dp(context, 8), dp(context, 8), dp(context, 8), dp(context, 8));
        if (primary) {
            view.setBackground(box(context, 10, color(context, dark, "#2563EB", "#2563EB"),
                    color(context, dark, "#2563EB", "#2563EB"), 0));
            setIcon(view, iconRes, Color.WHITE, 18);
        } else {
            view.setTextColor(primaryText(context, dark));
            view.setBackground(box(context, 10, cardBackground(context, dark), blueBorder(context, dark), 1));
            setIcon(view, iconRes, primaryText(context, dark), 18);
        }
        return view;
    }

    static ImageButton iconButton(Context context, int iconRes, int color, String description,
                                  int sizeDp) {
        return iconButton(context, iconRes, color, description, sizeDp, false);
    }

    static ImageButton iconButton(Context context, int iconRes, int color, String description,
                                  int sizeDp, boolean filled) {
        return iconButton(context, iconRes, color, description, sizeDp, filled, false);
    }

    static ImageButton iconButton(Context context, int iconRes, int color, String description,
                                  int sizeDp, boolean filled, boolean dark) {
        ImageButton view = new ImageButton(context);
        Drawable drawable = ContextCompat.getDrawable(context, iconRes);
        if (drawable != null) {
            DrawableCompat.setTint(drawable, color);
            view.setImageDrawable(drawable);
        }
        view.setContentDescription(description);
        view.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        view.setLayoutParams(new ViewGroup.LayoutParams(dp(context, sizeDp), dp(context, sizeDp)));
        view.setPadding(dp(context, 6), dp(context, 6), dp(context, 6), dp(context, 6));
        view.setMinimumWidth(dp(context, sizeDp));
        view.setMinimumHeight(dp(context, sizeDp));
        if (filled) {
            view.setBackground(box(context, sizeDp >= 40 ? 12 : 10,
                    cardBackground(context, dark), border(context, dark), 1));
        } else {
            view.setBackground(box(context, 10, Color.TRANSPARENT, Color.TRANSPARENT, 0));
        }
        return view;
    }

    static ImageView iconView(Context context, int iconRes, int color, int sizeDp) {
        ImageView view = new ImageView(context);
        Drawable drawable = ContextCompat.getDrawable(context, iconRes);
        if (drawable != null) {
            DrawableCompat.setTint(drawable, color);
            view.setImageDrawable(drawable);
        }
        int size = dp(context, sizeDp);
        view.setLayoutParams(new ViewGroup.LayoutParams(size, size));
        view.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        return view;
    }

    static void setIcon(TextView view, int iconRes, int color, int sizeDp) {
        Drawable drawable = ContextCompat.getDrawable(view.getContext(), iconRes);
        if (drawable == null) return;
        DrawableCompat.setTint(drawable, color);
        int size = dp(view.getContext(), sizeDp);
        drawable.setBounds(0, 0, size, size);
        view.setCompoundDrawables(drawable, null, null, null);
        view.setCompoundDrawablePadding(dp(view.getContext(), 8));
    }

    static TextView pill(Context context, String value, boolean dark) {
        TextView view = text(context, value, 12, blue(context, dark));
        view.setTypeface(Typeface.DEFAULT_BOLD);
        view.setGravity(Gravity.CENTER);
        view.setBackground(pill(context, blueSurfaceStrong(context, dark), blueBorder(context, dark), 1));
        view.setPadding(dp(context, 12), dp(context, 7), dp(context, 12), dp(context, 7));
        return view;
    }

    static TextView link(Context context, String value, int iconRes, boolean dark) {
        TextView view = text(context, value, 13, blue(context, dark));
        view.setTypeface(Typeface.DEFAULT_BOLD);
        view.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        view.setBackground(box(context, 14, blueSurfaceStrong(context, dark), blueBorder(context, dark), 1));
        view.setPadding(dp(context, 14), dp(context, 12), dp(context, 14), dp(context, 12));
        view.setMinHeight(dp(context, 48));
        setIcon(view, iconRes, blue(context, dark), 20);
        return view;
    }

    static TextView sectionLabel(Context context, String value, boolean dark) {
        TextView view = text(context, value.toUpperCase(Locale.US), 11, mutedText(context, dark));
        view.setTypeface(Typeface.DEFAULT_BOLD);
        view.setLetterSpacing(0.08f);
        return view;
    }

    static TextView fieldLabel(Context context, String value, boolean required, boolean dark) {
        String label = value.toUpperCase(Locale.US) + (required ? " *" : "");
        SpannableString text = new SpannableString(label);
        if (required) {
            int start = label.length() - 1;
            text.setSpan(new ForegroundColorSpan(color(context, dark, "#DC2626", "#F87171")),
                    start, label.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        TextView view = text(context, "", 12, mutedText(context, dark));
        view.setText(text);
        view.setTypeface(Typeface.DEFAULT_BOLD);
        view.setLetterSpacing(0.05f);
        return view;
    }

    static View divider(Context context, boolean dark) {
        View view = new View(context);
        view.setBackgroundColor(border(context, dark));
        return view;
    }

    static TextView avatar(Context context, String initial, boolean dark, int size) {
        TextView view = text(context, initial, size >= 58 ? 25 : 20, Color.WHITE);
        view.setTypeface(Typeface.DEFAULT_BOLD);
        view.setGravity(Gravity.CENTER);
        GradientDrawable background = box(context, size >= 58 ? 16 : 14,
                color(context, dark, "#2563EB", "#2563EB"),
                color(context, dark, "#2563EB", "#2563EB"), 0);
        background.setOrientation(GradientDrawable.Orientation.TL_BR);
        background.setColors(new int[]{color(context, dark, "#2563EB", "#2563EB"),
                color(context, dark, "#60A5FA", "#1D4ED8")});
        view.setBackground(background);
        view.setElevation(dp(context, 2));
        return view;
    }

    static TextView logoMark(Context context, boolean big, boolean dark) {
        int size = big ? 72 : 44;
        TextView view = text(context, ".txt", big ? 24 : 15, Color.WHITE);
        view.setTypeface(Typeface.DEFAULT_BOLD);
        view.setGravity(Gravity.CENTER);
        view.setBackground(box(context, big ? 20 : 12,
                color(context, dark, "#2563EB", "#2563EB"),
                color(context, dark, "#2563EB", "#2563EB"), 0));
        view.setLayoutParams(new ViewGroup.LayoutParams(dp(context, size), dp(context, size)));
        view.setElevation(dp(context, big ? 8 : 4));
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

    static View space(Context context, int height) {
        View view = new View(context);
        view.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(context, height)));
        return view;
    }

    static void padding(Context context, View view, int horizontal, int vertical) {
        view.setPadding(dp(context, horizontal), dp(context, vertical),
                dp(context, horizontal), dp(context, vertical));
    }

    static void margins(Context context, View view, int left, int top, int right, int bottom) {
        ViewGroup.LayoutParams raw = view.getLayoutParams();
        if (raw instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams params = (ViewGroup.MarginLayoutParams) raw;
            params.setMargins(dp(context, left), dp(context, top), dp(context, right), dp(context, bottom));
        }
    }

    static LinearLayout.LayoutParams width(Context context, int width, int height, int weight) {
        return new LinearLayout.LayoutParams(dp(context, width), dp(context, height), weight);
    }

    static void animateIn(View view, long delayMillis) {
        view.animate().cancel();
        view.setAlpha(0f);
        view.setTranslationY(dp(view.getContext(), 10));
        view.animate().alpha(1f).translationY(0f)
                .setDuration(400).setStartDelay(delayMillis)
                .setInterpolator(new DecelerateInterpolator()).start();
    }

    static void animateScreen(View view) {
        view.animate().cancel();
        view.setAlpha(0f);
        view.setTranslationY(dp(view.getContext(), 8));
        view.animate().alpha(1f).translationY(0f)
                .setDuration(250).setInterpolator(new DecelerateInterpolator()).start();
    }
}
