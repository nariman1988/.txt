package com.immortalmgs.txtvault;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.Animation;
import android.view.animation.AnimationUtils;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import javax.crypto.SecretKey;

/** Fully native Android password vault. */
public class MainActivity extends AppCompatActivity {
    private static final int REQUEST_IMPORT_FILE = 41;
    private static final int REQUEST_SAVE_FILE = 42;

    private FrameLayout root;
    private final List<VaultEntry> entries = new ArrayList<>();
    private final Set<String> visiblePasswords = new HashSet<>();
    private SecretKey vaultKey;
    private byte[] vaultSalt;
    private int vaultIterations = VaultCrypto.PBKDF2_ITERATIONS;
    private boolean plainMode;
    private boolean unlocked;
    private boolean dark;
    private String screen = "auth";
    private String searchQuery = "";
    private VaultEntry detailEntry;
    private VaultEntry editingEntry;
    private EntryAdapter entryAdapter;
    private ItemTouchHelper entryTouchHelper;
    private RecyclerView entryList;
    private View emptyState;
    private TextView emptyTitle;
    private TextView emptyMessage;
    private Button emptyAdd;
    private TextView countView;
    private View sidebarPanel;
    private View sidebarDim;
    private boolean sidebarOpen;
    private String generatedPassword = "";
    private String generatedReference = "";
    private EditText importInput;
    private TextView authError;
    private String pendingSaveName;
    private String pendingSaveContent;
    private List<VaultEntry> orderBeforeDrag;
    private LoadingScreen loadingScreen;

    private final EntryAdapter.Listener entryListener = new EntryAdapter.Listener() {
        @Override public void open(VaultEntry entry) { showDetails(entry); }
        @Override public void edit(VaultEntry entry) { showEditor(entry, "", ""); }
        @Override public void delete(VaultEntry entry) { confirmDelete(entry); }
        @Override public void copy(String value, String label) { copyText(value, label); }
        @Override public void togglePassword(VaultEntry entry) {
            if (!visiblePasswords.add(entry.id)) visiblePasswords.remove(entry.id);
            if (entryAdapter != null) entryAdapter.notifyDataSetChanged();
        }
        @Override public void drag(EntryAdapter.Holder holder) {
            if (entryTouchHelper != null) entryTouchHelper.startDrag(holder);
        }
        @Override public boolean fieldOrderChanged(VaultEntry entry) {
            if (saveVault(false)) {
                toast("Label order updated");
                return true;
            }
            toast("Could not save label order");
            return false;
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        dark = VaultRepository.isDark(this);
        AppCompatDelegate.setDefaultNightMode(dark
                ? AppCompatDelegate.MODE_NIGHT_YES : AppCompatDelegate.MODE_NIGHT_NO);
        super.onCreate(savedInstanceState);
        root = new FrameLayout(this);
        root.setId(View.generateViewId());
        setContentView(root);
        getWindow().setStatusBarColor(NativeUi.color(this, dark, "#FFFFFF", "#0F172A"));
        loadingScreen = new LoadingScreen(this, dark);
        setRoot(loadingScreen);
        loadingScreen.start(this::initializeVault);
    }

    private void initializeVault() {
        if (isFinishing() || isDestroyed()) return;
        if (loadingScreen != null) {
            loadingScreen.cancel();
            loadingScreen = null;
        }
        try {
            JSONObject record = VaultRepository.loadRecord(this);
            if (record == null) {
                showSetup();
            } else {
                // Never restore plaintext entries into memory before the user
                // has explicitly opened the vault, including password-free ones.
                showUnlock(record);
            }
        } catch (Exception error) {
            showSetup();
            showAuthError("Vault storage could not be read. Create a new vault or restore a backup.");
        }
    }

    private void setRoot(View view) {
        root.setBackgroundColor(NativeUi.color(this, dark, "#FFFFFF", "#0F172A"));
        root.removeAllViews();
        root.addView(view, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private void setRootAnimated(View view) {
        setRoot(view);
        NativeUi.animateScreen(view);
    }

    private ScrollView scrollContainer(LinearLayout content) {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(NativeUi.color(this, dark, "#FFFFFF", "#0F172A"));
        scroll.setClipToPadding(false);
        scroll.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return scroll;
    }

    private LinearLayout screenContent() {
        LinearLayout content = NativeUi.column(this);
        NativeUi.padding(this, content, 20, 20);
        return content;
    }

    private TextView heading(String value, float size) {
        TextView view = NativeUi.text(this, value, size, NativeUi.primaryText(this, dark));
        view.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        return view;
    }

    private TextView muted(String value) {
        return NativeUi.text(this, value, 14, NativeUi.mutedText(this, dark));
    }

    private void showAuthError(String message) {
        if (authError != null) {
            authError.setText(message);
            authError.setVisibility(View.VISIBLE);
        } else {
            Toast.makeText(this, message, Toast.LENGTH_LONG).show();
        }
    }

    private void showSetup() {
        showAuthScreen(true, null);
    }

    private void showUnlock(JSONObject record) {
        showAuthScreen(false, record);
    }

    private void showAuthScreen(boolean setup, JSONObject record) {
        screen = "auth";
        unlocked = false;
        detailEntry = null;
        editingEntry = null;
        LinearLayout content = screenContent();
        content.setGravity(Gravity.CENTER_HORIZONTAL);

        TextView logo = NativeUi.logoMark(this, true, dark);
        content.addView(logo, new LinearLayout.LayoutParams(
                NativeUi.dp(this, 72), NativeUi.dp(this, 72)));
        content.addView(NativeUi.space(this, 16));
        TextView title = heading(setup ? "Create your master password" : "Vault Locked", 24);
        title.setGravity(Gravity.CENTER);
        content.addView(title);
        TextView subtitle = muted(setup
                ? "Choose a password to encrypt this device's vault."
                : "Enter your master password to unlock.");
        subtitle.setGravity(Gravity.CENTER);
        content.addView(subtitle);
        content.addView(NativeUi.space(this, 20));

        EditText password = NativeUi.input(this, "Master password", dark, false);
        password.setInputType(android.text.InputType.TYPE_CLASS_TEXT |
                android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        password.setGravity(Gravity.CENTER);
        if (!setup && record != null && "plain".equals(record.optString("mode"))) password.setVisibility(View.GONE);
        content.addView(password);
        EditText confirmation = null;
        CheckBox noMaster = null;
        if (setup) {
            content.addView(NativeUi.space(this, 12));
            confirmation = NativeUi.input(this, "Confirm master password", dark, false);
            confirmation.setInputType(android.text.InputType.TYPE_CLASS_TEXT |
                    android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
            confirmation.setGravity(Gravity.CENTER);
            content.addView(confirmation);
            content.addView(NativeUi.space(this, 12));
            noMaster = new CheckBox(this);
            noMaster.setText("Continue without a master password");
            noMaster.setTextColor(NativeUi.blue(this, dark));
            content.addView(noMaster);
        }
        authError = NativeUi.text(this, "", 13, Color.parseColor(dark ? "#F87171" : "#DC2626"));
        authError.setGravity(Gravity.CENTER);
        authError.setVisibility(View.GONE);
        content.addView(authError);
        Button action = NativeUi.button(this, setup ? "Create vault" :
                (record != null && "plain".equals(record.optString("mode")) ? "Open vault" : "Unlock"), true, dark);
        final EditText confirmed = confirmation;
        final CheckBox withoutPassword = noMaster;
        action.setOnClickListener(view -> {
            if (setup) createVault(password.getText().toString(), confirmed.getText().toString(),
                    withoutPassword.isChecked());
            else if (record != null && "plain".equals(record.optString("mode"))) unlockPlain(record);
            else unlockVault(record, password.getText().toString());
        });
        content.addView(action, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        content.addView(NativeUi.space(this, 14));
        TextView hint = muted(setup
                ? "Use at least 8 characters. You will need this password to unlock your vault."
                : "Your passwords are encrypted on this device.");
        hint.setTextSize(12);
        hint.setGravity(Gravity.CENTER);
        content.addView(hint);
        setRootAnimated(scrollContainer(content));
    }

    private void createVault(String password, String confirmation, boolean withoutPassword) {
        try {
            if (withoutPassword) {
                plainMode = true;
                vaultKey = null;
                vaultSalt = null;
                VaultRepository.saveRecord(this, VaultRepository.createRecord(entries, null, null,
                        vaultIterations, true));
                unlocked = true;
                showMain();
                toast("Vault created without a master password");
                return;
            }
            if (password.length() < 8) throw new IllegalArgumentException("Use at least 8 characters.");
            if (!password.equals(confirmation)) throw new IllegalArgumentException("Passwords do not match.");
            byte[] salt = VaultCrypto.randomBytes(16);
            SecretKey key = VaultCrypto.deriveKey(password, salt, VaultCrypto.PBKDF2_ITERATIONS);
            VaultRepository.saveRecord(this, VaultRepository.createRecord(entries, key, salt,
                    VaultCrypto.PBKDF2_ITERATIONS, false));
            vaultKey = key;
            vaultSalt = salt;
            plainMode = false;
            unlocked = true;
            showMain();
            toast("Vault created");
        } catch (Exception error) {
            showAuthError(error.getMessage() == null ? "Could not create the vault." : error.getMessage());
        }
    }

    private void unlockVault(JSONObject record, String password) {
        try {
            if (password.length() == 0) throw new IllegalArgumentException("Enter your master password.");
            byte[] salt = VaultCrypto.decode(record.getString("salt"));
            int iterations = record.optInt("iterations", VaultCrypto.PBKDF2_ITERATIONS);
            SecretKey key = VaultCrypto.deriveKey(password, salt, iterations);
            List<VaultEntry> decrypted = VaultRepository.decryptEntries(record, key);
            entries.clear();
            entries.addAll(decrypted);
            vaultKey = key;
            vaultSalt = salt;
            vaultIterations = iterations;
            plainMode = false;
            unlocked = true;
            showMain();
        } catch (Exception error) {
            showAuthError("Incorrect master password or damaged vault data.");
        }
    }

    private void unlockPlain(JSONObject record) {
        try {
            entries.clear();
            entries.addAll(VaultRepository.plainEntries(record));
            plainMode = true;
            vaultKey = null;
            vaultSalt = null;
            unlocked = true;
            showMain();
        } catch (Exception error) {
            showAuthError("Could not open this vault.");
        }
    }

    private void lockVault() {
        JSONObject record;
        try {
            record = VaultRepository.loadRecord(this);
        } catch (Exception error) {
            record = null;
        }
        unlocked = false;
        vaultKey = null;
        vaultSalt = null;
        entries.clear();
        visiblePasswords.clear();
        closeSidebar();
        if (record == null) showSetup();
        else showUnlock(record);
    }

    private boolean saveVault(boolean notify) {
        try {
            VaultRepository.saveRecord(this, VaultRepository.createRecord(entries, vaultKey,
                    vaultSalt, vaultIterations, plainMode));
            if (notify) toast("Vault saved");
            return true;
        } catch (Exception error) {
            toast("Could not save the vault. Please try again.");
            return false;
        }
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    private void copyText(String value, String label) {
        ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard == null) {
            toast("Copy is unavailable");
            return;
        }
        clipboard.setPrimaryClip(ClipData.newPlainText(label, value == null ? "" : value));
        toast("Copied to clipboard");
    }

    private List<VaultEntry> filteredEntries() {
        List<VaultEntry> result = new ArrayList<>();
        String query = searchQuery.trim().toLowerCase(Locale.US);
        for (VaultEntry entry : entries) {
            if (query.length() == 0 || entry.site.toLowerCase(Locale.US).contains(query)) result.add(entry);
        }
        return result;
    }

    private boolean matchesQuery(VaultEntry entry) {
        String query = searchQuery.trim().toLowerCase(Locale.US);
        return query.length() == 0 || entry.site.toLowerCase(Locale.US).contains(query);
    }

    private void showMain() {
        screen = "main";
        detailEntry = null;
        editingEntry = null;
        sidebarOpen = false;
        orderBeforeDrag = null;
        FrameLayout frame = new FrameLayout(this);
        LinearLayout main = NativeUi.column(this);
        main.setBackgroundColor(NativeUi.color(this, dark, "#FFFFFF", "#0F172A"));

        LinearLayout topbar = NativeUi.column(this);
        topbar.setBackground(NativeUi.box(this, 0, NativeUi.cardBackground(this, dark),
                NativeUi.border(this, dark), 1));
        NativeUi.padding(this, topbar, 12, 8);
        LinearLayout top = NativeUi.row(this);
        boolean narrow = getResources().getDisplayMetrics().widthPixels < NativeUi.dp(this, 600);
        Button menu = NativeUi.smallButton(this, "☰", false, dark);
        menu.setContentDescription("Open sidebar");
        menu.setOnClickListener(view -> toggleSidebar());
        top.addView(menu, new LinearLayout.LayoutParams(NativeUi.dp(this, 44), NativeUi.dp(this, 44)));
        top.addView(new View(this), new LinearLayout.LayoutParams(NativeUi.dp(this, 8), 1));
        TextView brand = NativeUi.logoMark(this, false, dark);
        top.addView(brand, new LinearLayout.LayoutParams(NativeUi.dp(this, 44), NativeUi.dp(this, 44)));
        TextView title = heading(narrow ? "" : ".txt", 20);
        top.addView(title, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        Button lock = NativeUi.smallButton(this, "Lock", false, dark);
        lock.setOnClickListener(view -> lockVault());
        top.addView(lock);
        Button add = narrow ? NativeUi.smallButton(this, "+ Add", true, dark)
                : NativeUi.button(this, "+ Add Password", true, dark);
        add.setOnClickListener(view -> showEditor(null, "", ""));
        top.addView(add);
        topbar.addView(top);

        EditText search = NativeUi.input(this, "Search website / app…", dark, false);
        search.setText(searchQuery);
        search.setTextSize(14);
        search.setPadding(NativeUi.dp(this, 14), NativeUi.dp(this, 10),
                NativeUi.dp(this, 14), NativeUi.dp(this, 10));
        search.setBackground(NativeUi.pill(this, NativeUi.blueSurface(this, dark),
                NativeUi.blueBorder(this, dark), 1));
        search.setOnFocusChangeListener((view, hasFocus) -> view.setBackground(NativeUi.pill(this,
                hasFocus ? NativeUi.cardBackground(this, dark) : NativeUi.blueSurface(this, dark),
                hasFocus ? NativeUi.blue(this, dark) : NativeUi.blueBorder(this, dark), hasFocus ? 2 : 1)));
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {
                searchQuery = text.toString();
                filterVisibleEntries();
            }
            @Override public void afterTextChanged(Editable text) {}
        });
        LinearLayout.LayoutParams searchParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        searchParams.setMargins(0, NativeUi.dp(this, 8), 0, 0);
        topbar.addView(search, searchParams);
        main.addView(topbar);

        LinearLayout content = NativeUi.column(this);
        NativeUi.padding(this, content, 16, 20);
        LinearLayout head = NativeUi.column(this);
        LinearLayout titleGroup = NativeUi.column(this);
        titleGroup.addView(heading("All Passwords", 28));
        countView = muted("0 saved");
        titleGroup.addView(countView);
        head.addView(titleGroup);
        TextView hint = NativeUi.pill(this, "↕ Hold a card or label to rearrange", dark);
        LinearLayout.LayoutParams hintParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hintParams.setMargins(0, NativeUi.dp(this, 8), 0, 0);
        hint.setLayoutParams(hintParams);
        head.addView(hint);
        content.addView(head);
        content.addView(NativeUi.space(this, 12));

        FrameLayout listContainer = new FrameLayout(this);
        entryList = new RecyclerView(this);
        entryList.setLayoutManager(new LinearLayoutManager(this));
        entryList.setClipToPadding(false);
        List<VaultEntry> visible = filteredEntries();
        entryAdapter = new EntryAdapter(visible, visiblePasswords, dark, entryListener);
        entryList.setAdapter(entryAdapter);
        entryTouchHelper = NativeReorder.attach(entryList, entryAdapter, new NativeReorder.Listener() {
            @Override public void onMove(int from, int to) {
                if (orderBeforeDrag == null) orderBeforeDrag = new ArrayList<>(entries);
                entryAdapter.moveItem(from, to);
            }
            @Override public void onDrop() { persistEntryOrder(); }
        }, false);
        listContainer.addView(entryList, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        emptyState = buildEmptyState();
        listContainer.addView(emptyState, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        content.addView(listContainer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        content.addView(buildFooter());
        main.addView(content, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        frame.addView(main, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        sidebarDim = new View(this);
        sidebarDim.setBackgroundColor(Color.argb(90, 15, 23, 42));
        sidebarDim.setVisibility(View.GONE);
        sidebarDim.setOnClickListener(view -> closeSidebar());
        frame.addView(sidebarDim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        sidebarPanel = buildSidebar();
        int sidebarWidth = Math.min(NativeUi.dp(this, 360),
                (int) (getResources().getDisplayMetrics().widthPixels * 0.9f));
        frame.addView(sidebarPanel, new FrameLayout.LayoutParams(sidebarWidth,
                ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START));
        setRootAnimated(frame);
        updateEmptyState();
    }

    private View buildEmptyState() {
        LinearLayout state = NativeUi.column(this);
        state.setGravity(Gravity.CENTER_HORIZONTAL);
        state.setBackground(NativeUi.box(this, 24, NativeUi.blueSurface(this, dark),
                NativeUi.blueBorder(this, dark), 2));
        NativeUi.padding(this, state, 24, 32);
        TextView icon = NativeUi.text(this, "+", 34, android.graphics.Color.WHITE);
        icon.setGravity(Gravity.CENTER);
        icon.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        icon.setBackground(NativeUi.pill(this, NativeUi.color(this, dark, "#2563EB", "#2563EB"),
                NativeUi.color(this, dark, "#2563EB", "#2563EB"), 0));
        state.addView(icon, new LinearLayout.LayoutParams(NativeUi.dp(this, 64), NativeUi.dp(this, 64)));
        state.addView(NativeUi.space(this, 16));
        emptyTitle = heading("Your vault is empty", 22);
        emptyTitle.setGravity(Gravity.CENTER);
        state.addView(emptyTitle);
        emptyMessage = muted("Tap the blue + button above to add your first password.");
        emptyMessage.setGravity(Gravity.CENTER);
        state.addView(emptyMessage);
        state.addView(NativeUi.space(this, 16));
        emptyAdd = NativeUi.button(this, "+ Add your first password", true, dark);
        emptyAdd.setOnClickListener(view -> showEditor(null, "", ""));
        state.addView(emptyAdd);
        state.addView(NativeUi.space(this, 18));
        TextView example = NativeUi.pill(this,
                "Example: Instagram • Work account • Email, Username, Phone • Password", dark);
        example.setTextSize(11);
        example.setGravity(Gravity.CENTER);
        state.addView(example);
        return state;
    }

    private View buildFooter() {
        LinearLayout footer = NativeUi.column(this);
        footer.setGravity(Gravity.CENTER_HORIZONTAL);
        footer.addView(NativeUi.space(this, 16));
        LinearLayout links = NativeUi.row(this);
        links.setGravity(Gravity.CENTER);
        TextView telegram = NativeUi.pill(this, "Telegram: IMMORTAL_MGS", dark);
        telegram.setOnClickListener(view -> openLink("https://t.me/IMMORTAL_MGS"));
        links.addView(telegram);
        links.addView(new View(this), new LinearLayout.LayoutParams(NativeUi.dp(this, 8), 1));
        TextView github = NativeUi.pill(this, "GitHub", dark);
        github.setOnClickListener(view -> openLink("https://github.com/nariman1988/.txt"));
        links.addView(github);
        footer.addView(links, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView note = muted(plainMode
                ? "No master password • passwords are stored unencrypted on this device."
                : "Encrypted on this device with your master password.");
        note.setTextSize(12);
        note.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams noteParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        noteParams.setMargins(0, NativeUi.dp(this, 10), 0, 0);
        note.setLayoutParams(noteParams);
        footer.addView(note);
        return footer;
    }

    private void filterVisibleEntries() {
        if (entryAdapter == null) return;
        List<VaultEntry> filtered = filteredEntries();
        entryAdapter.getItems().clear();
        entryAdapter.getItems().addAll(filtered);
        entryAdapter.notifyDataSetChanged();
        updateEmptyState();
    }

    private void updateEmptyState() {
        if (entryAdapter == null) return;
        if (countView != null) {
            int shown = entryAdapter.getItemCount();
            countView.setText(entries.isEmpty() ? "0 saved"
                    : entries.size() + " saved • " + shown + " shown");
        }
        if (emptyState == null) return;
        boolean empty = entryAdapter.getItemCount() == 0;
        emptyState.setVisibility(empty ? View.VISIBLE : View.GONE);
        if (empty && emptyTitle != null && emptyMessage != null) {
            emptyTitle.setText(entries.isEmpty() ? "Your vault is empty" : "No matching Website / App names");
            emptyMessage.setText(entries.isEmpty()
                    ? "Tap the blue + button above to add your first password."
                    : "Try a different Website / App search.");
            if (emptyAdd != null) emptyAdd.setVisibility(entries.isEmpty() ? View.VISIBLE : View.GONE);
        }
    }

    private void persistEntryOrder() {
        if (entryAdapter == null || orderBeforeDrag == null) return;
        List<VaultEntry> previous = orderBeforeDrag;
        orderBeforeDrag = null;
        List<VaultEntry> ordered = new ArrayList<>(entryAdapter.getItems());
        if (searchQuery.trim().length() == 0) {
            entries.clear();
            entries.addAll(ordered);
        } else {
            List<VaultEntry> merged = new ArrayList<>();
            int visibleIndex = 0;
            for (VaultEntry item : entries) {
                if (matchesQuery(item) && visibleIndex < ordered.size()) merged.add(ordered.get(visibleIndex++));
                else merged.add(item);
            }
            entries.clear();
            entries.addAll(merged);
        }
        if (!saveVault(false)) {
            entries.clear();
            entries.addAll(previous);
            filterVisibleEntries();
            return;
        }
        entryAdapter.notifyDataSetChanged();
        toast("Password order updated");
    }

    private LinearLayout buildSidebar() {
        LinearLayout panel = NativeUi.column(this);
        panel.setVisibility(View.GONE);
        panel.setBackground(NativeUi.box(this, 0,
                NativeUi.color(this, dark, "#FFFFFF", "#111C33"),
                NativeUi.color(this, dark, "#E2E8F0", "#294466"), 1));
        NativeUi.padding(this, panel, 18, 20);
        ScrollView scroll = new ScrollView(this);
        LinearLayout content = NativeUi.column(this);
        NativeUi.padding(this, content, 2, 0);
        LinearLayout head = NativeUi.row(this);
        head.addView(heading(".txt", 27));
        Button close = NativeUi.button(this, "Close", false, dark);
        close.setOnClickListener(view -> closeSidebar());
        head.addView(close, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        content.addView(head);
        content.addView(muted("Vault tools"));

        Button importButton = NativeUi.button(this, "Import passwords", false, dark);
        importButton.setOnClickListener(view -> { closeSidebar(); showImportDialog(); });
        content.addView(importButton);
        Button exportButton = NativeUi.button(this, "Export passwords", false, dark);
        exportButton.setOnClickListener(view -> { closeSidebar(); showExportDialog(); });
        content.addView(exportButton);
        Button themeButton = NativeUi.button(this, dark ? "Light mode" : "Dark mode", false, dark);
        themeButton.setOnClickListener(view -> toggleTheme());
        content.addView(themeButton);

        content.addView(heading("Password studio", 19));
        content.addView(muted("Reference is optional"));
        EditText reference = NativeUi.input(this, "Reference (optional)", dark, false);
        content.addView(reference);
        RadioGroup strengths = new RadioGroup(this);
        strengths.setOrientation(LinearLayout.VERTICAL);
        String[] values = {"weak", "fair", "good", "strong"};
        String[] labels = {"Weak · 8 characters", "Fair · 10 characters", "Good · 12 characters", "Strong · 16 characters"};
        for (int index = 0; index < values.length; index++) {
            RadioButton option = new RadioButton(this);
            option.setId(View.generateViewId());
            option.setText(labels[index]);
            option.setTextSize(14);
            option.setTextColor(NativeUi.color(this, dark, "#0F172A", "#E2E8F0"));
            option.setChecked(index == 2);
            strengths.addView(option);
        }
        content.addView(strengths);
        TextView generated = NativeUi.text(this, "", 15,
                NativeUi.color(this, dark, "#0F172A", "#E2E8F0"));
        generated.setTypeface(android.graphics.Typeface.MONOSPACE);
        generated.setBackground(NativeUi.box(this, 12,
                NativeUi.color(this, dark, "#EFF6FF", "#0F172A"),
                NativeUi.color(this, dark, "#BFDBFE", "#294466"), 1));
        NativeUi.padding(this, generated, 12, 12);
        generated.setVisibility(View.GONE);
        content.addView(generated);
        TextView generatorError = NativeUi.text(this, "", 12, Color.parseColor(dark ? "#F87171" : "#DC2626"));
        generatorError.setVisibility(View.GONE);
        content.addView(generatorError);
        Button generate = NativeUi.button(this, "Generate password", true, dark);
        Button copy = NativeUi.button(this, "Copy", false, dark);
        Button add = NativeUi.button(this, "Add password", true, dark);
        copy.setEnabled(false);
        add.setEnabled(false);
        Runnable invalidate = () -> {
            generatedPassword = "";
            generatedReference = "";
            generated.setText("");
            generated.setVisibility(View.GONE);
            copy.setEnabled(false);
            add.setEnabled(false);
        };
        reference.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) { invalidate.run(); }
            @Override public void afterTextChanged(Editable text) {}
        });
        strengths.setOnCheckedChangeListener((group, checkedId) -> invalidate.run());
        generate.setOnClickListener(view -> {
            try {
                int checked = strengths.getCheckedRadioButtonId();
                String preset = "good";
                for (int index = 0; index < values.length; index++) {
                    if (strengths.getChildAt(index).getId() == checked) preset = values[index];
                }
                generatedReference = reference.getText().toString().trim();
                generatedPassword = generateSidebarPassword(generatedReference, preset);
                generated.setText(generatedPassword);
                generated.setVisibility(View.VISIBLE);
                generatorError.setVisibility(View.GONE);
                copy.setEnabled(true);
                add.setEnabled(true);
            } catch (Exception error) {
                generatedPassword = "";
                generatedReference = "";
                generated.setVisibility(View.GONE);
                copy.setEnabled(false);
                add.setEnabled(false);
                generatorError.setText(error.getMessage());
                generatorError.setVisibility(View.VISIBLE);
            }
        });
        copy.setOnClickListener(view -> copyText(generatedPassword, "Generated password"));
        add.setOnClickListener(view -> {
            if (generatedPassword.length() == 0) return;
            String referenceValue = generatedReference;
            String passwordValue = generatedPassword;
            closeSidebar();
            showEditor(null, referenceValue, passwordValue);
        });
        content.addView(generate);
        content.addView(copy);
        content.addView(add);

        content.addView(heading("Security", 19));
        Button security = NativeUi.button(this, plainMode ? "Set master password" : "Change master password", false, dark);
        security.setOnClickListener(view -> { closeSidebar(); showSecurityDialog(false); });
        content.addView(security);
        if (!plainMode) {
            Button remove = NativeUi.button(this, "Remove master password", false, dark);
            remove.setOnClickListener(view -> { closeSidebar(); showSecurityDialog(true); });
            content.addView(remove);
        }
        content.addView(heading("Project links", 19));
        TextView telegram = NativeUi.text(this, "Telegram: IMMORTAL_MGS", 14,
                NativeUi.color(this, dark, "#2563EB", "#60A5FA"));
        telegram.setOnClickListener(view -> openLink("https://t.me/IMMORTAL_MGS"));
        content.addView(telegram);
        TextView github = NativeUi.text(this, "GitHub", 14,
                NativeUi.color(this, dark, "#2563EB", "#60A5FA"));
        github.setOnClickListener(view -> openLink("https://github.com/nariman1988/.txt"));
        content.addView(github);
        scroll.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        panel.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return panel;
    }

    private void toggleSidebar() {
        if (sidebarOpen) {
            closeSidebar();
            return;
        }
        sidebarOpen = true;
        if (sidebarPanel != null) {
            sidebarPanel.clearAnimation();
            sidebarPanel.setAlpha(1f);
            sidebarPanel.setVisibility(View.VISIBLE);
            sidebarPanel.startAnimation(AnimationUtils.loadAnimation(this, R.anim.sidebar_enter));
        }
        if (sidebarDim != null) {
            sidebarDim.setVisibility(View.VISIBLE);
            sidebarDim.setAlpha(0f);
            sidebarDim.animate().alpha(1f).setDuration(200).start();
        }
    }

    private void closeSidebar() {
        sidebarOpen = false;
        if (sidebarPanel == null || sidebarPanel.getVisibility() != View.VISIBLE) {
            if (sidebarDim != null) sidebarDim.setVisibility(View.GONE);
            return;
        }
        Animation exit = AnimationUtils.loadAnimation(this, R.anim.sidebar_exit);
        exit.setAnimationListener(new Animation.AnimationListener() {
            @Override public void onAnimationStart(Animation animation) {}
            @Override public void onAnimationEnd(Animation animation) {
                if (sidebarPanel != null) {
                    sidebarPanel.setVisibility(View.GONE);
                    sidebarPanel.setAlpha(1f);
                }
                if (sidebarDim != null) sidebarDim.setVisibility(View.GONE);
            }
            @Override public void onAnimationRepeat(Animation animation) {}
        });
        sidebarPanel.startAnimation(exit);
        if (sidebarDim != null) sidebarDim.animate().alpha(0f).setDuration(180).start();
    }

    private void toggleTheme() {
        dark = !dark;
        VaultRepository.setDark(this, dark);
        AppCompatDelegate.setDefaultNightMode(dark
                ? AppCompatDelegate.MODE_NIGHT_YES : AppCompatDelegate.MODE_NIGHT_NO);
        recreate();
    }

    private void openLink(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception error) {
            toast("No app available for this link");
        }
    }

    private char randomCharacter(String characters) {
        int value = VaultCrypto.randomBytes(1)[0] & 0xff;
        return characters.charAt(value % characters.length());
    }

    private String randomString(int length, String characters) {
        StringBuilder result = new StringBuilder();
        for (int index = 0; index < length; index++) result.append(randomCharacter(characters));
        return result.toString();
    }

    private String generateSidebarPassword(String reference, String preset) {
        int length = 12;
        int digits = 4;
        int symbols = 1;
        if ("weak".equals(preset)) { length = 8; digits = 0; symbols = 0; }
        else if ("fair".equals(preset)) { length = 10; digits = 2; symbols = 0; }
        else if ("strong".equals(preset)) { length = 16; digits = 6; symbols = 2; }
        String clean = reference == null ? "" : reference.replaceAll("[^A-Za-z0-9]", "");
        if (reference != null && reference.trim().length() > 0 && clean.length() == 0) {
            throw new IllegalArgumentException("Use letters or numbers in the reference, or leave it blank.");
        }
        int baseLength = Math.max(1, length - digits - symbols);
        StringBuilder base = new StringBuilder();
        if (clean.length() == 0) {
            base.append(randomString(baseLength, "abcdefghijkmnpqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ"));
        } else {
            while (base.length() < baseLength) base.append(clean);
            base.setLength(baseLength);
            String value = base.toString();
            base = new StringBuilder(Character.toUpperCase(value.charAt(0)) + value.substring(1).toLowerCase(Locale.US));
        }
        StringBuilder result = new StringBuilder(base);
        result.append(randomString(digits, "23456789"));
        result.append(randomString(symbols, "@#$%&*"));
        return result.toString();
    }

    private String randomPassword(int length) {
        return randomString(length, "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789!@#$%&*");
    }

    private void showDetails(VaultEntry entry) {
        if (entry == null) return;
        screen = "details";
        detailEntry = entry;
        editingEntry = null;
        closeSidebar();
        root.removeAllViews();
        LinearLayout content = screenContent();
        LinearLayout head = NativeUi.row(this);
        Button back = NativeUi.button(this, "← Back", false, dark);
        back.setOnClickListener(view -> showMain());
        head.addView(back);
        Button edit = NativeUi.button(this, "Edit", true, dark);
        edit.setOnClickListener(view -> showEditor(entry, "", ""));
        head.addView(edit, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        content.addView(head);
        content.addView(heading(entry.site, 28));
        content.addView(muted(entry.url.length() == 0 ? "No URL saved" : entry.url));
        content.addView(heading("Account label", 15));
        content.addView(muted(entry.accountLabel.length() == 0 ? "No account label saved" : entry.accountLabel));

        LinearLayout passwordBox = NativeUi.column(this);
        NativeUi.padding(this, passwordBox, 16, 14);
        passwordBox.setBackground(NativeUi.box(this, 16,
                NativeUi.color(this, dark, "#EFF6FF", "#111C33"),
                NativeUi.color(this, dark, "#BFDBFE", "#294466"), 1));
        passwordBox.addView(heading("Password", 15));
        boolean visible = visiblePasswords.contains(entry.id);
        String displayed = visible ? entry.password : repeatDots(entry.password.length());
        TextView password = NativeUi.text(this, displayed, 19,
                NativeUi.color(this, dark, "#0F172A", "#E2E8F0"));
        password.setTypeface(android.graphics.Typeface.MONOSPACE);
        passwordBox.addView(password);
        LinearLayout passwordActions = NativeUi.row(this);
        Button show = NativeUi.button(this, visible ? "Hide" : "Show", false, dark);
        show.setOnClickListener(view -> {
            if (!visiblePasswords.add(entry.id)) visiblePasswords.remove(entry.id);
            showDetails(entry);
        });
        Button copy = NativeUi.button(this, "Copy", true, dark);
        copy.setOnClickListener(view -> copyText(entry.password, entry.site + " password"));
        passwordActions.addView(show);
        passwordActions.addView(copy);
        passwordBox.addView(passwordActions);
        content.addView(passwordBox);

        content.addView(heading("Labels & other details", 17));
        content.addView(muted("Hold a label row to rearrange it."));
        RecyclerView fields = new RecyclerView(this);
        fields.setLayoutManager(new LinearLayoutManager(this));
        fields.setNestedScrollingEnabled(true);
        FieldAdapter fieldAdapter = new FieldAdapter(entry.fields, false, dark, new FieldAdapter.Listener() {
            @Override public void copy(String value, String label) { copyText(value, label); }
            @Override public void changed() {}
        });
        fields.setAdapter(fieldAdapter);
        final boolean[] fieldMoved = {false};
        final List<List<VaultEntry.Field>> fieldOrderBeforeDrag = new ArrayList<>();
        NativeReorder.attach(fields, fieldAdapter, new NativeReorder.Listener() {
            @Override public void onMove(int from, int to) {
                if (fieldOrderBeforeDrag.isEmpty()) fieldOrderBeforeDrag.add(copyFields(entry.fields));
                fieldMoved[0] = true;
                fieldAdapter.moveItem(from, to);
            }
            @Override public void onDrop() {
                if (!fieldMoved[0]) {
                    fieldOrderBeforeDrag.clear();
                    return;
                }
                List<VaultEntry.Field> previous = fieldOrderBeforeDrag.isEmpty()
                        ? copyFields(entry.fields) : fieldOrderBeforeDrag.remove(0);
                fieldMoved[0] = false;
                fieldOrderBeforeDrag.clear();
                if (saveVault(false)) {
                    toast("Label order updated");
                } else {
                    entry.fields.clear();
                    entry.fields.addAll(previous);
                    fieldAdapter.notifyDataSetChanged();
                    toast("Could not save label order");
                }
            }
        });
        content.addView(fields, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, NativeUi.dp(this, 280)));
        content.addView(heading("Notes", 17));
        content.addView(muted(entry.notes.length() == 0 ? "No notes saved" : entry.notes));
        setRootAnimated(scrollContainer(content));
    }

    private static String repeatDots(int length) {
        if (length <= 0) return "—";
        StringBuilder result = new StringBuilder();
        for (int index = 0; index < Math.min(length, 14); index++) result.append('•');
        return result.toString();
    }

    private List<VaultEntry.Field> copyFields(List<VaultEntry.Field> source) {
        List<VaultEntry.Field> result = new ArrayList<>();
        for (VaultEntry.Field field : source) result.add(new VaultEntry.Field(field.label, field.value));
        return result;
    }

    private VaultEntry copyEntry(VaultEntry source) {
        VaultEntry copy = new VaultEntry(source.site, source.password);
        copy.id = source.id;
        copy.accountLabel = source.accountLabel;
        copy.url = source.url;
        copy.notes = source.notes;
        copy.updated = source.updated;
        copy.fields.addAll(copyFields(source.fields));
        return copy;
    }

    private void showEditor(VaultEntry entry, String reference, String passwordValue) {
        screen = "editor";
        editingEntry = entry;
        closeSidebar();
        root.removeAllViews();
        LinearLayout content = screenContent();
        content.addView(heading(entry == null ? "New Password" : "Edit Password", 27));
        EditText site = NativeUi.input(this, "Website / App *", dark, false);
        site.setText(entry == null ? reference : entry.site);
        content.addView(site);
        EditText account = NativeUi.input(this, "Account label", dark, false);
        account.setText(entry == null ? "" : entry.accountLabel);
        content.addView(account);
        EditText url = NativeUi.input(this, "Website URL", dark, false);
        url.setText(entry == null ? "" : entry.url);
        content.addView(url);
        EditText password = NativeUi.input(this, "Password *", dark, false);
        password.setText(entry == null ? passwordValue : entry.password);
        password.setInputType(android.text.InputType.TYPE_CLASS_TEXT |
                android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        content.addView(password);
        TextView strength = muted("");
        content.addView(strength);
        TextWatcher strengthWatcher = new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {
                strength.setText(text.length() == 0 ? "Enter a password" : "Password strength: " + passwordStrength(text.toString()));
            }
            @Override public void afterTextChanged(Editable text) {}
        };
        password.addTextChangedListener(strengthWatcher);
        strengthWatcher.onTextChanged(password.getText(), 0, 0, 0);
        Button generate = NativeUi.button(this, "Generate strong password", false, dark);
        generate.setOnClickListener(view -> {
            password.setText(randomPassword(16));
            toast("Strong password generated");
        });
        content.addView(generate);

        content.addView(heading("Custom fields", 18));
        content.addView(muted("Hold a row to rearrange labels; edit the inputs normally."));
        List<VaultEntry.Field> editFields = entry == null ? new ArrayList<>() : copyFields(entry.fields);
        if (editFields.isEmpty()) {
            editFields.add(new VaultEntry.Field("Email", ""));
            editFields.add(new VaultEntry.Field("Username", ""));
        }
        RecyclerView fields = new RecyclerView(this);
        fields.setLayoutManager(new LinearLayoutManager(this));
        FieldAdapter fieldAdapter = new FieldAdapter(editFields, true, dark, new FieldAdapter.Listener() {
            @Override public void copy(String value, String label) {}
            @Override public void changed() {}
        });
        fields.setAdapter(fieldAdapter);
        NativeReorder.attach(fields, fieldAdapter, new NativeReorder.Listener() {
            @Override public void onMove(int from, int to) { fieldAdapter.moveItem(from, to); }
            @Override public void onDrop() {}
        });
        content.addView(fields, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, NativeUi.dp(this, 300)));
        Button addField = NativeUi.button(this, "+ Add another field", false, dark);
        addField.setOnClickListener(view -> fieldAdapter.addField());
        content.addView(addField);
        EditText notes = NativeUi.input(this, "Notes (optional)", dark, true);
        notes.setText(entry == null ? "" : entry.notes);
        content.addView(notes);

        LinearLayout actions = NativeUi.row(this);
        Button cancel = NativeUi.button(this, "Cancel", false, dark);
        cancel.setOnClickListener(view -> {
            if (detailEntry != null) showDetails(detailEntry);
            else showMain();
        });
        actions.addView(cancel);
        Button save = NativeUi.button(this, entry == null ? "Save Password" : "Save Changes", true, dark);
        save.setOnClickListener(view -> saveEditedEntry(entry, site, account, url, password, notes, fieldAdapter));
        actions.addView(save);
        content.addView(actions);
        setRootAnimated(scrollContainer(content));
    }

    private String passwordStrength(String value) {
        int score = 0;
        if (value.length() >= 8) score++;
        if (value.length() >= 12) score++;
        if (value.matches(".*[A-Z].*") && value.matches(".*[a-z].*")) score++;
        if (value.matches(".*[0-9].*")) score++;
        if (value.matches(".*[^A-Za-z0-9].*")) score++;
        if (score <= 1) return "Weak";
        if (score == 2) return "Fair";
        if (score == 3) return "Good";
        return "Strong";
    }

    private void saveEditedEntry(VaultEntry entry, EditText site, EditText account, EditText url,
                                 EditText password, EditText notes, FieldAdapter fieldAdapter) {
        String siteValue = site.getText().toString().trim();
        String passwordValue = password.getText().toString();
        if (siteValue.length() == 0 || passwordValue.length() == 0) {
            toast("Website / App and password are required");
            return;
        }

        // Build a candidate without mutating the saved object. If Android
        // storage rejects the write, the original entry remains intact.
        VaultEntry saved = entry == null ? new VaultEntry(siteValue, passwordValue) : copyEntry(entry);
        saved.site = siteValue;
        saved.accountLabel = account.getText().toString().trim();
        saved.url = url.getText().toString().trim();
        saved.password = passwordValue;
        saved.notes = notes.getText().toString().trim();
        saved.updated = System.currentTimeMillis();
        saved.fields.clear();
        for (VaultEntry.Field field : fieldAdapter.getFields()) {
            if (field.value.trim().length() > 0) {
                saved.fields.add(new VaultEntry.Field(field.label, field.value.trim()));
            }
        }

        List<VaultEntry> previous = new ArrayList<>(entries);
        if (entry == null) {
            entries.add(0, saved);
        } else {
            int index = entries.indexOf(entry);
            if (index < 0) {
                toast("This password is no longer in the vault");
                showMain();
                return;
            }
            entries.set(index, saved);
        }
        if (!saveVault(false)) {
            entries.clear();
            entries.addAll(previous);
            if (entryAdapter != null) filterVisibleEntries();
            toast("Could not save this password");
            return;
        }
        toast(entry == null ? "Password saved" : "Password updated");
        if (detailEntry != null) {
            detailEntry = saved;
            showDetails(saved);
        } else {
            showMain();
        }
    }

    private void confirmDelete(VaultEntry entry) {
        new AlertDialog.Builder(this)
                .setTitle("Delete this password?")
                .setMessage(entry.site + "\nThis action cannot be undone.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Delete", (dialog, which) -> {
                    List<VaultEntry> previous = new ArrayList<>(entries);
                    entries.remove(entry);
                    visiblePasswords.remove(entry.id);
                    if (saveVault(false)) {
                        toast("Deleted");
                        showMain();
                    } else {
                        entries.clear();
                        entries.addAll(previous);
                        if (entryAdapter != null) filterVisibleEntries();
                        toast("Could not delete this password");
                    }
                })
                .show();
    }

    private void showExportDialog() {
        LinearLayout content = screenContent();
        content.addView(muted("Choose a format, create the export, then copy it or save it with Android."));
        RadioGroup type = new RadioGroup(this);
        type.setOrientation(LinearLayout.VERTICAL);
        RadioButton readable = new RadioButton(this);
        readable.setId(View.generateViewId());
        readable.setText("Readable text (.txt)");
        readable.setChecked(true);
        RadioButton json = new RadioButton(this);
        json.setId(View.generateViewId());
        json.setText("JSON (.json)");
        RadioButton encrypted = new RadioButton(this);
        encrypted.setId(View.generateViewId());
        encrypted.setText("Encrypted .txt");
        type.addView(readable);
        type.addView(json);
        type.addView(encrypted);
        content.addView(type);
        EditText exportPassword = NativeUi.input(this, "Export password (required for encrypted)", dark, false);
        exportPassword.setInputType(android.text.InputType.TYPE_CLASS_TEXT |
                android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        exportPassword.setVisibility(View.GONE);
        content.addView(exportPassword);

        // This is deliberately a non-selectable TextView. Copy is provided by
        // a button; no browser-style export textarea/selection exception is needed.
        TextView output = NativeUi.text(this, VaultText.toReadableText(entries), 14,
                NativeUi.color(this, dark, "#0F172A", "#E2E8F0"));
        output.setTypeface(android.graphics.Typeface.MONOSPACE);
        output.setBackground(NativeUi.box(this, 12,
                NativeUi.color(this, dark, "#F8FAFC", "#0F172A"),
                NativeUi.color(this, dark, "#CBD5E1", "#334155"), 1));
        NativeUi.padding(this, output, 14, 12);
        content.addView(output);
        Button create = NativeUi.button(this, "Create export", true, dark);
        Button copy = NativeUi.button(this, "Copy text", false, dark);
        Button save = NativeUi.button(this, "Save file", false, dark);
        copy.setEnabled(false);
        save.setEnabled(false);
        final String[] filename = {"txt-passwords.txt"};

        type.setOnCheckedChangeListener((group, checkedId) -> {
            exportPassword.setVisibility(checkedId == encrypted.getId() ? View.VISIBLE : View.GONE);
            pendingSaveContent = null;
            pendingSaveName = null;
            copy.setEnabled(false);
            save.setEnabled(false);
            try {
                if (encrypted.isChecked()) {
                    filename[0] = "txt-passwords-encrypted.txt";
                    output.setText("Choose an export password and tap Create export.");
                } else if (json.isChecked()) {
                    filename[0] = "txt-passwords.json";
                    output.setText(VaultText.toJson(entries));
                } else {
                    filename[0] = "txt-passwords.txt";
                    output.setText(VaultText.toReadableText(entries));
                }
            } catch (Exception error) {
                output.setText("");
                toast(error.getMessage() == null ? "Could not preview this export" : error.getMessage());
            }
        });
        create.setOnClickListener(view -> {
            try {
                String plain = VaultText.toReadableText(entries);
                if (encrypted.isChecked()) {
                    String password = exportPassword.getText().toString();
                    if (password.length() < 8) throw new IllegalArgumentException("Use at least 8 characters for the export password.");
                    output.setText(VaultText.encryptExport(plain, password).toString());
                    filename[0] = "txt-passwords-encrypted.txt";
                } else if (json.isChecked()) {
                    output.setText(VaultText.toJson(entries));
                    filename[0] = "txt-passwords.json";
                } else {
                    output.setText(plain);
                    filename[0] = "txt-passwords.txt";
                }
                pendingSaveContent = output.getText().toString();
                pendingSaveName = filename[0];
                copy.setEnabled(true);
                save.setEnabled(true);
                toast("Export ready");
            } catch (Exception error) {
                pendingSaveContent = null;
                pendingSaveName = null;
                copy.setEnabled(false);
                save.setEnabled(false);
                toast(error.getMessage() == null ? "Could not create export" : error.getMessage());
            }
        });
        copy.setOnClickListener(view -> {
            if (pendingSaveContent != null) copyText(pendingSaveContent, "Vault export");
        });
        save.setOnClickListener(view -> {
            if (pendingSaveContent == null) {
                toast("Create an export first");
                return;
            }
            launchSaveFile();
        });
        content.addView(create);
        content.addView(copy);
        content.addView(save);
        new AlertDialog.Builder(this).setTitle("Export passwords").setView(scrollContainer(content))
                .setNegativeButton("Close", null).show();
    }

    private void showImportDialog() {
        LinearLayout content = screenContent();
        importInput = NativeUi.input(this, "Paste readable text, JSON, or encrypted .txt", dark, true);
        content.addView(importInput);
        EditText password = NativeUi.input(this, "Password for encrypted import", dark, false);
        content.addView(password);
        Button choose = NativeUi.button(this, "Choose .txt / JSON file", false, dark);
        choose.setOnClickListener(view -> launchImportFile());
        content.addView(choose);
        Button importButton = NativeUi.button(this, "Import passwords", true, dark);
        importButton.setOnClickListener(view -> {
            try {
                List<VaultEntry> imported;
                try {
                    imported = VaultText.parse(importInput.getText().toString());
                } catch (VaultText.EncryptedExportException encrypted) {
                    String plain = VaultText.decryptExport(encrypted.record, password.getText().toString());
                    imported = VaultText.parse(plain);
                }
                if (imported.isEmpty()) throw new IllegalArgumentException("No passwords were found.");
                List<VaultEntry> previous = new ArrayList<>(entries);
                entries.addAll(0, imported);
                if (!saveVault(false)) {
                    entries.clear();
                    entries.addAll(previous);
                    if (entryAdapter != null) filterVisibleEntries();
                    return;
                }
                toast("Imported " + imported.size() + " password(s)");
                showMain();
            } catch (Exception error) {
                toast(error.getMessage() == null ? "Could not import this export" : error.getMessage());
            }
        });
        content.addView(importButton);
        new AlertDialog.Builder(this).setTitle("Import passwords").setView(scrollContainer(content))
                .setNegativeButton("Cancel", null).show();
    }

    private void showSecurityDialog(boolean remove) {
        LinearLayout content = screenContent();
        EditText current = NativeUi.input(this, "Current master password", dark, false);
        if (plainMode) current.setVisibility(View.GONE);
        content.addView(current);
        EditText next = NativeUi.input(this, remove ? "New password not required" : "New master password", dark, false);
        if (remove) next.setVisibility(View.GONE);
        else content.addView(next);
        EditText confirmation = null;
        if (!remove) {
            confirmation = NativeUi.input(this, "Confirm new master password", dark, false);
            content.addView(confirmation);
        }
        final EditText confirmed = confirmation;
        Button action = NativeUi.button(this, remove ? "Remove master password" : "Change master password", true, dark);
        action.setOnClickListener(view -> {
            try {
                if (!plainMode) {
                    JSONObject record = VaultRepository.loadRecord(this);
                    byte[] salt = VaultCrypto.decode(record.getString("salt"));
                    SecretKey verified = VaultCrypto.deriveKey(current.getText().toString(), salt,
                            record.optInt("iterations", VaultCrypto.PBKDF2_ITERATIONS));
                    VaultRepository.decryptEntries(record, verified);
                }
                if (remove) {
                    VaultRepository.saveRecord(this, VaultRepository.createRecord(entries, null, null,
                            vaultIterations, true));
                    plainMode = true;
                    vaultKey = null;
                    vaultSalt = null;
                    toast("Master password removed");
                } else {
                    String nextValue = next.getText().toString();
                    if (nextValue.length() < 8) throw new IllegalArgumentException("Use at least 8 characters.");
                    if (!nextValue.equals(confirmed.getText().toString())) throw new IllegalArgumentException("Passwords do not match.");
                    byte[] salt = VaultCrypto.randomBytes(16);
                    SecretKey key = VaultCrypto.deriveKey(nextValue, salt, VaultCrypto.PBKDF2_ITERATIONS);
                    VaultRepository.saveRecord(this, VaultRepository.createRecord(entries, key, salt,
                            VaultCrypto.PBKDF2_ITERATIONS, false));
                    vaultKey = key;
                    vaultSalt = salt;
                    vaultIterations = VaultCrypto.PBKDF2_ITERATIONS;
                    plainMode = false;
                    toast("Master password changed");
                }
                showMain();
            } catch (Exception error) {
                toast("Could not verify or update the master password");
            }
        });
        content.addView(action);
        new AlertDialog.Builder(this).setTitle(remove ? "Remove master password" : "Master password")
                .setView(scrollContainer(content)).setNegativeButton("Cancel", null).show();
    }

    private void launchImportFile() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        try {
            startActivityForResult(intent, REQUEST_IMPORT_FILE);
        } catch (Exception error) {
            toast("File picker unavailable");
        }
    }

    private void launchSaveFile() {
        if (pendingSaveContent == null) {
            toast("Create an export first");
            return;
        }
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        String name = pendingSaveName == null ? "txt-passwords.txt" : pendingSaveName;
        intent.setType(name.endsWith(".json") ? "application/json" : "text/plain");
        intent.putExtra(Intent.EXTRA_TITLE, name);
        try {
            startActivityForResult(intent, REQUEST_SAVE_FILE);
        } catch (Exception error) {
            toast("File picker unavailable — use Copy text");
        }
    }

    private String readUri(Uri uri) throws IOException {
        try (InputStream input = getContentResolver().openInputStream(uri)) {
            if (input == null) throw new IOException("Could not open file");
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
            return new String(output.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        try {
            if (requestCode == REQUEST_IMPORT_FILE && importInput != null) {
                importInput.setText(readUri(data.getData()));
                toast("File loaded — tap Import passwords");
            } else if (requestCode == REQUEST_SAVE_FILE) {
                try (OutputStream output = getContentResolver().openOutputStream(data.getData())) {
                    if (output == null) throw new IOException("Could not open output");
                    output.write((pendingSaveContent == null ? "" : pendingSaveContent).getBytes(StandardCharsets.UTF_8));
                    output.flush();
                }
                toast("File saved locally");
                pendingSaveContent = null;
                pendingSaveName = null;
            }
        } catch (Exception error) {
            toast("Could not read or write the selected file");
        }
    }

    @Override
    public void onBackPressed() {
        if (sidebarOpen) {
            closeSidebar();
            return;
        }
        if ("editor".equals(screen)) {
            if (detailEntry != null) showDetails(detailEntry);
            else showMain();
            return;
        }
        if ("details".equals(screen)) {
            showMain();
            return;
        }
        if ("main".equals(screen) && unlocked) {
            lockVault();
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        if (loadingScreen != null) {
            loadingScreen.cancel();
            loadingScreen = null;
        }
        vaultKey = null;
        vaultSalt = null;
        super.onDestroy();
    }
}
