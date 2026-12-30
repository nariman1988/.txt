package com.immortalmgs.txtvault;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.util.DisplayMetrics;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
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
    public void narrowMainScreenKeepsHeaderAndContentVisible() {
        verifyLayout(1080, 2400, 3);
    }

    @Test
    public void wideMainScreenKeepsHeaderAndContentVisible() {
        verifyLayout(1600, 1200, 1);
    }

    private static void verifyLayout(int width, int height, float density) {
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class)) {
            Activity activity = controller.get();
            activity.setTheme(androidx.appcompat.R.style.Theme_AppCompat);
            controller.setup();
            DisplayMetrics metrics = activity.getResources().getDisplayMetrics();
            metrics.widthPixels = width;
            metrics.heightPixels = height;
            metrics.density = density;
            metrics.densityDpi = Math.round(160 * density);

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
            View menu = findDescription(root, "Open sidebar");
            View lock = findDescription(root, "Lock vault");
            View add = findDescription(root, "Add password");
            EditText search = findHint(root, "Search website / app…");
            TextView title = findText(root, "All Passwords");
            TextView count = findText(root, "0 saved");
            assertNotNull("menu", menu);
            assertNotNull("lock", lock);
            assertNotNull("add", add);
            assertNotNull("search", search);
            assertNotNull("title", title);
            assertNotNull("count", count);

            assertTrue(hierarchy.toString(), root.getWidth() == width);
            assertTrue(hierarchy.toString(), root.getHeight() == height);
            assertTrue(hierarchy.toString(), menu.getMeasuredHeight() > 0);
            assertTrue(hierarchy.toString(), lock.getMeasuredHeight() > 0);
            assertTrue(hierarchy.toString(), add.getMeasuredHeight() > 0);
            assertTrue(hierarchy.toString(), search.getMeasuredHeight() > 0);
            assertTrue(hierarchy.toString(), title.getMeasuredHeight() > 0);
            assertTrue(hierarchy.toString(), count.getMeasuredHeight() > 0);
            assertTrue(hierarchy.toString(),
                    ((View) menu.getParent()).getMeasuredHeight() < height / 2);
            assertNoExpandingSpacer(root, hierarchy);
        }
    }

    private static void assertNoExpandingSpacer(View view, StringBuilder hierarchy) {
        ViewGroup.LayoutParams raw = view.getLayoutParams();
        if (view.getClass() == View.class && raw instanceof LinearLayout.LayoutParams) {
            LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) raw;
            assertTrue(hierarchy.toString(), !(params.width == 0
                    && params.height == ViewGroup.LayoutParams.WRAP_CONTENT && params.weight > 0));
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                assertNoExpandingSpacer(group.getChildAt(i), hierarchy);
            }
        }
    }

    private static View findDescription(View view, String description) {
        CharSequence actual = view.getContentDescription();
        if (actual != null && description.contentEquals(actual)) return view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findDescription(group.getChildAt(i), description);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static EditText findHint(View view, String hint) {
        if (view instanceof EditText && ((EditText) view).getHint() != null
                && hint.contentEquals(((EditText) view).getHint())) {
            return (EditText) view;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                EditText found = findHint(group.getChildAt(i), hint);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static TextView findText(View view, String text) {
        if (view instanceof TextView && text.contentEquals(((TextView) view).getText())) {
            return (TextView) view;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                TextView found = findText(group.getChildAt(i), text);
                if (found != null) return found;
            }
        }
        return null;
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
