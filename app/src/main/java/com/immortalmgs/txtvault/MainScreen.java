package com.immortalmgs.txtvault;

import android.content.Context;
import android.graphics.Color;
import android.text.Editable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextWatcher;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.List;
import java.util.Set;

/** Native main vault screen, built independently from the activity's storage logic. */
final class MainScreen {
    interface Listener {
        void onAdd();
        void onLock();
        void onMenu();
        void onLink(String url);
        void onSearchChanged(String query);
    }

    private final Context context;
    private final boolean dark;
    private final boolean plainMode;
    private final Listener listener;
    private final FrameLayout root;
    private final RecyclerView entryList;
    private final EntryAdapter entryAdapter;
    private final View emptyState;
    private final TextView emptyTitle;
    private final TextView emptyMessage;
    private final Button emptyAdd;
    private final TextView emptyExample;
    private final TextView countView;

    MainScreen(Context context, boolean dark, boolean plainMode, List<VaultEntry> entries,
               Set<String> visiblePasswords, String searchQuery, EntryAdapter.Listener entryListener,
               Listener listener) {
        this.context = context;
        this.dark = dark;
        this.plainMode = plainMode;
        this.listener = listener;
        root = new FrameLayout(context);

        LinearLayout page = NativeUi.column(context);
        page.setBackgroundColor(NativeUi.color(context, dark, "#FFFFFF", "#0F172A"));
        page.addView(buildTopBar(context, dark, searchQuery, listener));

        LinearLayout content = NativeUi.column(context);
        NativeUi.padding(context, content, 16, 20);
        LinearLayout titleGroup = NativeUi.column(context);
        titleGroup.addView(heading(context, dark, "All Passwords", 28));
        countView = muted(context, dark, "0 saved");
        titleGroup.addView(countView);

        boolean narrow = context.getResources().getDisplayMetrics().widthPixels
                < NativeUi.dp(context, 820);
        if (narrow) {
            content.addView(titleGroup);
            content.addView(NativeUi.space(context, 10));
            content.addView(buildPasswordHint(context, dark));
        } else {
            LinearLayout titleRow = NativeUi.row(context);
            titleRow.addView(titleGroup, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            titleRow.addView(buildPasswordHint(context, dark));
            content.addView(titleRow);
        }
        content.addView(NativeUi.space(context, 16));

        FrameLayout listContainer = new FrameLayout(context);
        entryList = new RecyclerView(context);
        entryList.setLayoutManager(new LinearLayoutManager(context));
        entryList.setClipToPadding(false);
        entryList.setOverScrollMode(View.OVER_SCROLL_NEVER);
        entryAdapter = new EntryAdapter(entries, visiblePasswords, dark, entryListener);
        entryList.setAdapter(entryAdapter);
        listContainer.addView(entryList, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout state = NativeUi.column(context);
        state.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.CENTER_VERTICAL);
        state.setBackground(NativeUi.dashedBox(context, 24, NativeUi.blueSurface(context, dark),
                NativeUi.blueBorder(context, dark), 2));
        NativeUi.padding(context, state, 24, 40);
        TextView plus = NativeUi.text(context, "+", 34, Color.WHITE);
        plus.setGravity(Gravity.CENTER);
        plus.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        plus.setBackground(NativeUi.pill(context,
                NativeUi.color(context, dark, "#2563EB", "#2563EB"),
                NativeUi.color(context, dark, "#2563EB", "#2563EB"), 0));
        plus.setElevation(NativeUi.dp(context, 8));
        state.addView(plus, new LinearLayout.LayoutParams(NativeUi.dp(context, 64),
                NativeUi.dp(context, 64)));
        state.addView(NativeUi.space(context, 16));

        emptyTitle = heading(context, dark, "Your vault is empty", 22);
        emptyTitle.setGravity(Gravity.CENTER);
        state.addView(emptyTitle);
        state.addView(NativeUi.space(context, 8));
        emptyMessage = muted(context, dark,
                "Tap the blue + button above to add your first password.\nWebsite and details on the left, password on the right.");
        emptyMessage.setTextSize(15);
        emptyMessage.setLineSpacing(0, 1.6f);
        emptyMessage.setGravity(Gravity.CENTER);
        state.addView(emptyMessage);

        emptyAdd = NativeUi.button(context, "+ Add your first password", true, dark);
        emptyAdd.setTextSize(15);
        emptyAdd.setMinHeight(NativeUi.dp(context, 50));
        emptyAdd.setOnClickListener(view -> listener.onAdd());
        LinearLayout.LayoutParams addParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        addParams.setMargins(0, NativeUi.dp(context, 18), 0, 0);
        state.addView(emptyAdd, addParams);

        String exampleValue = "Example: Instagram • Work account • Email, Username, Phone • Password";
        SpannableString exampleSpan = new SpannableString(exampleValue);
        int exampleStart = exampleValue.indexOf("Instagram");
        exampleSpan.setSpan(new StyleSpan(android.graphics.Typeface.BOLD), exampleStart,
                exampleStart + "Instagram".length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        emptyExample = NativeUi.text(context, exampleValue, 13, NativeUi.mutedText(context, dark));
        emptyExample.setText(exampleSpan);
        emptyExample.setBackground(NativeUi.pill(context, NativeUi.cardBackground(context, dark),
                NativeUi.blueBorder(context, dark), 1));
        emptyExample.setPadding(NativeUi.dp(context, 14), NativeUi.dp(context, 8),
                NativeUi.dp(context, 14), NativeUi.dp(context, 8));
        emptyExample.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams exampleParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        exampleParams.setMargins(0, NativeUi.dp(context, 22), 0, 0);
        state.addView(emptyExample, exampleParams);

        ScrollView emptyScroll = new ScrollView(context);
        emptyScroll.setFillViewport(true);
        emptyScroll.setVerticalScrollBarEnabled(false);
        emptyScroll.setClipToPadding(false);
        emptyScroll.setBackgroundColor(NativeUi.color(context, dark, "#FFFFFF", "#0F172A"));
        emptyScroll.addView(state, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        emptyState = emptyScroll;
        listContainer.addView(emptyState, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        content.addView(listContainer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        content.addView(buildFooter());
        page.addView(content, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        root.addView(page, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    static View buildHeader(Context context, boolean dark, String searchQuery, Listener listener) {
        return buildTopBar(context, dark, searchQuery, listener);
    }

    FrameLayout getRoot() {
        return root;
    }

    RecyclerView getEntryList() {
        return entryList;
    }

    EntryAdapter getEntryAdapter() {
        return entryAdapter;
    }

    void updateEmptyState(int totalEntries) {
        int shown = entryAdapter.getItemCount();
        boolean vaultEmpty = totalEntries == 0;
        countView.setText(vaultEmpty ? "0 saved"
                : totalEntries + " saved • " + shown + " shown");
        boolean empty = shown == 0;
        emptyState.setVisibility(empty ? View.VISIBLE : View.GONE);
        entryList.setVisibility(empty ? View.GONE : View.VISIBLE);
        emptyAdd.setVisibility(vaultEmpty ? View.VISIBLE : View.GONE);
        emptyExample.setVisibility(vaultEmpty ? View.VISIBLE : View.GONE);
        if (empty) {
            emptyTitle.setText(vaultEmpty ? "Your vault is empty" : "No matching Website / App names");
            emptyMessage.setText(vaultEmpty
                    ? "Tap the blue + button above to add your first password.\nWebsite and details on the left, password on the right."
                    : "Try a different Website / App search.");
        }
    }

    private LinearLayout buildFooter() {
        LinearLayout footer = NativeUi.column(context);
        footer.setGravity(Gravity.CENTER_HORIZONTAL);
        footer.addView(NativeUi.space(context, 20));
        boolean compact = context.getResources().getDisplayMetrics().widthPixels
                < NativeUi.dp(context, 340);
        LinearLayout links = NativeUi.row(context);
        links.setGravity(Gravity.CENTER);
        TextView telegram = NativeUi.link(context,
                compact ? "Telegram" : "Telegram: IMMORTAL_MGS", R.drawable.ic_telegram, dark);
        styleFooterLink(telegram);
        telegram.setOnClickListener(view -> listener.onLink("https://t.me/IMMORTAL_MGS"));
        TextView github = NativeUi.link(context, "GitHub", R.drawable.ic_github, dark);
        styleFooterLink(github);
        github.setOnClickListener(view -> listener.onLink("https://github.com/nariman1988/.txt"));
        links.addView(telegram);
        links.addView(horizontalSpace(context, 8));
        links.addView(github);
        footer.addView(links, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView note = muted(context, dark, plainMode
                ? "No master password • passwords are stored unencrypted on this device."
                : "Encrypted on this device with your master password.");
        note.setTextSize(12);
        note.setTextColor(NativeUi.subtleText(context, dark));
        note.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams noteParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        noteParams.setMargins(0, NativeUi.dp(context, 14), 0, 0);
        footer.addView(note, noteParams);
        return footer;
    }

    private void styleFooterLink(TextView view) {
        view.setTextSize(12);
        view.setPadding(NativeUi.dp(context, 10), NativeUi.dp(context, 9),
                NativeUi.dp(context, 10), NativeUi.dp(context, 9));
        view.setMinHeight(NativeUi.dp(context, 44));
    }

    private static View buildTopBar(Context context, boolean dark, String searchQuery,
                                    Listener listener) {
        boolean narrow = context.getResources().getDisplayMetrics().widthPixels
                < NativeUi.dp(context, 820);
        LinearLayout bar = NativeUi.column(context);
        bar.setBackground(NativeUi.box(context, 0, NativeUi.cardBackground(context, dark),
                NativeUi.border(context, dark), 1));
        LinearLayout controls = NativeUi.row(context);
        NativeUi.padding(context, controls, 12, 10);

        ImageButton menu = NativeUi.iconButton(context, R.drawable.ic_menu,
                NativeUi.blue(context, dark), "Open sidebar", 44, true, dark);
        menu.setOnClickListener(view -> listener.onMenu());
        controls.addView(menu, new LinearLayout.LayoutParams(NativeUi.dp(context, 44),
                NativeUi.dp(context, 44)));
        controls.addView(horizontalSpace(context, 8));
        TextView brand = NativeUi.logoMark(context, false, dark);
        controls.addView(brand, new LinearLayout.LayoutParams(NativeUi.dp(context, 44),
                NativeUi.dp(context, 44)));

        if (narrow) {
            // A plain View with WRAP_CONTENT height can consume the row's full height.
            controls.addView(new View(context), new LinearLayout.LayoutParams(0, 1, 1));
        } else {
            controls.addView(horizontalSpace(context, 8));
            controls.addView(heading(context, dark, ".txt", 20));
            LinearLayout.LayoutParams searchParams = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            searchParams.setMargins(NativeUi.dp(context, 12), 0, NativeUi.dp(context, 12), 0);
            controls.addView(buildSearch(context, dark, searchQuery, listener), searchParams);
        }

        ImageButton lock = NativeUi.iconButton(context, R.drawable.ic_lock,
                NativeUi.blue(context, dark), "Lock vault", 44, true, dark);
        lock.setOnClickListener(view -> listener.onLock());
        controls.addView(lock, new LinearLayout.LayoutParams(NativeUi.dp(context, 44),
                NativeUi.dp(context, 44)));
        controls.addView(horizontalSpace(context, 8));

        boolean veryNarrow = context.getResources().getDisplayMetrics().widthPixels
                < NativeUi.dp(context, 360);
        Button add = NativeUi.buttonWithIcon(context, veryNarrow ? "Add" : "Add Password",
                true, dark, R.drawable.ic_plus);
        add.setContentDescription("Add password");
        add.setTextSize(narrow ? 12 : 14);
        add.setPadding(NativeUi.dp(context, narrow ? 12 : 18), NativeUi.dp(context, 10),
                NativeUi.dp(context, narrow ? 12 : 18), NativeUi.dp(context, 10));
        add.setMinHeight(NativeUi.dp(context, 44));
        add.setOnClickListener(view -> listener.onAdd());
        controls.addView(add, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                NativeUi.dp(context, 44)));
        bar.addView(controls);

        if (narrow) {
            LinearLayout.LayoutParams searchParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            searchParams.setMargins(NativeUi.dp(context, 12), NativeUi.dp(context, 2),
                    NativeUi.dp(context, 12), NativeUi.dp(context, 10));
            bar.addView(buildSearch(context, dark, searchQuery, listener), searchParams);
        }
        bar.addView(NativeUi.divider(context, dark), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 1));
        return bar;
    }

    private static FrameLayout buildSearch(Context context, boolean dark, String searchQuery,
                                           Listener listener) {
        FrameLayout wrapper = new FrameLayout(context);
        EditText search = NativeUi.input(context, "Search website / app…", dark, false);
        search.setText(searchQuery);
        search.setTextSize(14);
        search.setPadding(NativeUi.dp(context, 14), NativeUi.dp(context, 10),
                NativeUi.dp(context, 44), NativeUi.dp(context, 10));
        search.setBackground(NativeUi.pill(context, NativeUi.blueSurface(context, dark),
                NativeUi.blueBorder(context, dark), 1));
        search.setMinHeight(NativeUi.dp(context, 44));
        NativeUi.setIcon(search, R.drawable.ic_search, NativeUi.blue(context, dark), 20);
        search.setCompoundDrawablePadding(NativeUi.dp(context, 10));
        search.setOnFocusChangeListener((view, hasFocus) -> view.setBackground(NativeUi.pill(context,
                hasFocus ? NativeUi.cardBackground(context, dark) : NativeUi.blueSurface(context, dark),
                hasFocus ? NativeUi.blue(context, dark) : NativeUi.blueBorder(context, dark),
                hasFocus ? 2 : 1)));
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {
                listener.onSearchChanged(text.toString());
            }
            @Override public void afterTextChanged(Editable text) {}
        });
        wrapper.addView(search, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        ImageButton clear = NativeUi.iconButton(context, R.drawable.ic_close,
                NativeUi.blue(context, dark), "Clear search", 30, true, dark);
        clear.setBackground(NativeUi.pill(context, NativeUi.blueSurface(context, dark),
                NativeUi.blueBorder(context, dark), 1));
        clear.setOnClickListener(view -> {
            if (search.getText().length() == 0) listener.onSearchChanged("");
            else search.setText("");
            search.requestFocus();
        });
        FrameLayout.LayoutParams clearParams = new FrameLayout.LayoutParams(
                NativeUi.dp(context, 30), NativeUi.dp(context, 30), Gravity.END | Gravity.CENTER_VERTICAL);
        clearParams.setMargins(0, 0, NativeUi.dp(context, 8), 0);
        wrapper.addView(clear, clearParams);
        return wrapper;
    }

    private static LinearLayout buildPasswordHint(Context context, boolean dark) {
        LinearLayout hint = NativeUi.row(context);
        hint.setBackground(NativeUi.pill(context, NativeUi.blueSurface(context, dark),
                NativeUi.blueBorder(context, dark), 1));
        NativeUi.padding(context, hint, 12, 7);
        hint.addView(NativeUi.text(context, "Tap", 12, NativeUi.mutedText(context, dark)));
        hint.addView(horizontalSpace(context, 4));
        hint.addView(NativeUi.iconView(context, R.drawable.ic_eye,
                NativeUi.mutedText(context, dark), 16),
                new LinearLayout.LayoutParams(NativeUi.dp(context, 16), NativeUi.dp(context, 16)));
        hint.addView(horizontalSpace(context, 4));
        hint.addView(NativeUi.text(context, "to show or hide a password", 12,
                NativeUi.mutedText(context, dark)));
        return hint;
    }

    private static View horizontalSpace(Context context, int width) {
        View space = new View(context);
        space.setLayoutParams(new LinearLayout.LayoutParams(NativeUi.dp(context, width), 1));
        return space;
    }

    private static TextView heading(Context context, boolean dark, String value, float size) {
        TextView view = NativeUi.text(context, value, size, NativeUi.primaryText(context, dark));
        view.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        return view;
    }

    private static TextView muted(Context context, boolean dark, String value) {
        return NativeUi.text(context, value, 14, NativeUi.mutedText(context, dark));
    }
}
