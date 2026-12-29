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
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.AdapterView;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.widget.NestedScrollView;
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
    private FrameLayout editorOverlay;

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
        @Override public void move(VaultEntry entry, int direction) {
            moveEntry(entry, direction);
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
        configureWindowInsets();
        loadingScreen = new LoadingScreen(this, dark);
        setRoot(loadingScreen);
        loadingScreen.start(this::initializeVault);
    }

    private void configureWindowInsets() {
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);
        root.setClipToPadding(true);
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, windowInsets) -> {
            Insets bars = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars());
            Insets cutout = windowInsets.getInsets(WindowInsetsCompat.Type.displayCutout());
            Insets ime = windowInsets.getInsets(WindowInsetsCompat.Type.ime());
            int top = Math.max(bars.top, cutout.top) + NativeUi.dp(this, 8);
            int bottom = Math.max(Math.max(bars.bottom, cutout.bottom), ime.bottom)
                    + NativeUi.dp(this, 8);
            int left = Math.max(bars.left, cutout.left);
            int right = Math.max(bars.right, cutout.right);
            view.setPadding(left, top, right, bottom);
            return windowInsets;
        });
        WindowCompat.getInsetsController(getWindow(), root)
                .setAppearanceLightStatusBars(!dark);
        WindowCompat.getInsetsController(getWindow(), root)
                .setAppearanceLightNavigationBars(!dark);
        ViewCompat.requestApplyInsets(root);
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

    private NestedScrollView nestedScrollContainer(LinearLayout content) {
        NestedScrollView scroll = new NestedScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        scroll.setBackgroundColor(NativeUi.color(this, dark, "#FFFFFF", "#0F172A"));
        scroll.addView(content, new FrameLayout.LayoutParams(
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
        removeEditorOverlay();

        LinearLayout screen = NativeUi.column(this);
        LinearLayout top = NativeUi.row(this);
        NativeUi.padding(this, top, 20, 12);
        Button back = NativeUi.button(this, "Back", false, dark);
        back.setTextSize(14);
        back.setMinHeight(NativeUi.dp(this, 48));
        back.setOnClickListener(view -> onBackPressed());
        top.addView(back, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        screen.addView(top);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setBackgroundColor(NativeUi.color(this, dark, "#FFFFFF", "#0F172A"));
        LinearLayout content = NativeUi.column(this);
        content.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.CENTER_VERTICAL);
        NativeUi.padding(this, content, 20, 24);

        TextView logo = NativeUi.logoMark(this, true, dark);
        content.addView(logo, new LinearLayout.LayoutParams(
                NativeUi.dp(this, 72), NativeUi.dp(this, 72)));
        content.addView(NativeUi.space(this, 18));
        TextView title = heading(setup ? "Create your master password" : "Vault Locked", 24);
        title.setGravity(Gravity.CENTER);
        content.addView(title);
        TextView subtitle = muted(setup
                ? "Choose a master password to encrypt your vault"
                : "Enter your master password to unlock.");
        subtitle.setTextSize(15);
        subtitle.setGravity(Gravity.CENTER);
        content.addView(subtitle);
        content.addView(NativeUi.space(this, 22));

        EditText password = NativeUi.input(this, "Master password", dark, false);
        password.setInputType(android.text.InputType.TYPE_CLASS_TEXT |
                android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        password.setGravity(Gravity.CENTER);
        if (!setup && record != null && "plain".equals(record.optString("mode"))) password.setVisibility(View.GONE);
        LinearLayout passwordRow = authPasswordRow(password);
        if (!setup && record != null && "plain".equals(record.optString("mode"))) {
            passwordRow.setVisibility(View.GONE);
        }
        content.addView(passwordRow);

        EditText confirmation = null;
        LinearLayout confirmationRow = null;
        CheckBox noMaster = null;
        LinearLayout warning = null;
        if (setup) {
            content.addView(NativeUi.space(this, 12));
            confirmation = NativeUi.input(this, "Confirm master password", dark, false);
            confirmation.setInputType(android.text.InputType.TYPE_CLASS_TEXT |
                    android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
            confirmation.setGravity(Gravity.CENTER);
            confirmationRow = authPasswordRow(confirmation);
            content.addView(confirmationRow);
            content.addView(NativeUi.space(this, 12));
            noMaster = new CheckBox(this);
            noMaster.setText("Continue without a master password");
            noMaster.setTextColor(NativeUi.blue(this, dark));
            noMaster.setTextSize(14);
            noMaster.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            noMaster.setButtonTintList(android.content.res.ColorStateList.valueOf(NativeUi.blue(this, dark)));
            content.addView(noMaster);

            warning = NativeUi.column(this);
            warning.setBackground(NativeUi.box(this, 16, NativeUi.blueSurface(this, dark),
                    NativeUi.blueBorder(this, dark), 1));
            NativeUi.padding(this, warning, 16, 16);
            TextView warningText = NativeUi.text(this,
                    "Without a master password, your entries are stored unencrypted on this device.",
                    14, NativeUi.mutedText(this, dark));
            warningText.setGravity(Gravity.CENTER);
            warningText.setLineSpacing(0, 1.4f);
            warning.addView(warningText);
            warning.setVisibility(View.GONE);
            content.addView(warning, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        authError = NativeUi.text(this, "", 13, Color.parseColor(dark ? "#F87171" : "#DC2626"));
        authError.setGravity(Gravity.CENTER);
        authError.setVisibility(View.GONE);
        content.addView(authError);
        Button action = NativeUi.button(this, setup ? "Create vault" :
                (record != null && "plain".equals(record.optString("mode")) ? "Open vault" : "Unlock"), true, dark);
        action.setMinHeight(NativeUi.dp(this, 52));
        final EditText confirmed = confirmation;
        final CheckBox withoutPassword = noMaster;
        final LinearLayout fields = passwordRow;
        final LinearLayout confirmFields = confirmationRow;
        final LinearLayout warningBox = warning;
        action.setOnClickListener(view -> {
            if (setup) createVault(password.getText().toString(), confirmed.getText().toString(),
                    withoutPassword.isChecked());
            else if (record != null && "plain".equals(record.optString("mode"))) unlockPlain(record);
            else unlockVault(record, password.getText().toString());
        });
        if (setup) {
            noMaster.setOnCheckedChangeListener((buttonView, isChecked) -> {
                fields.setVisibility(isChecked ? View.GONE : View.VISIBLE);
                confirmFields.setVisibility(isChecked ? View.GONE : View.VISIBLE);
                warningBox.setVisibility(isChecked ? View.VISIBLE : View.GONE);
                action.setText(isChecked ? "Create vault without password" : "Create vault");
                authError.setVisibility(View.GONE);
            });
        }
        content.addView(action, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        content.addView(NativeUi.space(this, 14));
        TextView hint = muted(setup
                ? "Use at least 8 characters. You will need this password to unlock your vault."
                : "Your passwords are encrypted on this device.");
        hint.setTextSize(13);
        hint.setGravity(Gravity.CENTER);
        hint.setLineSpacing(0, 1.35f);
        content.addView(hint);
        scroll.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        screen.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        setRootAnimated(screen);
    }

    private LinearLayout authPasswordRow(EditText input) {
        LinearLayout row = NativeUi.row(this);
        row.addView(input, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        row.addView(new View(this), new LinearLayout.LayoutParams(NativeUi.dp(this, 10), 1));
        Button show = NativeUi.smallButton(this, "Show", false, dark);
        show.setMinHeight(NativeUi.dp(this, 48));
        show.setTextSize(14);
        show.setOnClickListener(view -> {
            boolean hidden = (input.getInputType()
                    & android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD) != 0;
            input.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                    | (hidden ? android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                    : android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD));
            show.setText(hidden ? "Hide" : "Show");
            input.setSelection(input.getText().length());
        });
        row.addView(show, new LinearLayout.LayoutParams(NativeUi.dp(this, 82),
                ViewGroup.LayoutParams.WRAP_CONTENT));
        return row;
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
        removeEditorOverlay();
        screen = "main";
        detailEntry = null;
        editingEntry = null;
        sidebarOpen = false;
        orderBeforeDrag = null;
        FrameLayout frame = new FrameLayout(this);
        LinearLayout main = NativeUi.column(this);
        main.setBackgroundColor(NativeUi.color(this, dark, "#FFFFFF", "#0F172A"));
        main.addView(buildTopBar());

        LinearLayout content = NativeUi.column(this);
        NativeUi.padding(this, content, 16, 20);
        LinearLayout head = NativeUi.column(this);
        LinearLayout titleGroup = NativeUi.column(this);
        titleGroup.addView(heading("All Passwords", 28));
        countView = muted("0 saved");
        titleGroup.addView(countView);
        boolean narrow = getResources().getDisplayMetrics().widthPixels < NativeUi.dp(this, 820);
        if (narrow) {
            head.addView(titleGroup);
            head.addView(NativeUi.space(this, 10));
            head.addView(buildPasswordHint());
        } else {
            LinearLayout headRow = NativeUi.row(this);
            headRow.addView(titleGroup, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            headRow.addView(buildPasswordHint());
            head.addView(headRow);
        }
        content.addView(head);
        content.addView(NativeUi.space(this, 16));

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
        int sidebarWidth = Math.min(NativeUi.dp(this, 320),
                (int) (getResources().getDisplayMetrics().widthPixels * 0.85f));
        frame.addView(sidebarPanel, new FrameLayout.LayoutParams(sidebarWidth,
                ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START));
        setRootAnimated(frame);
        updateEmptyState();
    }

    private View buildTopBar() {
        boolean narrow = getResources().getDisplayMetrics().widthPixels < NativeUi.dp(this, 820);
        LinearLayout bar = NativeUi.column(this);
        bar.setBackground(NativeUi.box(this, 0, NativeUi.cardBackground(this, dark),
                NativeUi.border(this, dark), 1));
        LinearLayout top = NativeUi.row(this);
        NativeUi.padding(this, top, 12, 10);

        ImageButton menu = NativeUi.iconButton(this, R.drawable.ic_menu, NativeUi.blue(this, dark),
                "Open sidebar", 44, true, dark);
        menu.setOnClickListener(view -> toggleSidebar());
        top.addView(menu, new LinearLayout.LayoutParams(NativeUi.dp(this, 44), NativeUi.dp(this, 44)));
        top.addView(new View(this), new LinearLayout.LayoutParams(NativeUi.dp(this, 8), 1));
        TextView brand = NativeUi.logoMark(this, false, dark);
        top.addView(brand, new LinearLayout.LayoutParams(NativeUi.dp(this, 44), NativeUi.dp(this, 44)));
        if (!narrow) {
            top.addView(new View(this), new LinearLayout.LayoutParams(NativeUi.dp(this, 8), 1));
            top.addView(heading(".txt", 20));
            top.addView(buildSearch(), new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        } else {
            top.addView(new View(this), new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        }

        ImageButton lock = NativeUi.iconButton(this, R.drawable.ic_lock, NativeUi.blue(this, dark),
                "Lock vault", 44, true, dark);
        lock.setOnClickListener(view -> lockVault());
        top.addView(lock, new LinearLayout.LayoutParams(NativeUi.dp(this, 44), NativeUi.dp(this, 44)));
        top.addView(new View(this), new LinearLayout.LayoutParams(NativeUi.dp(this, 8), 1));
        boolean veryNarrow = getResources().getDisplayMetrics().widthPixels < NativeUi.dp(this, 360);
        Button add = NativeUi.buttonWithIcon(this, veryNarrow ? "Add" : "Add Password", true, dark,
                R.drawable.ic_plus);
        add.setContentDescription("Add password");
        add.setTextSize(narrow ? 12 : 14);
        add.setPadding(NativeUi.dp(this, narrow ? 12 : 18), NativeUi.dp(this, 10),
                NativeUi.dp(this, narrow ? 12 : 18), NativeUi.dp(this, 10));
        add.setMinHeight(NativeUi.dp(this, 44));
        add.setOnClickListener(view -> openAdd());
        top.addView(add, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                NativeUi.dp(this, 44)));
        bar.addView(top);

        if (narrow) {
            LinearLayout.LayoutParams searchParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            searchParams.setMargins(NativeUi.dp(this, 12), NativeUi.dp(this, 2),
                    NativeUi.dp(this, 12), NativeUi.dp(this, 10));
            bar.addView(buildSearch(), searchParams);
        }
        bar.addView(NativeUi.divider(this, dark), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 1));
        return bar;
    }

    private FrameLayout buildSearch() {
        FrameLayout wrap = new FrameLayout(this);
        EditText search = NativeUi.input(this, "Search website / app…", dark, false);
        search.setText(searchQuery);
        search.setTextSize(14);
        search.setPadding(NativeUi.dp(this, 14), NativeUi.dp(this, 10),
                NativeUi.dp(this, 44), NativeUi.dp(this, 10));
        search.setBackground(NativeUi.pill(this, NativeUi.blueSurface(this, dark),
                NativeUi.blueBorder(this, dark), 1));
        search.setMinHeight(NativeUi.dp(this, 44));
        NativeUi.setIcon(search, R.drawable.ic_search, NativeUi.blue(this, dark), 20);
        search.setCompoundDrawablePadding(NativeUi.dp(this, 10));
        search.setOnFocusChangeListener((view, hasFocus) -> view.setBackground(NativeUi.pill(this,
                hasFocus ? NativeUi.cardBackground(this, dark) : NativeUi.blueSurface(this, dark),
                hasFocus ? NativeUi.blue(this, dark) : NativeUi.blueBorder(this, dark), hasFocus ? 2 : 1)));
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {
                searchQuery = text.toString();
                if ("details".equals(screen)) showMain();
                else filterVisibleEntries();
            }
            @Override public void afterTextChanged(Editable text) {}
        });
        wrap.addView(search, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        ImageButton clear = NativeUi.iconButton(this, R.drawable.ic_close, NativeUi.blue(this, dark),
                "Clear search", 30, true, dark);
        clear.setBackground(NativeUi.pill(this, NativeUi.blueSurface(this, dark),
                NativeUi.blueBorder(this, dark), 1));
        clear.setOnClickListener(view -> {
            search.setText("");
            searchQuery = "";
            if ("details".equals(screen)) showMain();
            else filterVisibleEntries();
            search.requestFocus();
        });
        FrameLayout.LayoutParams clearParams = new FrameLayout.LayoutParams(
                NativeUi.dp(this, 30), NativeUi.dp(this, 30), Gravity.END | Gravity.CENTER_VERTICAL);
        clearParams.setMargins(0, 0, NativeUi.dp(this, 8), 0);
        wrap.addView(clear, clearParams);
        return wrap;
    }

    private LinearLayout buildPasswordHint() {
        LinearLayout hint = NativeUi.row(this);
        hint.setBackground(NativeUi.pill(this, NativeUi.blueSurface(this, dark),
                NativeUi.blueBorder(this, dark), 1));
        NativeUi.padding(this, hint, 12, 7);
        hint.addView(NativeUi.text(this, "Tap", 12, NativeUi.mutedText(this, dark)));
        hint.addView(new View(this), new LinearLayout.LayoutParams(NativeUi.dp(this, 4), 1));
        hint.addView(NativeUi.iconView(this, R.drawable.ic_eye, NativeUi.mutedText(this, dark), 16),
                new LinearLayout.LayoutParams(NativeUi.dp(this, 16), NativeUi.dp(this, 16)));
        hint.addView(new View(this), new LinearLayout.LayoutParams(NativeUi.dp(this, 4), 1));
        hint.addView(NativeUi.text(this, "to show or hide a password", 12,
                NativeUi.mutedText(this, dark)));
        return hint;
    }

    private void openAdd() {
        openAddWithValues("", "");
    }

    private void openAddWithValues(String reference, String password) {
        if (detailEntry != null) {
            detailEntry = null;
            showMain();
        }
        showEditor(null, reference, password);
    }

    private View buildEmptyState() {
        LinearLayout state = NativeUi.column(this);
        state.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.CENTER_VERTICAL);
        state.setBackground(NativeUi.dashedBox(this, 24, NativeUi.blueSurface(this, dark),
                NativeUi.blueBorder(this, dark), 2));
        NativeUi.padding(this, state, 24, 40);
        TextView icon = NativeUi.text(this, "+", 34, Color.WHITE);
        icon.setGravity(Gravity.CENTER);
        icon.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        icon.setBackground(NativeUi.pill(this, NativeUi.color(this, dark, "#2563EB", "#2563EB"),
                NativeUi.color(this, dark, "#2563EB", "#2563EB"), 0));
        icon.setElevation(NativeUi.dp(this, 8));
        state.addView(icon, new LinearLayout.LayoutParams(NativeUi.dp(this, 64), NativeUi.dp(this, 64)));
        state.addView(NativeUi.space(this, 16));
        emptyTitle = heading("Your vault is empty", 22);
        emptyTitle.setGravity(Gravity.CENTER);
        state.addView(emptyTitle);
        state.addView(NativeUi.space(this, 8));
        emptyMessage = muted("Tap the blue + button above to add your first password.\nWebsite and details on the left, password on the right.");
        emptyMessage.setTextSize(15);
        emptyMessage.setLineSpacing(0, 1.6f);
        emptyMessage.setGravity(Gravity.CENTER);
        state.addView(emptyMessage);
        emptyAdd = NativeUi.button(this, "+ Add your first password", true, dark);
        emptyAdd.setTextSize(15);
        emptyAdd.setMinHeight(NativeUi.dp(this, 50));
        emptyAdd.setOnClickListener(view -> openAdd());
        LinearLayout.LayoutParams addParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        addParams.setMargins(0, NativeUi.dp(this, 18), 0, 0);
        state.addView(emptyAdd, addParams);
        String exampleValue = "Example: Instagram • Work account • Email, Username, Phone • Password";
        android.text.SpannableString exampleSpan = new android.text.SpannableString(exampleValue);
        int exampleStart = exampleValue.indexOf("Instagram");
        exampleSpan.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD),
                exampleStart, exampleStart + "Instagram".length(),
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        TextView example = NativeUi.text(this, exampleValue, 13,
                NativeUi.mutedText(this, dark));
        example.setText(exampleSpan);
        example.setBackground(NativeUi.pill(this, NativeUi.cardBackground(this, dark),
                NativeUi.blueBorder(this, dark), 1));
        example.setPadding(NativeUi.dp(this, 14), NativeUi.dp(this, 8),
                NativeUi.dp(this, 14), NativeUi.dp(this, 8));
        example.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams exampleParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        exampleParams.setMargins(0, NativeUi.dp(this, 22), 0, 0);
        state.addView(example, exampleParams);
        ScrollView scroll = scrollContainer(state);
        scroll.setVerticalScrollBarEnabled(false);
        return scroll;
    }

    private View buildFooter() {
        LinearLayout footer = NativeUi.column(this);
        footer.setGravity(Gravity.CENTER_HORIZONTAL);
        footer.addView(NativeUi.space(this, 20));
        boolean compact = getResources().getDisplayMetrics().widthPixels < NativeUi.dp(this, 340);
        LinearLayout links = NativeUi.row(this);
        links.setGravity(Gravity.CENTER);
        TextView telegram = NativeUi.link(this,
                compact ? "Telegram" : "Telegram: IMMORTAL_MGS", R.drawable.ic_telegram, dark);
        telegram.setTextSize(12);
        telegram.setPadding(NativeUi.dp(this, 10), NativeUi.dp(this, 9),
                NativeUi.dp(this, 10), NativeUi.dp(this, 9));
        telegram.setMinHeight(NativeUi.dp(this, 44));
        telegram.setOnClickListener(view -> openLink("https://t.me/IMMORTAL_MGS"));
        TextView github = NativeUi.link(this, "GitHub", R.drawable.ic_github, dark);
        github.setTextSize(12);
        github.setPadding(NativeUi.dp(this, 10), NativeUi.dp(this, 9),
                NativeUi.dp(this, 10), NativeUi.dp(this, 9));
        github.setMinHeight(NativeUi.dp(this, 44));
        github.setOnClickListener(view -> openLink("https://github.com/nariman1988/.txt"));
        links.addView(telegram);
        links.addView(new View(this), new LinearLayout.LayoutParams(NativeUi.dp(this, 8), 1));
        links.addView(github);
        footer.addView(links, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView note = muted(plainMode
                ? "No master password • passwords are stored unencrypted on this device."
                : "Encrypted on this device with your master password.");
        note.setTextSize(12);
        note.setTextColor(NativeUi.subtleText(this, dark));
        note.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams noteParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        noteParams.setMargins(0, NativeUi.dp(this, 14), 0, 0);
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
                    ? "Tap the blue + button above to add your first password.\nWebsite and details on the left, password on the right."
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

    private void moveEntry(VaultEntry entry, int direction) {
        if (entryAdapter == null || entry == null) return;
        int from = entryAdapter.getItems().indexOf(entry);
        int to = from + direction;
        if (from < 0 || to < 0 || to >= entryAdapter.getItemCount()) return;
        if (orderBeforeDrag == null) orderBeforeDrag = new ArrayList<>(entries);
        entryAdapter.moveItem(from, to);
        entryAdapter.notifyItemMoved(from, to);
        persistEntryOrder();
    }

    private LinearLayout buildSidebar() {
        LinearLayout panel = NativeUi.column(this);
        panel.setVisibility(View.GONE);
        panel.setBackground(NativeUi.box(this, 0, NativeUi.cardBackground(this, dark),
                NativeUi.blueBorder(this, dark), 1));
        panel.setElevation(NativeUi.dp(this, 12));
        NativeUi.padding(this, panel, 20, 20);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(NativeUi.cardBackground(this, dark));
        LinearLayout content = NativeUi.column(this);
        LinearLayout head = NativeUi.row(this);
        head.addView(heading(".txt", 27));
        head.addView(new View(this), new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        ImageButton close = NativeUi.iconButton(this, R.drawable.ic_close, NativeUi.blue(this, dark),
                "Close sidebar", 38, true, dark);
        close.setBackground(NativeUi.pill(this, NativeUi.blueSurface(this, dark),
                NativeUi.blueBorder(this, dark), 1));
        close.setOnClickListener(view -> closeSidebar());
        head.addView(close, new LinearLayout.LayoutParams(NativeUi.dp(this, 38), NativeUi.dp(this, 38)));
        content.addView(head);
        content.addView(NativeUi.space(this, 18));
        sidebarSection(content, "Vault", false);

        sidebarAction(content, "Import passwords", false, 0,
                view -> { closeSidebar(); showImportDialog(); });
        sidebarAction(content, "Export passwords", false, 0,
                view -> { closeSidebar(); showExportDialog(); });
        sidebarAction(content, dark ? "Light mode" : "Dark mode", false, R.drawable.ic_moon,
                view -> toggleTheme());

        sidebarSection(content, "Password generator", true);
        LinearLayout generator = NativeUi.column(this);
        NativeUi.padding(this, generator, 16, 16);
        generator.setBackground(NativeUi.box(this, 18, NativeUi.blueSurface(this, dark),
                NativeUi.blueBorder(this, dark), 1));
        generator.addView(NativeUi.sectionLabel(this, "Password reference", dark));
        EditText reference = NativeUi.input(this, "e.g. Nariman", dark, false);
        LinearLayout.LayoutParams referenceParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        referenceParams.setMargins(0, NativeUi.dp(this, 6), 0, 0);
        generator.addView(reference, referenceParams);
        generator.addView(NativeUi.space(this, 14));
        generator.addView(NativeUi.sectionLabel(this, "Strength preset", dark));
        Spinner strengths = new Spinner(this);
        ArrayAdapter<String> strengthAdapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item, new String[]{"Weak", "Fair", "Good", "Strong"});
        strengthAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        strengths.setAdapter(strengthAdapter);
        strengths.setSelection(2);
        strengths.setSpinnerMode(Spinner.MODE_DROPDOWN);
        strengths.setBackground(NativeUi.box(this, 12, NativeUi.cardBackground(this, dark),
                NativeUi.blueBorder(this, dark), 1));
        strengths.setPadding(NativeUi.dp(this, 12), NativeUi.dp(this, 10),
                NativeUi.dp(this, 12), NativeUi.dp(this, 10));
        LinearLayout.LayoutParams strengthParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        strengthParams.setMargins(0, NativeUi.dp(this, 6), 0, 0);
        generator.addView(strengths, strengthParams);
        generator.addView(NativeUi.space(this, 12));
        Button generate = NativeUi.outlineButton(this, "Generate password", dark, 0);
        generate.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        generate.setMinHeight(NativeUi.dp(this, 48));
        LinearLayout.LayoutParams generateParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        generator.addView(generate, generateParams);
        TextView generatorHint = muted("The reference fills Website / App in the add form. You can edit it and add other labels.");
        generatorHint.setTextSize(12);
        generatorHint.setLineSpacing(0, 1.45f);
        LinearLayout.LayoutParams hintParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hintParams.setMargins(0, NativeUi.dp(this, 10), 0, 0);
        generator.addView(generatorHint, hintParams);

        TextView generated = NativeUi.text(this, "", 14, NativeUi.primaryText(this, dark));
        generated.setTypeface(android.graphics.Typeface.MONOSPACE);
        generated.setBackground(NativeUi.box(this, 12, NativeUi.cardBackground(this, dark),
                NativeUi.blueBorder(this, dark), 1));
        NativeUi.padding(this, generated, 12, 12);
        generated.setVisibility(View.GONE);
        LinearLayout.LayoutParams generatedParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        generatedParams.setMargins(0, NativeUi.dp(this, 12), 0, 0);
        generator.addView(generated, generatedParams);
        TextView generatorError = NativeUi.text(this, "", 12,
                Color.parseColor(dark ? "#F87171" : "#DC2626"));
        generatorError.setVisibility(View.GONE);
        generator.addView(generatorError);
        LinearLayout generatorActions = NativeUi.row(this);
        Button copy = NativeUi.button(this, "Copy", false, dark);
        Button add = NativeUi.button(this, "Add password", true, dark);
        copy.setTextSize(12);
        add.setTextSize(12);
        copy.setEnabled(false);
        add.setEnabled(false);
        generatorActions.addView(copy, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        generatorActions.addView(add, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        generatorActions.setVisibility(View.GONE);
        LinearLayout.LayoutParams actionsParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        actionsParams.setMargins(0, NativeUi.dp(this, 10), 0, 0);
        generator.addView(generatorActions, actionsParams);
        content.addView(generator);

        String[] values = {"weak", "fair", "good", "strong"};
        Runnable invalidate = () -> {
            generatedPassword = "";
            generatedReference = "";
            generated.setText("");
            generated.setVisibility(View.GONE);
            generatorError.setVisibility(View.GONE);
            generatorActions.setVisibility(View.GONE);
            copy.setEnabled(false);
            add.setEnabled(false);
        };
        reference.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) { invalidate.run(); }
            @Override public void afterTextChanged(Editable text) {}
        });
        strengths.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                invalidate.run();
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });
        generate.setOnClickListener(view -> {
            try {
                int selected = strengths.getSelectedItemPosition();
                String preset = values[Math.max(0, Math.min(selected, values.length - 1))];
                generatedReference = reference.getText().toString().trim();
                generatedPassword = generateSidebarPassword(generatedReference, preset);
                generated.setText(generatedPassword);
                generated.setVisibility(View.VISIBLE);
                generatorError.setVisibility(View.GONE);
                generatorActions.setVisibility(View.VISIBLE);
                copy.setEnabled(true);
                add.setEnabled(true);
            } catch (Exception error) {
                generatedPassword = "";
                generatedReference = "";
                generated.setVisibility(View.GONE);
                generatorActions.setVisibility(View.GONE);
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
            openAddWithValues(referenceValue, passwordValue);
        });

        sidebarSection(content, "Security", true);
        sidebarAction(content, plainMode ? "Set master password" : "Change master password", false, 0,
                view -> { closeSidebar(); showSecurityDialog(false); });
        if (!plainMode) {
            sidebarAction(content, "Remove master password", false, 0,
                    view -> { closeSidebar(); showSecurityDialog(true); });
        }
        View linkDivider = NativeUi.divider(this, dark);
        LinearLayout.LayoutParams dividerParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 1);
        dividerParams.setMargins(0, NativeUi.dp(this, 24), 0, NativeUi.dp(this, 16));
        content.addView(linkDivider, dividerParams);
        TextView telegram = NativeUi.link(this, "Telegram: IMMORTAL_MGS", R.drawable.ic_telegram, dark);
        telegram.setOnClickListener(view -> openLink("https://t.me/IMMORTAL_MGS"));
        LinearLayout.LayoutParams telegramParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        telegramParams.bottomMargin = NativeUi.dp(this, 10);
        content.addView(telegram, telegramParams);
        TextView github = NativeUi.link(this, "GitHub", R.drawable.ic_github, dark);
        github.setOnClickListener(view -> openLink("https://github.com/nariman1988/.txt"));
        content.addView(github, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        content.addView(NativeUi.space(this, 24));
        scroll.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        panel.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return panel;
    }

    private void sidebarSection(LinearLayout content, String title, boolean spaced) {
        TextView label = NativeUi.sectionLabel(this, title, dark);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.setMargins(0, NativeUi.dp(this, spaced ? 20 : 10), 0, NativeUi.dp(this, 8));
        content.addView(label, params);
    }

    private Button sidebarAction(LinearLayout content, String title, boolean primary, int iconRes,
                                 View.OnClickListener listener) {
        Button button = iconRes == 0
                ? NativeUi.button(this, title, primary, dark)
                : NativeUi.buttonWithIcon(this, title, primary, dark, iconRes);
        button.setTextSize(14);
        button.setTextColor(primary ? Color.WHITE : NativeUi.primaryText(this, dark));
        if (!primary) {
            button.setBackground(NativeUi.box(this, 12, NativeUi.blueSurface(this, dark),
                    NativeUi.blueBorder(this, dark), 1));
        }
        button.setMinHeight(NativeUi.dp(this, 48));
        button.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.setMargins(0, 0, 0, NativeUi.dp(this, 10));
        content.addView(button, params);
        button.setOnClickListener(listener);
        return button;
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
        removeEditorOverlay();
        screen = "details";
        detailEntry = entry;
        editingEntry = null;
        closeSidebar();
        LinearLayout screen = NativeUi.column(this);
        screen.addView(buildTopBar());
        LinearLayout content = screenContent();

        boolean narrow = getResources().getDisplayMetrics().widthPixels < NativeUi.dp(this, 600);
        LinearLayout titleGroup = NativeUi.column(this);
        TextView eyebrow = NativeUi.sectionLabel(this, "Password details", dark);
        eyebrow.setTextColor(NativeUi.blue(this, dark));
        titleGroup.addView(eyebrow);
        TextView title = heading(entry.site, narrow ? 24 : 28);
        title.setLineSpacing(0, 1.15f);
        titleGroup.addView(title);
        Button back = NativeUi.button(this, "← Back", false, dark);
        back.setTextSize(13);
        back.setOnClickListener(view -> showMain());
        Button edit = NativeUi.button(this, "Edit", false, dark);
        edit.setTextSize(13);
        edit.setTextColor(NativeUi.mutedText(this, dark));
        edit.setOnClickListener(view -> showEditor(entry, "", ""));
        LinearLayout head = narrow ? NativeUi.column(this) : NativeUi.row(this);
        if (narrow) {
            LinearLayout actions = NativeUi.row(this);
            actions.addView(back);
            actions.addView(new View(this), new LinearLayout.LayoutParams(NativeUi.dp(this, 10), 1));
            actions.addView(edit);
            head.addView(actions);
            head.addView(NativeUi.space(this, 14));
            head.addView(titleGroup);
        } else {
            head.addView(back);
            head.addView(titleGroup, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            head.addView(edit);
        }
        content.addView(head);
        content.addView(NativeUi.space(this, 24));

        LinearLayout hero = NativeUi.row(this);
        NativeUi.padding(this, hero, 20, 20);
        hero.setBackground(NativeUi.box(this, 20, NativeUi.blueSurface(this, dark),
                NativeUi.blueBorder(this, dark), 2));
        String initial = entry.site == null || entry.site.trim().length() == 0
                ? "?" : entry.site.trim().substring(0, 1).toUpperCase(Locale.US);
        TextView avatar = NativeUi.avatar(this, initial, dark, 58);
        hero.addView(avatar, new LinearLayout.LayoutParams(NativeUi.dp(this, 58), NativeUi.dp(this, 58)));
        hero.addView(new View(this), new LinearLayout.LayoutParams(NativeUi.dp(this, 16), 1));
        LinearLayout heroText = NativeUi.column(this);
        TextView saved = NativeUi.sectionLabel(this, "Saved password", dark);
        saved.setTextColor(NativeUi.blue(this, dark));
        heroText.addView(saved);
        TextView site = heading(entry.site, 23);
        site.setLineSpacing(0, 1.2f);
        heroText.addView(site);
        TextView url = muted(entry.url.length() == 0 ? "No URL saved" : entry.url);
        url.setTextSize(14);
        heroText.addView(url);
        hero.addView(heroText, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        content.addView(hero);
        content.addView(NativeUi.space(this, 16));

        boolean wide = getResources().getDisplayMetrics().widthPixels >= NativeUi.dp(this, 600);
        LinearLayout panels = wide ? NativeUi.row(this) : NativeUi.column(this);
        LinearLayout account = detailPanel("Account label",
                entry.accountLabel.length() == 0 ? "No account label saved" : entry.accountLabel,
                entry.accountLabel.length() == 0);
        LinearLayout website = detailPanel("Website / URL",
                entry.url.length() == 0 ? "No URL saved" : entry.url, entry.url.length() == 0);
        if (wide) {
            panels.addView(account, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            panels.addView(new View(this), new LinearLayout.LayoutParams(NativeUi.dp(this, 16), 1));
            panels.addView(website, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        } else {
            panels.addView(account);
            panels.addView(NativeUi.space(this, 16));
            panels.addView(website);
        }
        content.addView(panels);
        content.addView(NativeUi.space(this, 16));

        LinearLayout passwordBox = NativeUi.column(this);
        NativeUi.padding(this, passwordBox, 18, 18);
        passwordBox.setBackground(NativeUi.box(this, 18, NativeUi.blueSurface(this, dark),
                NativeUi.blueBorder(this, dark), 2));
        int strengthScore = passwordStrengthScore(entry.password);
        LinearLayout passwordHead = NativeUi.row(this);
        passwordHead.addView(NativeUi.sectionLabel(this, "Password", dark));
        passwordHead.addView(new View(this), new LinearLayout.LayoutParams(NativeUi.dp(this, 7), 1));
        TextView strengthDot = NativeUi.text(this, "●", 12,
                passwordStrengthColor(strengthScore, dark));
        passwordHead.addView(strengthDot);
        passwordHead.addView(new View(this), new LinearLayout.LayoutParams(NativeUi.dp(this, 5), 1));
        TextView strength = NativeUi.text(this,
                passwordStrength(entry.password).toUpperCase(Locale.US), 11,
                NativeUi.mutedText(this, dark));
        strength.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        passwordHead.addView(strength);
        passwordBox.addView(passwordHead);
        passwordBox.addView(NativeUi.space(this, 10));
        boolean visible = visiblePasswords.contains(entry.id);
        String displayed = visible ? entry.password : repeatDots(entry.password.length());
        TextView password = NativeUi.text(this, displayed, 18, NativeUi.primaryText(this, dark));
        password.setTypeface(android.graphics.Typeface.MONOSPACE);
        password.setLineSpacing(0, 1.3f);
        passwordBox.addView(password);
        LinearLayout passwordActions = NativeUi.row(this);
        Button show = NativeUi.passwordAction(this, visible ? "Hide" : "Show", false, dark,
                visible ? R.drawable.ic_eye_off : R.drawable.ic_eye);
        show.setOnClickListener(view -> {
            if (!visiblePasswords.add(entry.id)) visiblePasswords.remove(entry.id);
            showDetails(entry);
        });
        passwordActions.addView(show, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        passwordActions.addView(new View(this), new LinearLayout.LayoutParams(NativeUi.dp(this, 6), 1));
        Button copy = NativeUi.passwordAction(this, "Copy", true, dark, R.drawable.ic_copy);
        copy.setOnClickListener(view -> copyText(entry.password, entry.site + " password"));
        passwordActions.addView(copy, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        passwordBox.addView(passwordActions, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        content.addView(passwordBox);
        content.addView(NativeUi.space(this, 16));

        LinearLayout fieldsPanel = NativeUi.column(this);
        NativeUi.padding(this, fieldsPanel, 18, 18);
        fieldsPanel.setBackground(NativeUi.box(this, 18, NativeUi.cardBackground(this, dark),
                NativeUi.blueBorder(this, dark), 1));
        fieldsPanel.addView(NativeUi.sectionLabel(this, "Labels & other details", dark));
        fieldsPanel.addView(NativeUi.space(this, 8));
        if (entry.fields.isEmpty()) {
            fieldsPanel.addView(NativeUi.text(this, "No additional fields", 15,
                    NativeUi.subtleText(this, dark)));
        } else {
            RecyclerView fields = new RecyclerView(this);
            fields.setLayoutManager(new LinearLayoutManager(this));
            fields.setNestedScrollingEnabled(false);
            FieldAdapter fieldAdapter = new FieldAdapter(entry.fields, FieldAdapter.DETAIL, dark,
                    new FieldAdapter.Listener() {
                        @Override public void copy(String value, String label) { copyText(value, label); }
                        @Override public void changed() {
                            if (!saveVault(false)) toast("Could not save label order");
                        }
                    });
            fields.setAdapter(fieldAdapter);
            final List<List<VaultEntry.Field>> fieldOrderBeforeDrag = new ArrayList<>();
            NativeReorder.attach(fields, fieldAdapter, new NativeReorder.Listener() {
                @Override public void onMove(int from, int to) {
                    if (fieldOrderBeforeDrag.isEmpty()) fieldOrderBeforeDrag.add(copyFields(entry.fields));
                    fieldAdapter.moveItem(from, to);
                }
                @Override public void onDrop() {
                    if (fieldOrderBeforeDrag.isEmpty()) return;
                    List<VaultEntry.Field> previous = fieldOrderBeforeDrag.remove(0);
                    if (!saveVault(false)) {
                        entry.fields.clear();
                        entry.fields.addAll(previous);
                        fieldAdapter.notifyDataSetChanged();
                        toast("Could not save label order");
                    }
                }
            });
            fieldsPanel.addView(fields, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        content.addView(fieldsPanel);
        content.addView(NativeUi.space(this, 16));

        LinearLayout notesPanel = NativeUi.column(this);
        NativeUi.padding(this, notesPanel, 18, 18);
        notesPanel.setBackground(NativeUi.box(this, 18,
                NativeUi.color(this, dark, "#FFFBEB", "#292524"),
                NativeUi.color(this, dark, "#FDE68A", "#78350F"), 1));
        TextView notesTitle = NativeUi.sectionLabel(this, "Notes", dark);
        notesTitle.setTextColor(NativeUi.color(this, dark, "#92400E", "#FBBF24"));
        notesPanel.addView(notesTitle);
        TextView notes = NativeUi.text(this, entry.notes.length() == 0 ? "No notes saved" : entry.notes,
                15, entry.notes.length() == 0 ? NativeUi.subtleText(this, dark)
                : NativeUi.primaryText(this, dark));
        notes.setLineSpacing(0, 1.7f);
        notesPanel.addView(notes);
        content.addView(notesPanel);
        content.addView(NativeUi.space(this, 12));
        TextView meta = muted("Updated " + new java.text.SimpleDateFormat("d MMM yyyy", Locale.US)
                .format(new java.util.Date(entry.updated)));
        meta.setTextSize(12);
        meta.setGravity(Gravity.CENTER);
        content.addView(meta);
        screen.addView(nestedScrollContainer(content), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        setRootAnimated(screen);
    }

    private LinearLayout detailPanel(String title, String value, boolean empty) {
        LinearLayout panel = NativeUi.column(this);
        NativeUi.padding(this, panel, 17, 17);
        panel.setBackground(NativeUi.box(this, 18, NativeUi.cardBackground(this, dark),
                NativeUi.blueBorder(this, dark), 1));
        panel.setElevation(NativeUi.dp(this, 2));
        panel.addView(NativeUi.sectionLabel(this, title, dark));
        TextView text = NativeUi.text(this, value, 16,
                empty ? NativeUi.subtleText(this, dark) : NativeUi.primaryText(this, dark));
        if (!empty) text.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        text.setLineSpacing(0, 1.25f);
        panel.addView(text);
        return panel;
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

    private void removeEditorOverlay() {
        if (editorOverlay != null) {
            if (root != null) root.removeView(editorOverlay);
            editorOverlay = null;
        }
    }

    private void closeEditor() {
        removeEditorOverlay();
        screen = detailEntry != null ? "details" : "main";
    }

    private void showEditor(VaultEntry entry, String reference, String passwordValue) {
        removeEditorOverlay();
        screen = "editor";
        editingEntry = entry;
        closeSidebar();
        View.OnClickListener cancelEditor = view -> closeEditor();

        FrameLayout overlay = new FrameLayout(this);
        View dim = new View(this);
        dim.setBackgroundColor(Color.argb(115, 15, 23, 42));
        dim.setOnClickListener(cancelEditor);
        overlay.addView(dim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout modal = NativeUi.column(this);
        modal.setBackground(NativeUi.box(this, 24, NativeUi.cardBackground(this, dark),
                NativeUi.blueBorder(this, dark), 1));
        modal.setElevation(NativeUi.dp(this, 24));
        LinearLayout head = NativeUi.row(this);
        NativeUi.padding(this, head, 20, 20);
        LinearLayout titleGroup = NativeUi.column(this);
        titleGroup.addView(heading(entry == null ? "New Password" : "Edit Password", 22));
        TextView subtitle = muted("Website and details on the left, password on the right");
        subtitle.setTextSize(13);
        titleGroup.addView(subtitle);
        head.addView(titleGroup, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        ImageButton close = NativeUi.iconButton(this, R.drawable.ic_close, NativeUi.mutedText(this, dark),
                "Close editor", 38, true, dark);
        close.setBackground(NativeUi.pill(this, NativeUi.blueSurface(this, dark),
                NativeUi.blueBorder(this, dark), 1));
        close.setOnClickListener(cancelEditor);
        head.addView(close, new LinearLayout.LayoutParams(NativeUi.dp(this, 38), NativeUi.dp(this, 38)));
        modal.addView(head);

        NestedScrollView bodyScroll = new NestedScrollView(this);
        bodyScroll.setFillViewport(true);
        bodyScroll.setClipToPadding(false);
        LinearLayout body = NativeUi.column(this);
        NativeUi.padding(this, body, 20, 20);
        LinearLayout left = NativeUi.column(this);
        LinearLayout right = NativeUi.column(this);
        boolean wide = getResources().getDisplayMetrics().widthPixels >= NativeUi.dp(this, 820);
        if (wide) {
            LinearLayout columns = NativeUi.row(this);
            columns.addView(left, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            columns.addView(new View(this), new LinearLayout.LayoutParams(NativeUi.dp(this, 24), 1));
            columns.addView(right, new LinearLayout.LayoutParams(NativeUi.dp(this, 280),
                    ViewGroup.LayoutParams.WRAP_CONTENT));
            body.addView(columns);
        } else {
            body.addView(left);
            body.addView(NativeUi.space(this, 20));
            body.addView(right);
        }

        EditText site = editorInput(left, "Website / App", "e.g. Instagram", false, true);
        site.setText(entry == null ? reference : entry.site);
        site.setTextSize(17);
        site.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        EditText account = editorInput(left, "Account label", "Work account, Social, Games…", false, false);
        account.setText(entry == null ? "" : entry.accountLabel);
        EditText url = editorInput(left, "Website URL", "instagram.com", false, false);
        url.setText(entry == null ? "" : entry.url);

        LinearLayout fieldsHead = NativeUi.row(this);
        TextView fieldsLabel = NativeUi.fieldLabel(this, "Details — add as many as you need", false, dark);
        fieldsHead.addView(fieldsLabel, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView fieldsHint = muted("Email, Username, Phone…");
        fieldsHint.setTextSize(11);
        fieldsHead.addView(fieldsHint);
        left.addView(fieldsHead);
        left.addView(NativeUi.space(this, 8));

        List<VaultEntry.Field> editFields = entry == null ? new ArrayList<>() : copyFields(entry.fields);
        if (editFields.isEmpty()) {
            editFields.add(new VaultEntry.Field("Email", ""));
            editFields.add(new VaultEntry.Field("Username", ""));
        }
        RecyclerView fields = new RecyclerView(this);
        fields.setLayoutManager(new LinearLayoutManager(this));
        fields.setNestedScrollingEnabled(false);
        final FieldAdapter fieldAdapter = new FieldAdapter(editFields, FieldAdapter.EDIT, dark,
                new FieldAdapter.Listener() {
                    @Override public void copy(String value, String label) {}
                    @Override public void changed() {}
                });
        fields.setAdapter(fieldAdapter);
        NativeReorder.attach(fields, fieldAdapter, new NativeReorder.Listener() {
            @Override public void onMove(int from, int to) { fieldAdapter.moveItem(from, to); }
            @Override public void onDrop() {}
        });
        left.addView(fields, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        Button addField = NativeUi.outlineButton(this, "+ Add another field", dark, 0);
        addField.setTextColor(NativeUi.blue(this, dark));
        addField.setBackground(NativeUi.dashedBox(this, 12, NativeUi.blueSurface(this, dark),
                NativeUi.blueBorder(this, dark), 1));
        addField.setOnClickListener(view -> fieldAdapter.addField());
        left.addView(addField);
        EditText notes = editorInput(left, "Notes (optional)", "Anything you want to remember…", true, false);
        notes.setText(entry == null ? "" : entry.notes);
        notes.setMinLines(2);

        right.addView(NativeUi.fieldLabel(this, "Password", true, dark));
        LinearLayout passwordBox = NativeUi.row(this);
        passwordBox.setBackground(NativeUi.box(this, 12, NativeUi.blueSurface(this, dark),
                NativeUi.blueBorder(this, dark), 2));
        passwordBox.setPadding(NativeUi.dp(this, 4), NativeUi.dp(this, 4),
                NativeUi.dp(this, 4), NativeUi.dp(this, 4));
        EditText password = NativeUi.input(this, "••••••••", dark, false);
        password.setText(entry == null ? passwordValue : entry.password);
        password.setBackgroundColor(Color.TRANSPARENT);
        password.setOnFocusChangeListener(null);
        password.setPadding(NativeUi.dp(this, 10), NativeUi.dp(this, 10),
                NativeUi.dp(this, 10), NativeUi.dp(this, 10));
        password.setTypeface(android.graphics.Typeface.MONOSPACE);
        password.setInputType(android.text.InputType.TYPE_CLASS_TEXT |
                android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        passwordBox.addView(password, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        ImageButton reveal = NativeUi.iconButton(this, R.drawable.ic_eye, NativeUi.blue(this, dark),
                "Show or hide password", 42, true, dark);
        reveal.setBackground(NativeUi.pill(this, NativeUi.cardBackground(this, dark),
                NativeUi.blueBorder(this, dark), 1));
        reveal.setOnClickListener(view -> {
            boolean hidden = (password.getInputType()
                    & android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD) != 0;
            password.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                    | (hidden ? android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                    : android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD));
            reveal.setContentDescription(hidden ? "Hide password" : "Show password");
            password.setSelection(password.getText().length());
        });
        passwordBox.addView(reveal, new LinearLayout.LayoutParams(NativeUi.dp(this, 42),
                NativeUi.dp(this, 42)));
        right.addView(passwordBox);

        LinearLayout strengthRow = NativeUi.row(this);
        LinearLayout strengthTrack = NativeUi.row(this);
        strengthTrack.setBackground(NativeUi.pill(this, NativeUi.blueSurfaceStrong(this, dark),
                NativeUi.blueSurfaceStrong(this, dark), 0));
        View strengthFill = new View(this);
        View strengthRemainder = new View(this);
        LinearLayout.LayoutParams fillParams = new LinearLayout.LayoutParams(0,
                NativeUi.dp(this, 7), 20);
        LinearLayout.LayoutParams remainderParams = new LinearLayout.LayoutParams(0,
                NativeUi.dp(this, 7), 80);
        strengthTrack.addView(strengthFill, fillParams);
        strengthTrack.addView(strengthRemainder, remainderParams);
        strengthRow.addView(strengthTrack, new LinearLayout.LayoutParams(0,
                NativeUi.dp(this, 7), 1));
        TextView strengthText = NativeUi.text(this, "—", 12, NativeUi.mutedText(this, dark));
        strengthText.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        strengthText.setGravity(Gravity.END);
        strengthText.setMinWidth(NativeUi.dp(this, 52));
        strengthRow.addView(strengthText);
        LinearLayout.LayoutParams strengthParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        strengthParams.setMargins(0, NativeUi.dp(this, 12), 0, 0);
        right.addView(strengthRow, strengthParams);
        Runnable updateStrength = () -> {
            String value = password.getText().toString();
            int score = passwordStrengthScore(value);
            int percent = value.length() == 0 ? 0 : score >= 5 ? 100 : score == 4 ? 90
                    : score == 3 ? 70 : score == 2 ? 45 : 20;
            fillParams.weight = percent;
            remainderParams.weight = 100 - percent;
            int color = passwordStrengthColor(score, dark);
            strengthFill.setBackgroundColor(color);
            strengthText.setText(value.length() == 0 ? "—" : passwordStrength(value));
            strengthText.setTextColor(color);
            strengthTrack.invalidate();
        };
        password.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {
                updateStrength.run();
            }
            @Override public void afterTextChanged(Editable text) {}
        });
        updateStrength.run();
        Button generate = NativeUi.outlineButton(this, "Generate strong password", dark,
                R.drawable.ic_generate);
        generate.setTextColor(NativeUi.blue(this, dark));
        generate.setBackground(NativeUi.box(this, 12, NativeUi.blueSurface(this, dark),
                NativeUi.blueBorder(this, dark), 1));
        generate.setOnClickListener(view -> {
            password.setText(randomPassword(16));
            toast("Strong password generated");
        });
        LinearLayout.LayoutParams generateParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        generateParams.setMargins(0, NativeUi.dp(this, 14), 0, 0);
        right.addView(generate, generateParams);

        LinearLayout tips = NativeUi.column(this);
        NativeUi.padding(this, tips, 14, 14);
        tips.setBackground(NativeUi.box(this, 14, NativeUi.blueSurface(this, dark),
                NativeUi.blueBorder(this, dark), 1));
        TextView tipTitle = NativeUi.text(this, "Tip", 13, NativeUi.blue(this, dark));
        tipTitle.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        tips.addView(tipTitle);
        TextView tipBody = muted("Keep it short and memorable for you, long and random for the site. You can always copy it with one tap later.");
        tipBody.setTextSize(13);
        tipBody.setLineSpacing(0, 1.5f);
        LinearLayout.LayoutParams tipParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tipParams.setMargins(0, NativeUi.dp(this, 4), 0, 0);
        tips.addView(tipBody, tipParams);
        LinearLayout.LayoutParams tipsParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tipsParams.setMargins(0, NativeUi.dp(this, 18), 0, 0);
        right.addView(tips, tipsParams);

        bodyScroll.addView(body, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        modal.addView(bodyScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        LinearLayout footer = NativeUi.column(this);
        footer.setBackground(NativeUi.box(this, 0, NativeUi.cardBackground(this, dark),
                NativeUi.border(this, dark), 1));
        NativeUi.padding(this, footer, 20, 16);
        LinearLayout actions = NativeUi.row(this);
        Button cancel = NativeUi.button(this, "Cancel", false, dark);
        cancel.setTextColor(NativeUi.mutedText(this, dark));
        cancel.setOnClickListener(cancelEditor);
        Button save = NativeUi.button(this, entry == null ? "Save Password" : "Save Changes", true, dark);
        save.setTextSize(13);
        save.setOnClickListener(view -> saveEditedEntry(entry, site, account, url, password, notes, fieldAdapter));
        actions.addView(cancel, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        actions.addView(new View(this), new LinearLayout.LayoutParams(NativeUi.dp(this, 10), 1));
        actions.addView(save, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        footer.addView(actions);
        modal.addView(footer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        int modalWidth = wide ? Math.min(NativeUi.dp(this, 860),
                getResources().getDisplayMetrics().widthPixels - NativeUi.dp(this, 40))
                : ViewGroup.LayoutParams.MATCH_PARENT;
        FrameLayout.LayoutParams modalParams = new FrameLayout.LayoutParams(modalWidth,
                ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER);
        modalParams.setMargins(NativeUi.dp(this, 16), NativeUi.dp(this, 16),
                NativeUi.dp(this, 16), NativeUi.dp(this, 16));
        overlay.addView(modal, modalParams);
        editorOverlay = overlay;
        root.addView(overlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        modal.setAlpha(0f);
        modal.setScaleX(0.97f);
        modal.setScaleY(0.97f);
        modal.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(250).start();
    }

    private EditText editorInput(LinearLayout content, String label, String hint, boolean multiline,
                                 boolean required) {
        content.addView(NativeUi.fieldLabel(this, label, required, dark));
        EditText input = NativeUi.input(this, hint, dark, multiline);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.setMargins(0, NativeUi.dp(this, 6), 0, 0);
        content.addView(input, params);
        content.addView(NativeUi.space(this, 14));
        return input;
    }

    private int passwordStrengthScore(String value) {
        int score = 0;
        if (value.length() >= 8) score++;
        if (value.length() >= 12) score++;
        if (value.matches(".*[A-Z].*") && value.matches(".*[a-z].*")) score++;
        if (value.matches(".*[0-9].*")) score++;
        if (value.matches(".*[^A-Za-z0-9].*")) score++;
        return score;
    }

    private String passwordStrength(String value) {
        int score = passwordStrengthScore(value);
        if (score <= 1) return "Weak";
        if (score == 2) return "Fair";
        if (score == 3) return "Good";
        return "Strong";
    }

    private int passwordStrengthColor(int score, boolean dark) {
        if (score <= 1) return Color.parseColor(dark ? "#F87171" : "#DC2626");
        if (score == 2) return Color.parseColor(dark ? "#FBBF24" : "#F59E0B");
        if (score == 3) return Color.parseColor(dark ? "#60A5FA" : "#3B82F6");
        return NativeUi.blue(this, dark);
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
        if (editorOverlay != null) {
            closeEditor();
            return;
        }
        if ("editor".equals(screen)) {
            closeEditor();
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
