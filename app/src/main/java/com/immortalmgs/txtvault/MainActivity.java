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
        LinearLayout content = screenContent();
        content.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.CENTER_VERTICAL);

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

        boolean narrow = getResources().getDisplayMetrics().widthPixels < NativeUi.dp(this, 820);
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

        NativeUi.setIcon(search, R.drawable.ic_search, NativeUi.blue(this, dark), 20);
        search.setCompoundDrawablePadding(NativeUi.dp(this, 10));
        search.setMinHeight(NativeUi.dp(this, 48));

        LinearLayout topbar = NativeUi.column(this);
        topbar.setBackground(NativeUi.box(this, 0, NativeUi.cardBackground(this, dark),
                NativeUi.border(this, dark), 1));
        NativeUi.padding(this, topbar, 12, 10);
        LinearLayout top = NativeUi.row(this);
        Button menu = NativeUi.smallButton(this, "", false, dark);
        NativeUi.setIcon(menu, R.drawable.ic_menu, NativeUi.blue(this, dark), 22);
        menu.setContentDescription("Open sidebar");
        menu.setOnClickListener(view -> toggleSidebar());
        top.addView(menu, new LinearLayout.LayoutParams(NativeUi.dp(this, 48), NativeUi.dp(this, 48)));
        top.addView(new View(this), new LinearLayout.LayoutParams(NativeUi.dp(this, 10), 1));
        TextView brand = NativeUi.logoMark(this, false, dark);
        top.addView(brand, new LinearLayout.LayoutParams(NativeUi.dp(this, 44), NativeUi.dp(this, 44)));
        top.addView(new View(this), new LinearLayout.LayoutParams(NativeUi.dp(this, 10), 1));
        TextView title = heading(".txt", 20);
        top.addView(title);
        top.addView(new View(this), new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        Button lock = NativeUi.smallButton(this, "Lock", false, dark);
        NativeUi.setIcon(lock, R.drawable.ic_lock, NativeUi.blue(this, dark), 18);
        lock.setOnClickListener(view -> lockVault());
        top.addView(lock);
        topbar.addView(top);
        LinearLayout.LayoutParams searchParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        searchParams.setMargins(0, NativeUi.dp(this, 10), 0, 0);
        topbar.addView(search, searchParams);
        main.addView(topbar);

        LinearLayout content = NativeUi.column(this);
        NativeUi.padding(this, content, 16, 20);
        LinearLayout head = NativeUi.column(this);
        LinearLayout titleRow = NativeUi.row(this);
        LinearLayout titleGroup = NativeUi.column(this);
        titleGroup.addView(heading("All Passwords", 28));
        countView = muted("0 saved");
        titleGroup.addView(countView);
        titleRow.addView(titleGroup, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        Button add = NativeUi.buttonWithIcon(this, "+ Add Password", true, dark, R.drawable.ic_plus);
        add.setOnClickListener(view -> showEditor(null, "", ""));
        if (!narrow) titleRow.addView(add);
        head.addView(titleRow);
        TextView hint = NativeUi.pill(this, "Hold a card or label to rearrange", dark);
        hint.setTextSize(11);
        LinearLayout.LayoutParams hintParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hintParams.setMargins(0, NativeUi.dp(this, 10), 0, 0);
        hint.setLayoutParams(hintParams);
        head.addView(hint);
        if (narrow) {
            LinearLayout.LayoutParams addParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            addParams.setMargins(0, NativeUi.dp(this, 12), 0, 0);
            head.addView(add, addParams);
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
        android.graphics.drawable.GradientDrawable emptyBackground = NativeUi.box(this, 24,
                NativeUi.blueSurface(this, dark), NativeUi.blueBorder(this, dark), 2);
        emptyBackground.setStroke(NativeUi.dp(this, 2), NativeUi.blueBorder(this, dark),
                NativeUi.dp(this, 8), NativeUi.dp(this, 4));
        state.setBackground(emptyBackground);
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
        emptyMessage = muted("Tap the blue + button above to add your first password.\nWebsite and details on the left, password on the right.");
        emptyMessage.setGravity(Gravity.CENTER);
        state.addView(emptyMessage);
        state.addView(NativeUi.space(this, 16));
        emptyAdd = NativeUi.button(this, "+ Add your first password", true, dark);
        emptyAdd.setOnClickListener(view -> showEditor(null, "", ""));
        state.addView(emptyAdd);
        state.addView(NativeUi.space(this, 18));
        TextView example = NativeUi.text(this,
                "Example: Instagram • Work account • Email, Username, Phone • Password", 12,
                NativeUi.mutedText(this, dark));
        example.setBackground(NativeUi.pill(this, NativeUi.cardBackground(this, dark),
                NativeUi.blueBorder(this, dark), 1));
        example.setPadding(NativeUi.dp(this, 14), NativeUi.dp(this, 8),
                NativeUi.dp(this, 14), NativeUi.dp(this, 8));
        example.setGravity(Gravity.CENTER);
        state.addView(example);
        return state;
    }

    private View buildFooter() {
        LinearLayout footer = NativeUi.column(this);
        footer.setGravity(Gravity.CENTER_HORIZONTAL);
        footer.addView(NativeUi.space(this, 20));
        boolean compact = getResources().getDisplayMetrics().widthPixels < NativeUi.dp(this, 600);
        LinearLayout links = compact ? NativeUi.column(this) : NativeUi.row(this);
        links.setGravity(compact ? Gravity.CENTER_HORIZONTAL : Gravity.CENTER);
        TextView telegram = NativeUi.link(this, "Telegram: IMMORTAL_MGS", R.drawable.ic_telegram, dark);
        telegram.setOnClickListener(view -> openLink("https://t.me/IMMORTAL_MGS"));
        TextView github = NativeUi.link(this, "GitHub project", R.drawable.ic_github, dark);
        github.setOnClickListener(view -> openLink("https://github.com/nariman1988/.txt"));
        if (compact) {
            links.addView(telegram, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            links.addView(NativeUi.space(this, 10));
            links.addView(github, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        } else {
            links.addView(telegram);
            links.addView(new View(this), new LinearLayout.LayoutParams(NativeUi.dp(this, 12), 1));
            links.addView(github);
        }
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
        Button close = NativeUi.smallButton(this, "Close", false, dark);
        NativeUi.setIcon(close, R.drawable.ic_close, NativeUi.blue(this, dark), 18);
        close.setOnClickListener(view -> closeSidebar());
        head.addView(close);
        content.addView(head);
        content.addView(NativeUi.space(this, 18));
        sidebarSection(content, "Vault tools", false);

        sidebarAction(content, "Import passwords", false, R.drawable.ic_import,
                view -> { closeSidebar(); showImportDialog(); });
        sidebarAction(content, "Export passwords", false, R.drawable.ic_export,
                view -> { closeSidebar(); showExportDialog(); });
        sidebarAction(content, dark ? "Light mode" : "Dark mode", false, R.drawable.ic_moon,
                view -> toggleTheme());

        sidebarSection(content, "Password studio", true);
        LinearLayout generator = NativeUi.column(this);
        NativeUi.padding(this, generator, 16, 16);
        generator.setBackground(NativeUi.box(this, 16, NativeUi.blueSurfaceStrong(this, dark),
                NativeUi.blueBorder(this, dark), 1));
        generator.addView(NativeUi.sectionLabel(this, "Reference (optional)", dark));
        EditText reference = NativeUi.input(this, "Website, app, or account", dark, false);
        LinearLayout.LayoutParams referenceParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        referenceParams.setMargins(0, NativeUi.dp(this, 6), 0, 0);
        generator.addView(reference, referenceParams);
        generator.addView(NativeUi.space(this, 12));
        generator.addView(NativeUi.sectionLabel(this, "Password strength", dark));
        RadioGroup strengths = new RadioGroup(this);
        strengths.setOrientation(LinearLayout.VERTICAL);
        String[] values = {"weak", "fair", "good", "strong"};
        String[] labels = {"Weak · 8 characters", "Fair · 10 characters", "Good · 12 characters", "Strong · 16 characters"};
        for (int index = 0; index < values.length; index++) {
            RadioButton option = new RadioButton(this);
            option.setId(View.generateViewId());
            option.setText(labels[index]);
            option.setTextSize(13);
            option.setTextColor(NativeUi.primaryText(this, dark));
            option.setChecked(index == 2);
            option.setPadding(NativeUi.dp(this, 10), NativeUi.dp(this, 8),
                    NativeUi.dp(this, 10), NativeUi.dp(this, 8));
            option.setBackground(NativeUi.box(this, 10, NativeUi.cardBackground(this, dark),
                    NativeUi.blueBorder(this, dark), 1));
            LinearLayout.LayoutParams optionParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            optionParams.setMargins(0, 0, 0, NativeUi.dp(this, 10));
            strengths.addView(option, optionParams);
        }
        generator.addView(strengths);
        generator.addView(NativeUi.space(this, 6));
        TextView generated = NativeUi.text(this, "", 14, NativeUi.primaryText(this, dark));
        generated.setTypeface(android.graphics.Typeface.MONOSPACE);
        generated.setBackground(NativeUi.box(this, 12, NativeUi.cardBackground(this, dark),
                NativeUi.blueBorder(this, dark), 1));
        NativeUi.padding(this, generated, 12, 12);
        generated.setVisibility(View.GONE);
        generator.addView(generated);
        TextView generatorError = NativeUi.text(this, "", 12,
                Color.parseColor(dark ? "#F87171" : "#DC2626"));
        generatorError.setVisibility(View.GONE);
        generator.addView(generatorError);
        Button generate = NativeUi.buttonWithIcon(this, "Generate password", true, dark, R.drawable.ic_key);
        generate.setTextSize(13);
        LinearLayout.LayoutParams generateParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        generateParams.setMargins(0, NativeUi.dp(this, 12), 0, 0);
        generator.addView(generate, generateParams);
        LinearLayout generatorActions = NativeUi.row(this);
        Button copy = NativeUi.buttonWithIcon(this, "Copy", false, dark, R.drawable.ic_copy);
        Button add = NativeUi.buttonWithIcon(this, "Add password", true, dark, R.drawable.ic_plus);
        copy.setTextSize(12);
        add.setTextSize(12);
        copy.setEnabled(false);
        add.setEnabled(false);
        generatorActions.addView(copy, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        generatorActions.addView(add, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        LinearLayout.LayoutParams actionsParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        actionsParams.setMargins(0, NativeUi.dp(this, 12), 0, 0);
        generator.addView(generatorActions, actionsParams);
        content.addView(generator);

        Runnable invalidate = () -> {
            generatedPassword = "";
            generatedReference = "";
            generated.setText("");
            generated.setVisibility(View.GONE);
            generatorError.setVisibility(View.GONE);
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

        sidebarSection(content, "Security", true);
        sidebarAction(content, plainMode ? "Set master password" : "Change master password", false,
                R.drawable.ic_key, view -> { closeSidebar(); showSecurityDialog(false); });
        if (!plainMode) {
            sidebarAction(content, "Remove master password", false, R.drawable.ic_lock,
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
        TextView github = NativeUi.link(this, "GitHub project", R.drawable.ic_github, dark);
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
        params.setMargins(0, NativeUi.dp(this, spaced ? 26 : 0), 0, NativeUi.dp(this, 12));
        content.addView(label, params);
    }

    private Button sidebarAction(LinearLayout content, String title, boolean primary, int iconRes,
                                 View.OnClickListener listener) {
        Button button = NativeUi.buttonWithIcon(this, title, primary, dark, iconRes);
        button.setTextSize(14);
        button.setMinHeight(NativeUi.dp(this, 52));
        button.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.setMargins(0, 0, 0, NativeUi.dp(this, 12));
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
        screen = "details";
        detailEntry = entry;
        editingEntry = null;
        closeSidebar();
        LinearLayout content = screenContent();

        LinearLayout head = NativeUi.row(this);
        Button back = NativeUi.buttonWithIcon(this, "Back", false, dark, R.drawable.ic_back);
        back.setOnClickListener(view -> showMain());
        head.addView(back);
        head.addView(new View(this), new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        Button edit = NativeUi.buttonWithIcon(this, "Edit", false, dark, R.drawable.ic_edit);
        edit.setOnClickListener(view -> showEditor(entry, "", ""));
        head.addView(edit);
        content.addView(head);
        content.addView(NativeUi.space(this, 16));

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
        heroText.addView(NativeUi.sectionLabel(this, "Saved password", dark));
        TextView site = heading(entry.site, 23);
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
        NativeUi.padding(this, passwordBox, 20, 20);
        passwordBox.setBackground(NativeUi.box(this, 18, NativeUi.blueSurface(this, dark),
                NativeUi.blueBorder(this, dark), 2));
        passwordBox.addView(NativeUi.sectionLabel(this, "Password", dark));
        boolean visible = visiblePasswords.contains(entry.id);
        String displayed = visible ? entry.password : repeatDots(entry.password.length());
        TextView password = NativeUi.text(this, displayed, 18, NativeUi.primaryText(this, dark));
        password.setTypeface(android.graphics.Typeface.MONOSPACE);
        passwordBox.addView(password);
        LinearLayout passwordActions = NativeUi.row(this);
        Button show = NativeUi.buttonWithIcon(this, visible ? "Hide" : "Show", false, dark, R.drawable.ic_eye);
        show.setOnClickListener(view -> {
            if (!visiblePasswords.add(entry.id)) visiblePasswords.remove(entry.id);
            showDetails(entry);
        });
        passwordActions.addView(show, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        Button copy = NativeUi.buttonWithIcon(this, "Copy", true, dark, R.drawable.ic_copy);
        copy.setOnClickListener(view -> copyText(entry.password, entry.site + " password"));
        passwordActions.addView(copy, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        passwordBox.addView(passwordActions);
        content.addView(passwordBox);
        content.addView(NativeUi.space(this, 16));

        LinearLayout fieldsPanel = NativeUi.column(this);
        NativeUi.padding(this, fieldsPanel, 20, 20);
        fieldsPanel.setBackground(NativeUi.box(this, 18, NativeUi.cardBackground(this, dark),
                NativeUi.blueBorder(this, dark), 2));
        fieldsPanel.addView(NativeUi.sectionLabel(this, "Labels & other details", dark));
        TextView fieldHint = muted("Hold a label row to rearrange it.");
        fieldHint.setTextSize(12);
        fieldsPanel.addView(fieldHint);
        fieldsPanel.addView(NativeUi.space(this, 8));
        if (entry.fields.isEmpty()) {
            fieldsPanel.addView(NativeUi.text(this, "No additional fields", 15,
                    NativeUi.subtleText(this, dark)));
        } else {
            RecyclerView fields = new RecyclerView(this);
            fields.setLayoutManager(new LinearLayoutManager(this));
            fields.setNestedScrollingEnabled(false);
            FieldAdapter fieldAdapter = new FieldAdapter(entry.fields, false, dark, new FieldAdapter.Listener() {
                @Override public void copy(String value, String label) { copyText(value, label); }
                @Override public void changed() {}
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
                    } else {
                        toast("Label order updated");
                    }
                }
            });
            fieldsPanel.addView(fields, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        content.addView(fieldsPanel);
        content.addView(NativeUi.space(this, 16));

        LinearLayout notesPanel = NativeUi.column(this);
        NativeUi.padding(this, notesPanel, 20, 20);
        notesPanel.setBackground(NativeUi.box(this, 18,
                NativeUi.color(this, dark, "#FFFBEB", "#292524"),
                NativeUi.color(this, dark, "#FDE68A", "#78350F"), 1));
        TextView notesTitle = NativeUi.sectionLabel(this, "Notes", dark);
        notesTitle.setTextColor(NativeUi.color(this, dark, "#92400E", "#FBBF24"));
        notesPanel.addView(notesTitle);
        TextView notes = NativeUi.text(this, entry.notes.length() == 0 ? "No notes saved" : entry.notes,
                15, entry.notes.length() == 0 ? NativeUi.subtleText(this, dark)
                : NativeUi.primaryText(this, dark));
        notes.setLineSpacing(0, 1.35f);
        notesPanel.addView(notes);
        content.addView(notesPanel);
        content.addView(NativeUi.space(this, 12));
        TextView meta = muted("Updated " + new java.text.SimpleDateFormat("d MMM yyyy", Locale.US)
                .format(new java.util.Date(entry.updated)));
        meta.setTextSize(12);
        meta.setGravity(Gravity.CENTER);
        content.addView(meta);
        setRootAnimated(nestedScrollContainer(content));
    }

    private LinearLayout detailPanel(String title, String value, boolean empty) {
        LinearLayout panel = NativeUi.column(this);
        NativeUi.padding(this, panel, 20, 20);
        panel.setBackground(NativeUi.box(this, 18, NativeUi.cardBackground(this, dark),
                NativeUi.blueBorder(this, dark), 2));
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

    private void showEditor(VaultEntry entry, String reference, String passwordValue) {
        screen = "editor";
        editingEntry = entry;
        closeSidebar();
        LinearLayout content = screenContent();
        View.OnClickListener cancelEditor = view -> {
            if (detailEntry != null) showDetails(detailEntry);
            else showMain();
        };
        LinearLayout editorHead = NativeUi.row(this);
        editorHead.addView(heading(entry == null ? "New Password" : "Edit Password", 24),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        Button close = NativeUi.buttonWithIcon(this, "Close", false, dark, R.drawable.ic_close);
        close.setOnClickListener(cancelEditor);
        editorHead.addView(close);
        content.addView(editorHead);
        content.addView(NativeUi.space(this, 16));
        TextView subtitle = muted(entry == null ? "Add a login and any labels you want to remember."
                : "Update the saved login and its details.");
        subtitle.setTextSize(13);
        content.addView(subtitle);
        content.addView(NativeUi.space(this, 20));

        EditText site = editorInput(content, "Website / App *", "Website / App", false);
        site.setText(entry == null ? reference : entry.site);
        EditText account = editorInput(content, "Account label", "Account label", false);
        account.setText(entry == null ? "" : entry.accountLabel);
        EditText url = editorInput(content, "Website URL", "https://example.com", false);
        url.setText(entry == null ? "" : entry.url);

        content.addView(NativeUi.sectionLabel(this, "Password *", dark));
        LinearLayout passwordRow = NativeUi.row(this);
        EditText password = NativeUi.input(this, "Password", dark, false);
        password.setText(entry == null ? passwordValue : entry.password);
        password.setInputType(android.text.InputType.TYPE_CLASS_TEXT |
                android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        passwordRow.addView(password, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        Button reveal = NativeUi.smallButton(this, "Hide", false, dark);
        NativeUi.setIcon(reveal, R.drawable.ic_eye, NativeUi.blue(this, dark), 18);
        reveal.setOnClickListener(view -> {
            boolean hidden = (password.getInputType() &
                    android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD) != 0;
            password.setInputType(android.text.InputType.TYPE_CLASS_TEXT |
                    (hidden ? android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                            : android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD));
            reveal.setText(hidden ? "Hide" : "Show");
            password.setSelection(password.getText().length());
        });
        passwordRow.addView(reveal);
        content.addView(passwordRow);
        content.addView(NativeUi.space(this, 10));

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
        content.addView(strengthTrack, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, NativeUi.dp(this, 7)));
        TextView strength = NativeUi.text(this, "", 12, NativeUi.mutedText(this, dark));
        LinearLayout.LayoutParams strengthParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        strengthParams.setMargins(0, NativeUi.dp(this, 7), 0, 0);
        content.addView(strength, strengthParams);
        Runnable updateStrength = () -> {
            String value = password.getText().toString();
            int score = passwordStrengthScore(value);
            int percent = value.length() == 0 ? 0 : score >= 5 ? 100 : score == 4 ? 90
                    : score == 3 ? 70 : score == 2 ? 45 : 20;
            fillParams.weight = percent;
            remainderParams.weight = 100 - percent;
            strengthFill.setBackgroundColor(passwordStrengthColor(score, dark));
            strength.setText(value.length() == 0 ? "Enter a password"
                    : "Password strength: " + passwordStrength(value));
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
        Button generate = NativeUi.buttonWithIcon(this, "Generate strong password", false, dark, R.drawable.ic_key);
        generate.setOnClickListener(view -> {
            password.setText(randomPassword(16));
            toast("Strong password generated");
        });
        content.addView(generate);
        content.addView(NativeUi.space(this, 20));

        content.addView(NativeUi.sectionLabel(this, "Custom fields", dark));
        TextView fieldHint = muted("Hold a row to rearrange labels; edit the inputs normally.");
        fieldHint.setTextSize(12);
        content.addView(fieldHint);
        content.addView(NativeUi.space(this, 10));
        List<VaultEntry.Field> editFields = entry == null ? new ArrayList<>() : copyFields(entry.fields);
        if (editFields.isEmpty()) {
            editFields.add(new VaultEntry.Field("Email", ""));
            editFields.add(new VaultEntry.Field("Username", ""));
        }
        RecyclerView fields = new RecyclerView(this);
        fields.setLayoutManager(new LinearLayoutManager(this));
        fields.setNestedScrollingEnabled(false);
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
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        Button addField = NativeUi.buttonWithIcon(this, "+ Add another field", false, dark, R.drawable.ic_plus);
        addField.setOnClickListener(view -> fieldAdapter.addField());
        content.addView(addField);
        content.addView(NativeUi.space(this, 16));

        EditText notes = editorInput(content, "Notes (optional)", "Notes", true);
        notes.setText(entry == null ? "" : entry.notes);

        LinearLayout actions = NativeUi.row(this);
        Button cancel = NativeUi.buttonWithIcon(this, "Cancel", false, dark, R.drawable.ic_close);
        cancel.setOnClickListener(cancelEditor);
        actions.addView(cancel, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        Button save = NativeUi.buttonWithIcon(this, entry == null ? "Save Password" : "Save Changes",
                true, dark, entry == null ? R.drawable.ic_plus : R.drawable.ic_edit);
        save.setOnClickListener(view -> saveEditedEntry(entry, site, account, url, password, notes, fieldAdapter));
        actions.addView(save, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        LinearLayout actionBar = NativeUi.column(this);
        actionBar.setBackground(NativeUi.box(this, 0, NativeUi.cardBackground(this, dark),
                NativeUi.border(this, dark), 1));
        NativeUi.padding(this, actionBar, 16, 12);
        actionBar.addView(NativeUi.divider(this, dark), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 1));
        actionBar.addView(NativeUi.space(this, 10));
        actionBar.addView(actions);
        LinearLayout editorScreen = NativeUi.column(this);
        editorScreen.addView(nestedScrollContainer(content), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        editorScreen.addView(actionBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        setRootAnimated(editorScreen);
    }

    private EditText editorInput(LinearLayout content, String label, String hint, boolean multiline) {
        content.addView(NativeUi.sectionLabel(this, label, dark));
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
