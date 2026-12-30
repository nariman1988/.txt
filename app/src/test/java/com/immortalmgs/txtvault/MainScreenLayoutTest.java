package com.immortalmgs.txtvault;

import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.HashSet;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class MainScreenLayoutTest {
    @Test
    public void mainScreenMeasuresAtPhoneSize() {
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class)) {
            Activity activity = controller.get();
            activity.setTheme(androidx.appcompat.R.style.Theme_AppCompat);
            controller.setup();
            int width = 1080;
            int height = 2400;

            MainScreen screen = new MainScreen(activity, true, true, new ArrayList<>(),
                    new HashSet<>(), "", new NoOpEntryListener(), new NoOpListener());
            FrameLayout root = screen.getRoot();
            activity.setContentView(root);
            screen.updateEmptyState(0);
            root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
            root.layout(0, 0, width, height);

            StringBuilder hierarchy = new StringBuilder();
            dump(root, hierarchy, "", 0);
            assertTrue("root must have a width", root.getWidth() == width);
            assertTrue("root must have a height", root.getHeight() == height);
            assertTrue(hierarchy.toString(), false);
        }
    }

    private static void dump(View view, StringBuilder output, String indent, int depth) {
        if (depth > 12) return;
        ViewGroup.LayoutParams raw = view.getLayoutParams();
        String params = raw == null ? "none" : raw.width + "x" + raw.height
                + (raw instanceof LinearLayout.LayoutParams
                ? " weight=" + ((LinearLayout.LayoutParams) raw).weight : "");
        output.append(indent).append(view.getClass().getSimpleName())
                .append(" text=").append(view instanceof TextView ? ((TextView) view).getText() : "")
                .append(" desc=").append(view.getContentDescription())
                .append(" visibility=").append(view.getVisibility())
                .append(" bounds=").append(view.getLeft()).append(',').append(view.getTop()).append(',')
                .append(view.getRight()).append(',').append(view.getBottom())
                .append(" measured=").append(view.getMeasuredWidth()).append('x')
                .append(view.getMeasuredHeight()).append(" lp=").append(params).append('\n');
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                dump(group.getChildAt(i), output, indent + "  ", depth + 1);
            }
        }
    }

    private static final class NoOpListener implements MainScreen.Listener {
        @Override public void onAdd() {}
        @Override public void onLock() {}
        @Override public void onMenu() {}
        @Override public void onLink(String url) {}
        @Override public void onSearchChanged(String query) {}
    }

    private static final class NoOpEntryListener implements EntryAdapter.Listener {
        @Override public void open(VaultEntry entry) {}
        @Override public void edit(VaultEntry entry) {}
        @Override public void delete(VaultEntry entry) {}
        @Override public void copy(String value, String label) {}
        @Override public void togglePassword(VaultEntry entry) {}
        @Override public void drag(EntryAdapter.Holder holder) {}
        @Override public void move(VaultEntry entry, int direction) {}
        @Override public boolean fieldOrderChanged(VaultEntry entry) { return true; }
    }
}
