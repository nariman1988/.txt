package com.immortalmgs.txtvault;

import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewPropertyAnimator;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** The original .txt loading experience, implemented with native Android views. */
final class LoadingScreen extends FrameLayout {
    private final Context context;
    private final boolean dark;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<ObjectAnimator> dotAnimators = new ArrayList<>();
    private ViewPropertyAnimator progressAnimator;
    private boolean cancelled;
    private boolean finished;

    LoadingScreen(Context context, boolean dark) {
        super(context);
        this.context = context;
        this.dark = dark;
        setBackgroundColor(NativeUi.color(context, dark, "#FFFFFF", "#0F172A"));
        buildContent();
    }

    private void buildContent() {
        ScrollView scroll = new ScrollView(context);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipToPadding(false);
        scroll.setBackgroundColor(NativeUi.color(context, dark, "#FFFFFF", "#0F172A"));

        LinearLayout content = NativeUi.column(context);
        content.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.CENTER_VERTICAL);
        NativeUi.padding(context, content, 24, 32);

        TextView logo = NativeUi.logoMark(context, true, dark);
        content.addView(logo, loaderParams(context, NativeUi.dp(context, 72),
                NativeUi.dp(context, 72), 0, 20));

        TextView word = NativeUi.text(context, ".txt", 42, NativeUi.primaryText(context, dark));
        word.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        word.setGravity(Gravity.CENTER);
        word.setIncludeFontPadding(true);
        word.setLineSpacing(0, 1f);
        content.addView(word, loaderParams(context, ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 8));

        TextView subtitle = NativeUi.text(context,
                "I memorize your passwords\nso you won't have to do it", 14,
                NativeUi.mutedText(context, dark));
        subtitle.setGravity(Gravity.CENTER);
        subtitle.setIncludeFontPadding(true);
        subtitle.setLineSpacing(0, 1.35f);
        content.addView(subtitle, loaderParams(context, ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 6));

        TextView joke = NativeUi.text(context, "dipshit", 13, NativeUi.blue(context, dark));
        joke.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        joke.setGravity(Gravity.CENTER);
        joke.setIncludeFontPadding(true);
        content.addView(joke, loaderParams(context, ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 24));

        int trackWidth = Math.max(1, Math.min(NativeUi.dp(context, 280),
                context.getResources().getDisplayMetrics().widthPixels - NativeUi.dp(context, 48)));
        FrameLayout track = new FrameLayout(context);
        track.setBackground(NativeUi.pill(context,
                NativeUi.color(context, dark, "#EFF6FF", "#172554"),
                NativeUi.color(context, dark, "#EFF6FF", "#172554"), 0));
        View bar = new View(context);
        bar.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        bar.setBackground(NativeUi.pill(context,
                NativeUi.color(context, dark, "#2563EB", "#2563EB"),
                NativeUi.color(context, dark, "#2563EB", "#2563EB"), 0));
        track.addView(bar);
        bar.setPivotX(0);
        bar.setScaleX(0);
        progressAnimator = bar.animate().scaleX(1f).setDuration(1600)
                .setInterpolator(new DecelerateInterpolator());
        progressAnimator.start();
        content.addView(track, loaderParams(context, trackWidth, NativeUi.dp(context, 8), 0, 0));

        LinearLayout dots = NativeUi.row(context);
        dots.setGravity(Gravity.CENTER);
        dots.setMinimumHeight(NativeUi.dp(context, 12));
        for (int index = 0; index < 3; index++) {
            View dot = new View(context);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    NativeUi.dp(context, 8), NativeUi.dp(context, 8));
            params.setMargins(NativeUi.dp(context, 4), 0, NativeUi.dp(context, 4), 0);
            dot.setLayoutParams(params);
            dot.setBackground(NativeUi.pill(context,
                    NativeUi.color(context, dark, "#2563EB", "#2563EB"),
                    NativeUi.color(context, dark, "#2563EB", "#2563EB"), 0));
            dot.setAlpha(0.3f);
            dots.addView(dot);
            ObjectAnimator animator = ObjectAnimator.ofPropertyValuesHolder(dot,
                    PropertyValuesHolder.ofFloat("alpha", 0.3f, 1f, 0.3f),
                    PropertyValuesHolder.ofFloat("scaleX", 1f, 1.25f, 1f),
                    PropertyValuesHolder.ofFloat("scaleY", 1f, 1.25f, 1f));
            animator.setDuration(1000);
            animator.setRepeatCount(ObjectAnimator.INFINITE);
            animator.setStartDelay(index * 150L);
            animator.start();
            dotAnimators.add(animator);
        }
        content.addView(dots, loaderParams(context, ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 20, 12));

        TextView hint = NativeUi.text(context, "Opening your vault…", 12,
                NativeUi.subtleText(context, dark));
        hint.setGravity(Gravity.CENTER);
        hint.setIncludeFontPadding(true);
        content.addView(hint, loaderParams(context, ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0));

        scroll.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        addView(scroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private LinearLayout.LayoutParams loaderParams(Context context, int width, int height,
                                                   int topMargin, int bottomMargin) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(width, height);
        params.topMargin = NativeUi.dp(context, topMargin);
        params.bottomMargin = NativeUi.dp(context, bottomMargin);
        return params;
    }

    void start(Runnable onFinished) {
        handler.postDelayed(() -> {
            if (cancelled || finished) return;
            finished = true;
            animate().alpha(0f).setDuration(600).withEndAction(() -> {
                if (!cancelled && onFinished != null) onFinished.run();
            }).start();
        }, 1700);
    }

    void cancel() {
        cancelled = true;
        handler.removeCallbacksAndMessages(null);
        for (ObjectAnimator animator : dotAnimators) animator.cancel();
        dotAnimators.clear();
        if (progressAnimator != null) progressAnimator.cancel();
        animate().cancel();
    }
}
