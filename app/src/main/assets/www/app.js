// .txt — encrypted password vault
var LEGACY_STORAGE_KEY = '.txt_vault_v1';
var VAULT_STORAGE_KEY = '.txt_vault_v2';
var VAULT_VERSION = 2;
// 600k PBKDF2-HMAC-SHA256 iterations (OWASP-recommended level) for every
// NEW encryption: vault setup, master-password changes and encrypted
// exports. Existing vaults store their own iteration count and keep
// using it to unlock, so this upgrades security with no migration;
// a vault moves to 600k when its master password is next changed.
var PBKDF2_ITERATIONS = 600000;
var IDLE_TIMEOUT_STORAGE_KEY = '.txt_idle_timeout';
// The auto-lock countdown runs ONLY from when the user leaves/closes
// the app (pagehide/visibility + saved session timestamps on cold
// start) — sitting inactive inside the app never locks. 0 means
// Immediately (any absence locks on return/relaunch); Infinity
// means Never (stored as 'never' so it round-trips through the
// select/localStorage).
var IDLE_TIMEOUT_OPTIONS = [0, 60 * 1000, 5 * 60 * 1000, 15 * 60 * 1000, 30 * 60 * 1000];
var VAULT_IDLE_TIMEOUT = (function () {
  try {
    var savedRaw = localStorage.getItem(IDLE_TIMEOUT_STORAGE_KEY);
    if (savedRaw === 'never') return Infinity;
    var saved = parseInt(savedRaw, 10);
    if (IDLE_TIMEOUT_OPTIONS.indexOf(saved) >= 0) return saved;
  } catch (e) {}
  return 5 * 60 * 1000;
})();
function idleTimeoutStorageValue(timeout) {
  return timeout === Infinity ? 'never' : String(timeout);
}
function autoLockAwayExpired(awayFor) {
  // awayFor is measured only from a recorded leave; 0/Infinity make
  // Immediately always-expired and Never never-expired here.
  return awayFor >= VAULT_IDLE_TIMEOUT;
}
var SESSION_DB_NAME = 'txt-vault-session';
var SESSION_STORE = 'sessions';
var SESSION_ID = 'current';
var SESSION_INVALID_KEY = '.txt_vault_session_invalid';
var PLAIN_SESSION_KEY = '.txt_vault_plain_session';
var THEME_STORAGE_KEY = '.txt_theme';
var FINGERPRINT_PREF_KEY = '.txt_fingerprint_enabled';
var textEncoder = new TextEncoder();
var textDecoder = new TextDecoder();

var entries = [];
var entryReorderBusy = false;
var entryFieldReorderBusy = false;
var draggedEntryId = null;
var editingId = null;
// In-memory-only drafts of unfinished forms (entry form, master
// password modal, first-setup master password). lockVault() still
// wipes the visible form fields, but the draft is kept in this
// variable and restored after the next unlock, so leaving the app
// mid-entry (auto-lock) does not lose what was being typed. Drafts
// are never written to storage and die with the page.
var entryFormDraft = null;
var securityFormDraft = null;
var setupPasswordDraft = null;
var detailEntryId = null;
var deleteEntryId = null;
var deleteBusy = false;
var selectedEntryIds = new Set();
var pendingDeleteIds = null;
var visiblePasswords = new Set();
// The staggered card fade-in entrance plays only on the first render
// after unlocking. Later re-renders (search, edits, reordering, ...)
// must NOT replay it, or every tap would blank the list for a second.
var cardsEntrancePlayed = false;
var vaultUnlocked = false;
var vaultMode = 'encrypted';
var authMode = 'setup';
var homeMode = 'setup';
var authBusy = false;
var vaultKey = null;
var vaultSalt = null;
var vaultIterations = PBKDF2_ITERATIONS;
var idleTimer = null;
var awayStartedAt = null;
var sessionDbPromise = null;
var sessionQueue = Promise.resolve();
var lastSessionTouch = 0;
var initializeVersion = 0;
var fingerprintAutoPromptTimer = null;
var fingerprintAutoPromptAttempted = false;

function byId(id) {
  return document.getElementById(id);
}

function getSavedTheme() {
  try {
    const value = localStorage.getItem(THEME_STORAGE_KEY);
    return value === 'dark' || value === 'light' ? value : null;
  } catch (error) {
    return null;
  }
}

function getSystemTheme() {
  return window.matchMedia && window.matchMedia('(prefers-color-scheme: dark)').matches ? 'dark' : 'light';
}

function applyTheme(theme, persist = false) {
  const value = theme === 'dark' ? 'dark' : 'light';
  const dark = value === 'dark';
  document.documentElement.dataset.theme = value;
  document.documentElement.style.colorScheme = value;
  document.querySelectorAll('[data-theme-toggle]').forEach(button => {
    const label = dark ? 'Switch to light mode' : 'Switch to dark mode';
    button.setAttribute('aria-pressed', String(dark));
    button.setAttribute('aria-label', label);
    button.title = label;
    const text = button.querySelector('.theme-toggle-label');
    if (text) text.textContent = dark ? 'Light mode' : 'Dark mode';
  });
  const themeColor = document.querySelector('meta[name="theme-color"]');
  if (themeColor) themeColor.setAttribute('content', dark ? '#0F172A' : '#2563EB');
  if (persist) {
    try {
      localStorage.setItem(THEME_STORAGE_KEY, value);
    } catch (error) {
      // The selected theme still works when storage is unavailable.
    }
  }
}

function initializeTheme() {
  applyTheme(getSavedTheme() || getSystemTheme(), false);
  if (!window.matchMedia) return;
  const query = window.matchMedia('(prefers-color-scheme: dark)');
  const update = () => {
    if (!getSavedTheme()) applyTheme(query.matches ? 'dark' : 'light', false);
  };
  if (query.addEventListener) query.addEventListener('change', update);
  else if (query.addListener) query.addListener(update);
}

function toggleTheme() {
  applyTheme(document.documentElement.dataset.theme === 'dark' ? 'light' : 'dark', true);
}

// Base64 helpers keep the encrypted vault portable in localStorage.
function bytesToBase64(bytes) {
  let binary = '';
  for (let i = 0; i < bytes.length; i++) binary += String.fromCharCode(bytes[i]);
  return btoa(binary);
}

function base64ToBytes(value) {
  const binary = atob(value);
  const bytes = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) bytes[i] = binary.charCodeAt(i);
  return bytes;
}

function cryptoAvailable() {
  return !!(window.crypto && window.crypto.subtle && window.crypto.getRandomValues);
}

// Non-extractable CryptoKeys can be persisted by supporting browsers without
// exporting key bytes. If IndexedDB cannot store the key, we simply require a
// password again on the next full load instead of weakening storage security.
function openSessionDb() {
  if (!window.indexedDB) return Promise.reject(new Error('IndexedDB unavailable'));
  if (sessionDbPromise) return sessionDbPromise;
  sessionDbPromise = new Promise((resolve, reject) => {
    const request = window.indexedDB.open(SESSION_DB_NAME, 1);
    request.onupgradeneeded = () => {
      const db = request.result;
      if (!db.objectStoreNames.contains(SESSION_STORE)) db.createObjectStore(SESSION_STORE);
    };
    request.onsuccess = () => resolve(request.result);
    request.onerror = () => reject(request.error);
  });
  return sessionDbPromise;
}

function idbRequest(request) {
  return new Promise((resolve, reject) => {
    request.onsuccess = () => resolve(request.result);
    request.onerror = () => reject(request.error);
  });
}

async function idbGetSession() {
  const db = await openSessionDb();
  const transaction = db.transaction(SESSION_STORE, 'readonly');
  return idbRequest(transaction.objectStore(SESSION_STORE).get(SESSION_ID));
}

async function idbPutSession(record) {
  const db = await openSessionDb();
  const transaction = db.transaction(SESSION_STORE, 'readwrite');
  return idbRequest(transaction.objectStore(SESSION_STORE).put(record, SESSION_ID));
}

async function idbDeleteSession() {
  const db = await openSessionDb();
  const transaction = db.transaction(SESSION_STORE, 'readwrite');
  return idbRequest(transaction.objectStore(SESSION_STORE).delete(SESSION_ID));
}

function queueSessionOperation(operation) {
  sessionQueue = sessionQueue.then(operation).catch(() => {});
  return sessionQueue;
}

function saveSession(closedAt = null) {
  if (!vaultUnlocked) return Promise.resolve();
  if (vaultMode === 'plain') {
    // Plain mode has no key to restore, but timestamps still enforce the
    // same away/idle policy without storing any additional password data.
    localStorage.setItem(PLAIN_SESSION_KEY, JSON.stringify({
      lastActiveAt: Date.now(),
      closedAt
    }));
    return Promise.resolve();
  }
  if (!vaultKey || !vaultSalt) return Promise.resolve();
  const record = {
    key: vaultKey,
    salt: bytesToBase64(vaultSalt),
    iterations: vaultIterations,
    lastActiveAt: Date.now(),
    closedAt
  };
  return queueSessionOperation(() => idbPutSession(record));
}

function clearSession() {
  localStorage.removeItem(PLAIN_SESSION_KEY);
  return queueSessionOperation(() => idbDeleteSession());
}

async function deriveVaultKey(password, salt, iterations) {
  const material = await window.crypto.subtle.importKey(
    'raw',
    textEncoder.encode(password),
    'PBKDF2',
    false,
    ['deriveKey']
  );
  return window.crypto.subtle.deriveKey(
    { name: 'PBKDF2', salt, iterations, hash: 'SHA-256' },
    material,
    { name: 'AES-GCM', length: 256 },
    false,
    ['encrypt', 'decrypt']
  );
}

async function encryptEntries(value, key) {
  const iv = window.crypto.getRandomValues(new Uint8Array(12));
  const encrypted = await window.crypto.subtle.encrypt(
    { name: 'AES-GCM', iv },
    key,
    textEncoder.encode(JSON.stringify(value))
  );
  return {
    iv: bytesToBase64(iv),
    ciphertext: bytesToBase64(new Uint8Array(encrypted))
  };
}

function normalizeEntries(value) {
  if (!Array.isArray(value)) return [];
  return value.filter(item => item && typeof item === 'object').map(item => {
    const rawAccounts = Array.isArray(item.accounts)
      ? item.accounts.filter(account => account && typeof account === 'object').map(account => ({
          label: String(account.label || ''),
          password: String(account.password || ''),
          fields: Array.isArray(account.fields)
            ? account.fields.filter(field => field && typeof field === 'object').map(field => ({
                label: String(field.label || 'Field'),
                value: String(field.value || '')
              })).slice(0, 50)
            : []
        })).slice(0, 50)
      : [];
    const itemFields = Array.isArray(item.fields)
      ? item.fields.filter(field => field && typeof field === 'object').map(field => ({
          label: String(field.label || 'Field'),
          value: String(field.value || '')
        }))
      : [];
    const primaryFields = itemFields.length ? itemFields : ((rawAccounts[0] && rawAccounts[0].fields) || []);
    const primary = {
      label: String(item.accountLabel || item.account || item.label || (rawAccounts[0] && rawAccounts[0].label) || ''),
      password: String(item.password || (rawAccounts[0] && rawAccounts[0].password) || ''),
      fields: primaryFields
    };
    const extras = rawAccounts.slice(1).filter(account => account.password);
    const accounts = primary.password ? [primary, ...extras] : extras;
    return {
      id: String(item.id || `${Date.now()}-${Math.random()}`),
      site: String(item.site || 'Untitled'),
      accountLabel: accounts.length ? accounts[0].label : primary.label,
      url: String(item.url || ''),
      password: accounts.length ? accounts[0].password : '',
      accounts,
      fields: primaryFields,
      notes: String(item.notes || ''),
      updated: Number(item.updated) || Date.now()
    };
  });
}

function entryAccounts(entry) {
  const normalizeFields = fields => (Array.isArray(fields) ? fields : [])
    .filter(field => field && typeof field === 'object')
    .map(field => ({ label: String(field.label || 'Field'), value: String(field.value || '') }))
    .filter(field => field.value);
  if (Array.isArray(entry.accounts)) {
    const valid = entry.accounts.filter(account => account && account.password)
      .map((account, index) => ({
        label: String(account.label || ''),
        password: String(account.password),
        fields: index === 0 ? normalizeFields(entry.fields) : normalizeFields(account.fields)
      }));
    if (valid.length) return valid;
  }
  return entry.password ? [{ label: entry.accountLabel || '', password: entry.password, fields: normalizeFields(entry.fields) }] : [];
}

function readLegacyEntries() {
  const raw = localStorage.getItem(LEGACY_STORAGE_KEY);
  if (!raw) return [];
  const parsed = JSON.parse(raw);
  if (!Array.isArray(parsed)) throw new Error('Invalid legacy vault');
  return normalizeEntries(parsed);
}

async function decryptVaultWithKey(key) {
  const raw = localStorage.getItem(VAULT_STORAGE_KEY);
  if (!raw) throw new Error('No encrypted vault found');
  const record = JSON.parse(raw);
  if (record.version !== VAULT_VERSION || !record.salt || !record.iv || !record.ciphertext || !record.iterations) {
    throw new Error('Invalid vault record');
  }
  const decrypted = await window.crypto.subtle.decrypt(
    { name: 'AES-GCM', iv: base64ToBytes(record.iv) },
    key,
    base64ToBytes(record.ciphertext)
  );
  return normalizeEntries(JSON.parse(textDecoder.decode(decrypted)));
}

async function decryptVault(password) {
  const raw = localStorage.getItem(VAULT_STORAGE_KEY);
  if (!raw) throw new Error('No encrypted vault found');
  const record = JSON.parse(raw);
  if (record.version !== VAULT_VERSION || !record.salt || !record.iv || !record.ciphertext || !record.iterations) {
    throw new Error('Invalid vault record');
  }
  const salt = base64ToBytes(record.salt);
  const key = await deriveVaultKey(password, salt, record.iterations);
  return {
    entries: await decryptVaultWithKey(key),
    key,
    salt,
    iterations: record.iterations
  };
}

async function restoreUnlockedSession() {
  await sessionQueue;
  const session = await idbGetSession();
  if (!session || !session.key) return false;
  const referenceTime = session.closedAt || session.lastActiveAt || 0;
  if (!referenceTime || Date.now() - referenceTime >= VAULT_IDLE_TIMEOUT) {
    await clearSession();
    return false;
  }
  const raw = localStorage.getItem(VAULT_STORAGE_KEY);
  if (!raw) return false;
  const vaultRecord = JSON.parse(raw);
  if (session.salt !== vaultRecord.salt || session.iterations !== vaultRecord.iterations) {
    await clearSession();
    return false;
  }
  entries = await decryptVaultWithKey(session.key);
  vaultKey = session.key;
  vaultSalt = base64ToBytes(session.salt);
  vaultIterations = session.iterations;
  vaultUnlocked = true;
  localStorage.removeItem(SESSION_INVALID_KEY);
  showApp();
  saveSession(null);
  return true;
}

// Every edit is encrypted again with a fresh IV before it reaches storage.
async function save() {
  if (!vaultUnlocked) throw new Error('Vault is locked');
  if (vaultMode === 'plain') {
    localStorage.setItem(VAULT_STORAGE_KEY, JSON.stringify({
      version: VAULT_VERSION,
      mode: 'plain',
      entries
    }));
    localStorage.removeItem(LEGACY_STORAGE_KEY);
    return;
  }
  if (!vaultKey || !vaultSalt) throw new Error('Vault is locked');
  const encrypted = await encryptEntries(entries, vaultKey);
  const record = {
    version: VAULT_VERSION,
    mode: 'encrypted',
    salt: bytesToBase64(vaultSalt),
    iterations: vaultIterations,
    ...encrypted
  };
  localStorage.setItem(VAULT_STORAGE_KEY, JSON.stringify(record));
  // Remove the old plaintext prototype data after a successful encrypted write.
  localStorage.removeItem(LEGACY_STORAGE_KEY);
  saveSession(null);
}

// LOADER
window.addEventListener('load', () => {
  setTimeout(() => {
    const loader = byId('loader');
    if (!loader) return;
    loader.classList.add('done');
    setTimeout(() => loader.remove(), 700);
  }, 1700);
});

// AUTHENTICATION / VAULT STATE
function setAppVisible(visible) {
  byId('appShell').classList.toggle('hidden', !visible);
}

function clearAuthError() {
  const error = byId('authError');
  error.textContent = '';
  error.classList.add('hidden');
}

function showAuthError(message) {
  const error = byId('authError');
  error.textContent = message;
  error.classList.remove('hidden');
}

function resetAuthPasswordVisibility() {
  byId('masterInput').type = 'password';
  byId('confirmInput').type = 'password';
  byId('masterShowBtn').textContent = 'Show';
  byId('confirmShowBtn').textContent = 'Show';
}

function clearAuthInputs() {
  byId('masterInput').value = '';
  byId('confirmInput').value = '';
  resetAuthPasswordVisibility();
  clearAuthError();
}

function bindAuthShowButton(buttonId, inputId) {
  byId(buttonId).addEventListener('click', () => {
    const input = byId(inputId);
    const show = input.type === 'password';
    input.type = show ? 'text' : 'password';
    byId(buttonId).textContent = show ? 'Hide' : 'Show';
  });
}

function updateVaultModeUI() {
  const plain = vaultMode === 'plain';
  byId('lockBtn').classList.remove('hidden');
  byId('footerNote').textContent = plain
    ? 'No master password • passwords are stored unencrypted on this device.'
    : 'Encrypted on this device with your master password.';
}

function updateNoMasterChoice() {
  const setup = authMode === 'setup';
  const noPassword = setup && byId('noMasterCheckbox').checked;
  byId('masterField').classList.toggle('hidden', noPassword);
  byId('confirmField').classList.toggle('hidden', !setup || noPassword);
  byId('confirmInput').classList.toggle('hidden', !setup || noPassword);
  byId('masterInput').disabled = noPassword;
  byId('confirmInput').disabled = noPassword;
  byId('masterShowBtn').disabled = noPassword;
  byId('confirmShowBtn').disabled = noPassword;
  byId('noMasterOption').classList.toggle('hidden', !setup);
  byId('noMasterWarning').classList.toggle('hidden', !noPassword);
  if (!authBusy) {
    byId('authActionBtn').textContent = noPassword
      ? 'Create vault without password'
      : (setup ? 'Create vault' : 'Unlock');
  }
}

function configureAuthForm(mode) {
  authMode = mode;
  const setup = mode === 'setup';
  byId('authTitle').textContent = setup ? 'Create your master password' : 'Vault Locked';
  byId('authSubtitle').textContent = setup
    ? 'Choose a master password to encrypt your vault'
    : 'Enter your master password to unlock';
  byId('masterInput').placeholder = setup ? 'Master password' : 'Master password';
  byId('masterInput').autocomplete = setup ? 'new-password' : 'current-password';
  byId('confirmField').classList.toggle('hidden', !setup);
  byId('confirmInput').classList.toggle('hidden', !setup);
  byId('lockBackBtn').classList.remove('hidden');
  byId('authActionBtn').textContent = setup ? 'Create vault' : 'Unlock';
  byId('authHint').textContent = setup
    ? 'Use at least 8 characters. You will need this password to unlock your vault.'
    : 'Your passwords are encrypted on this device.';
  clearAuthInputs();
  byId('noMasterCheckbox').checked = false;
  updateNoMasterChoice();
  if (setup && setupPasswordDraft) {
    byId('masterInput').value = setupPasswordDraft.master || '';
    byId('confirmInput').value = setupPasswordDraft.confirm || '';
    byId('noMasterCheckbox').checked = !!setupPasswordDraft.noMaster;
    updateNoMasterChoice();
  }
  updateFingerprintUnlockButton();
}

function setAuthBusy(busy, label) {
  authBusy = busy;
  const button = byId('authActionBtn');
  button.disabled = busy;
  button.textContent = busy ? label : (
    authMode === 'setup' && byId('noMasterCheckbox').checked
      ? 'Create vault without password'
      : (authMode === 'setup' ? 'Create vault' : 'Unlock')
  );
}

function showSetupScreen() {
  homeMode = 'setup';
  awayStartedAt = null;
  clearIdleTimer();
  setAppVisible(false);
  byId('lockedHome').classList.add('hidden');
  configureAuthForm('setup');
  byId('lockScreen').classList.remove('hidden');
  setTimeout(() => byId('masterInput').focus(), 50);
}

function showUnlockScreen() {
  homeMode = 'unlock';
  awayStartedAt = null;
  clearIdleTimer();
  setAppVisible(false);
  byId('lockedHome').classList.add('hidden');
  configureAuthForm('unlock');
  byId('lockScreen').classList.remove('hidden');
  scheduleFingerprintAutoPrompt();
  setTimeout(() => byId('masterInput').focus(), 50);
}

function showPlainUnlockScreen() {
  homeMode = 'unlock';
  awayStartedAt = null;
  clearIdleTimer();
  vaultUnlocked = false;
  setAppVisible(false);
  byId('lockedHome').classList.add('hidden');
  configureAuthForm('unlock');
  byId('masterField').classList.add('hidden');
  byId('masterInput').disabled = true;
  byId('masterShowBtn').disabled = true;
  byId('confirmField').classList.add('hidden');
  byId('confirmInput').disabled = true;
  byId('confirmShowBtn').disabled = true;
  byId('noMasterOption').classList.add('hidden');
  byId('noMasterWarning').classList.remove('hidden');
  byId('noMasterWarning').textContent = 'This vault has no master password. Entries are stored unencrypted on this device.';
  byId('authTitle').textContent = 'Vault Locked';
  byId('authSubtitle').textContent = 'Open your password-free vault';
  byId('authActionBtn').textContent = 'Open vault';
  byId('authActionBtn').disabled = false;
  byId('authHint').textContent = 'No master password is required. Your entries remain unencrypted.';
  byId('lockScreen').classList.remove('hidden');
}

function showLockedHome(mode = 'unlock') {
  homeMode = mode;
  awayStartedAt = null;
  clearIdleTimer();
  const setup = mode === 'setup';
  byId('lockedHomeTitle').textContent = setup ? 'Welcome to .txt' : 'Your vault is locked';
  byId('lockedHomeText').textContent = setup
    ? 'Set up a master password to protect your vault.'
    : (vaultMode === 'plain'
      ? 'Open your password-free vault. Entries are stored unencrypted on this device.'
      : 'Enter your master password to view your passwords.');
  byId('lockedHomeUnlockBtn').textContent = setup ? 'Set up vault' : (vaultMode === 'plain' ? 'Open vault' : 'Unlock vault');
  byId('lockScreen').classList.add('hidden');
  byId('lockedHome').classList.remove('hidden');
  setAppVisible(false);
}

function showApp() {
  vaultUnlocked = true;
  awayStartedAt = null;
  fingerprintAutoPromptAttempted = false;
  if (fingerprintAutoPromptTimer) { clearTimeout(fingerprintAutoPromptTimer); fingerprintAutoPromptTimer = null; }
  byId('lockScreen').classList.add('hidden');
  byId('lockedHome').classList.add('hidden');
  setAppVisible(true);
  updateVaultModeUI();
  if (typeof updateSecurityButtons === 'function') updateSecurityButtons();
  render();
  scheduleIdleLock();
  if (restoreEntryFormDraft() || restoreSecurityFormDraft()) {
    showToast('Restored your unfinished password form');
  }
}

function clearIdleTimer() {
  if (idleTimer) clearTimeout(idleTimer);
  idleTimer = null;
}

function scheduleIdleLock() {
  // No foreground inactivity timer: being simply inactive inside the
  // app must never lock it. The countdown starts when the app is
  // left/closed (awayStartedAt on hide/pagehide, closedAt/lastActiveAt
  // in the saved session for cold starts) and is checked on return.
  clearIdleTimer();
}

function noteActivity() {
  if (!vaultUnlocked) return;
  const now = Date.now();
  if (awayStartedAt && autoLockAwayExpired(now - awayStartedAt)) {
    lockVault();
    return;
  }
  awayStartedAt = null;
  scheduleIdleLock();
  if (now - lastSessionTouch >= 1000) {
    lastSessionTouch = now;
    saveSession(null);
  }
}

function handleVisibilityChange() {
  if (!vaultUnlocked) {
    if (document.hidden) captureSetupPasswordDraft();
    clearIdleTimer();
    return;
  }
  if (document.hidden) {
    awayStartedAt = Date.now();
    clearIdleTimer();
    saveSession(awayStartedAt);
    return;
  }
  if (awayStartedAt && autoLockAwayExpired(Date.now() - awayStartedAt)) {
    lockVault();
    return;
  }
  awayStartedAt = null;
  saveSession(null);
  scheduleIdleLock();
}

function handlePageHide() {
  if (!vaultUnlocked) {
    captureSetupPasswordDraft();
    return;
  }
  awayStartedAt = Date.now();
  clearIdleTimer();
  saveSession(awayStartedAt);
}

function handlePageShow(event) {
  if (!event.persisted) return;
  if (!vaultUnlocked) {
    initialize();
    return;
  }
  if (awayStartedAt && autoLockAwayExpired(Date.now() - awayStartedAt)) {
    lockVault();
    return;
  }
  awayStartedAt = null;
  setAppVisible(true);
  byId('lockScreen').classList.add('hidden');
  byId('lockedHome').classList.add('hidden');
  saveSession(null);
  scheduleIdleLock();
}

function captureSetupPasswordDraft() {
  if (vaultUnlocked || authMode !== 'setup') return;
  const draft = {
    master: byId('masterInput').value,
    confirm: byId('confirmInput').value,
    noMaster: byId('noMasterCheckbox').checked
  };
  setupPasswordDraft = (draft.master || draft.confirm || draft.noMaster) ? draft : null;
}

function captureEntryFormDraft() {
  const overlay = byId('modalOverlay');
  if (!overlay || overlay.classList.contains('hidden')) return null;
  const fields = [...document.querySelectorAll('#fieldsList .field-row')].map(row => ({
    label: row.querySelector('.field-label-input')?.value || '',
    value: row.querySelector('.field-value-input')?.value || ''
  }));
  const accounts = [...document.querySelectorAll('#accountsList .account-row')].map(row => ({
    label: row.querySelector('.account-name-input')?.value || '',
    password: row.querySelector('.account-password-input')?.value || '',
    fields: [...row.querySelectorAll('.account-field-row')].map(fieldRow => ({
      label: fieldRow.querySelector('.account-field-label-input')?.value || '',
      value: fieldRow.querySelector('.account-field-value-input')?.value || ''
    }))
  }));
  const draft = {
    editingId,
    site: byId('fSite').value,
    accountLabel: byId('fAccountLabel').value,
    url: byId('fUrl').value,
    password: byId('fPassword').value,
    notes: byId('fNotes').value,
    fields,
    accounts
  };
  const hasValue = draft.site.trim() || draft.accountLabel.trim() || draft.url.trim() ||
    draft.password || draft.notes.trim() ||
    fields.some(field => field.value.trim()) ||
    accounts.some(account => account.password || account.label.trim() ||
      account.fields.some(field => field.value.trim()));
  return hasValue ? draft : null;
}

function captureSecurityFormDraft() {
  const modal = byId('securityModal');
  if (!modal || modal.classList.contains('hidden')) return null;
  let mode = 'change';
  try { mode = securityMode || mode; } catch (e) {}
  const draft = {
    mode,
    current: byId('currentMasterPassword').value,
    next: byId('newMasterPassword').value,
    confirmation: byId('confirmNewMasterPassword').value
  };
  return (draft.current || draft.next || draft.confirmation) ? draft : null;
}

function restoreEntryFormDraft() {
  const draft = entryFormDraft;
  entryFormDraft = null;
  if (!draft || !vaultUnlocked) return false;
  editingId = draft.editingId;
  byId('modalTitle').textContent = draft.editingId ? 'Edit Password' : 'New Password';
  byId('saveBtn').textContent = draft.editingId ? 'Save Changes' : 'Save Password';
  byId('fSite').value = draft.site || '';
  byId('fAccountLabel').value = draft.accountLabel || '';
  byId('fUrl').value = draft.url || '';
  byId('fPassword').value = draft.password || '';
  byId('fPassword').type = 'password';
  byId('fNotes').value = draft.notes || '';
  byId('fieldsList').innerHTML = '';
  (draft.fields && draft.fields.length ? draft.fields : [{ label: 'Email', value: '' }])
    .forEach(field => addFieldRow(field.label, field.value));
  byId('accountsList').innerHTML = '';
  (draft.accounts || []).forEach(account => addAccountRow(account.label, account.password, account.fields));
  updateStrength();
  byId('modalOverlay').classList.remove('hidden');
  document.body.classList.add('editing-active');
  return true;
}

function restoreSecurityFormDraft() {
  const draft = securityFormDraft;
  securityFormDraft = null;
  if (!draft || !vaultUnlocked || typeof openSecurityModal !== 'function') return false;
  openSecurityModal(draft.mode);
  byId('currentMasterPassword').value = draft.current || '';
  byId('newMasterPassword').value = draft.next || '';
  byId('confirmNewMasterPassword').value = draft.confirmation || '';
  return true;
}

function lockVault() {
  fingerprintAutoPromptAttempted = false;
  if (vaultUnlocked) {
    // Keep unfinished forms restorable after the next unlock; the
    // visible fields are still wiped below, only the in-memory
    // draft variables carry the values across the lock.
    entryFormDraft = captureEntryFormDraft();
    securityFormDraft = captureSecurityFormDraft();
  }
  if (typeof resetVaultFeatures === 'function') resetVaultFeatures();
  closeModal();
  if (typeof resetDeleteConfirmation === 'function') resetDeleteConfirmation();
  detailEntryId = null;
  byId('entryDetailTab').classList.add('hidden');
  byId('generatorTab').classList.add('hidden');
  byId('reuseModal').classList.add('hidden');
  byId('vaultMain').classList.remove('hidden');
  byId('detailContent').innerHTML = '';
  if (!vaultUnlocked) {
    if (vaultMode === 'plain') showPlainUnlockScreen();
    else showUnlockScreen();
    return;
  }
  const wasPlain = vaultMode === 'plain';
  // Clear plaintext from the page and memory when locking.
  entries = [];
  visiblePasswords.clear();
  cardsEntrancePlayed = false;
  selectedEntryIds.clear();
  syncSelectionUI();
  editingId = null;
  vaultKey = null;
  vaultSalt = null;
  vaultUnlocked = false;
  awayStartedAt = null;
  clearIdleTimer();
  localStorage.setItem(SESSION_INVALID_KEY, '1');
  clearSession();
  byId('list').innerHTML = '';
  byId('searchInput').value = '';
  byId('fSite').value = '';
  byId('fAccountLabel').value = '';
  byId('fUrl').value = '';
  byId('fPassword').value = '';
  byId('fPassword').type = 'password';
  byId('fNotes').value = '';
  byId('fieldsList').innerHTML = '';
  byId('accountsList').innerHTML = '';
  if (wasPlain) showPlainUnlockScreen();
  else showUnlockScreen();
  showToast('Vault locked');
}

function backFromLock() {
  const wasSetup = authMode === 'setup';
  clearAuthInputs();
  setupPasswordDraft = null;
  fingerprintAutoPromptAttempted = false;
  // Back must never reveal the vault, even if state was restored unexpectedly.
  if (!wasSetup && vaultUnlocked) lockVault();
  byId('lockScreen').classList.add('hidden');
  showLockedHome(wasSetup ? 'setup' : 'unlock');
}

function setupPlainVault() {
  try {
    const initialEntries = readLegacyEntries();
    localStorage.setItem(VAULT_STORAGE_KEY, JSON.stringify({
      version: VAULT_VERSION,
      mode: 'plain',
      entries: initialEntries
    }));
    localStorage.removeItem(LEGACY_STORAGE_KEY);
    entries = initialEntries;
    vaultMode = 'plain';
    vaultKey = null;
    vaultSalt = null;
    vaultUnlocked = true;
    localStorage.removeItem(SESSION_INVALID_KEY);
    clearSession();
    clearAuthInputs();
    showApp();
    saveSession(null);
    showToast('Vault created without a master password');
  } catch (error) {
    showAuthError('Could not create the vault. Please check your browser storage.');
  }
}

function unlockPlainVault() {
  try {
    const raw = localStorage.getItem(VAULT_STORAGE_KEY);
    if (!raw) throw new Error('No vault found');
    const record = JSON.parse(raw);
    if (record.mode !== 'plain') throw new Error('Not a password-free vault');
    entries = normalizeEntries(record.entries);
    vaultMode = 'plain';
    vaultKey = null;
    vaultSalt = null;
    vaultUnlocked = true;
    localStorage.removeItem(SESSION_INVALID_KEY);
    clearSession();
    showApp();
    saveSession(null);
  } catch (error) {
    vaultMode = 'encrypted';
    showSetupScreen();
    showAuthError('Could not open this password-free vault.');
  }
}

async function setupVault() {
  const password = byId('masterInput').value;
  const confirmation = byId('confirmInput').value;
  clearAuthError();
  if (password.length < 8) {
    showAuthError('Use at least 8 characters for your master password.');
    return;
  }
  if (password !== confirmation) {
    showAuthError('The master passwords do not match.');
    return;
  }
  if (!cryptoAvailable()) {
    showAuthError('This browser needs a secure connection to encrypt your vault.');
    return;
  }

  setAuthBusy(true, 'Creating…');
  try {
    const initialEntries = readLegacyEntries();
    const salt = window.crypto.getRandomValues(new Uint8Array(16));
    const key = await deriveVaultKey(password, salt, PBKDF2_ITERATIONS);
    const encrypted = await encryptEntries(initialEntries, key);
    const record = {
      version: VAULT_VERSION,
      mode: 'encrypted',
      salt: bytesToBase64(salt),
      iterations: PBKDF2_ITERATIONS,
      ...encrypted
    };
    localStorage.setItem(VAULT_STORAGE_KEY, JSON.stringify(record));
    localStorage.removeItem(LEGACY_STORAGE_KEY);
    localStorage.removeItem(PLAIN_SESSION_KEY);
    entries = initialEntries;
    vaultMode = 'encrypted';
    vaultKey = key;
    vaultSalt = salt;
    vaultIterations = PBKDF2_ITERATIONS;
    vaultUnlocked = true;
    localStorage.removeItem(SESSION_INVALID_KEY);
    clearAuthInputs();
    setupPasswordDraft = null;
    showApp();
    saveSession(null);
    showToast('Vault created');
  } catch (error) {
    showAuthError('Could not create the vault. Please check your browser storage and try again.');
  } finally {
    setAuthBusy(false);
  }
}

async function unlockVault() {
  const password = byId('masterInput').value;
  clearAuthError();
  if (!password) {
    showAuthError('Enter your master password.');
    return;
  }
  if (!cryptoAvailable()) {
    showAuthError('This browser needs a secure connection to unlock your vault.');
    return;
  }

  setAuthBusy(true, 'Unlocking…');
  try {
    const unlocked = await decryptVault(password);
    entries = unlocked.entries;
    vaultKey = unlocked.key;
    vaultSalt = unlocked.salt;
    vaultIterations = unlocked.iterations;
    vaultUnlocked = true;
    localStorage.removeItem(LEGACY_STORAGE_KEY);
    localStorage.removeItem(SESSION_INVALID_KEY);
    clearAuthInputs();
    showApp();
    saveSession(null);
    showToast('Vault unlocked');
  } catch (error) {
    showAuthError('Incorrect master password. Please try again.');
  } finally {
    setAuthBusy(false);
  }
}

// FINGERPRINT UNLOCK (lock screen side): the native shell holds the
// master password sealed inside an AndroidKeyStore key that only
// decrypts after a successful fingerprint prompt. On success it hands
// the password back here and we run the normal unlock. The typed
// password always remains available as fallback.
function fingerprintBridge() {
  return window.AndroidVault && typeof window.AndroidVault.biometricAvailable === 'function'
    ? window.AndroidVault
    : null;
}

function updateFingerprintUnlockButton() {
  const button = byId('fingerprintUnlockBtn');
  if (!button) return;
  let show = false;
  try {
    const bridge = fingerprintBridge();
    show = authMode === 'unlock'
      && vaultMode === 'encrypted'
      && localStorage.getItem(FINGERPRINT_PREF_KEY) === '1'
      && !!bridge
      && bridge.biometricAvailable()
      && typeof bridge.hasFingerprintUnlock === 'function'
      && bridge.hasFingerprintUnlock();
  } catch (e) {
    show = false;
  }
  button.classList.toggle('hidden', !show);
  return show;
}

// When fingerprint unlock is turned on, the lock/open screen offers it
// automatically: the system prompt appears once shortly after the
// screen shows (the Use fingerprint button stays there afterwards).
function scheduleFingerprintAutoPrompt() {
  if (fingerprintAutoPromptTimer) clearTimeout(fingerprintAutoPromptTimer);
  fingerprintAutoPromptTimer = setTimeout(() => {
    fingerprintAutoPromptTimer = null;
    if (vaultUnlocked || authMode !== 'unlock' || fingerprintAutoPromptAttempted) return;
    if (byId('lockScreen').classList.contains('hidden')) return;
    if (!updateFingerprintUnlockButton()) return;
    fingerprintAutoPromptAttempted = true;
    requestFingerprintUnlock();
  }, 500);
}

function requestFingerprintUnlock() {
  clearAuthError();
  const bridge = fingerprintBridge();
  if (!bridge || typeof bridge.unlockWithFingerprint !== 'function') {
    showAuthError('Fingerprint unlock is not available on this phone.');
    return;
  }
  try {
    bridge.unlockWithFingerprint();
  } catch (e) {
    showAuthError('Fingerprint unlock could not start. Please use your master password.');
  }
}

function onFingerprintUnlockResult(success, value) {
  if (!success) {
    if (value === 'FINGERPRINT_NOT_ENROLLED' || value === 'FINGERPRINT_INVALIDATED') {
      try { localStorage.removeItem(FINGERPRINT_PREF_KEY); } catch (e) {}
      const box = byId('fingerprintToggle');
      if (box) box.checked = false;
      updateFingerprintUnlockButton();
showAuthError('Fingerprint unlock is no longer available. Please use your master password — you can turn it on again in the sidebar.');
    } else if (value) {
      showAuthError(value);
    }
    return;
  }
  byId('masterInput').value = value || '';
  unlock();
  byId('masterInput').value = '';
}

function unlock() {
  if (authBusy) return;
  if (authMode === 'unlock' && vaultMode === 'plain') {
    unlockPlainVault();
    return;
  }
  if (authMode === 'setup' && byId('noMasterCheckbox').checked) {
    setupPlainVault();
    return;
  }
  if (authMode === 'setup') setupVault();
  else unlockVault();
}

// RENDER
function strength(pw) {
  if (!pw) return { label: '—', color: '#DC2626', pct: 0 };
  let score = 0;
  if (pw.length >= 8) score++;
  if (pw.length >= 12) score++;
  if (/[A-Z]/.test(pw) && /[a-z]/.test(pw)) score++;
  if (/\d/.test(pw)) score++;
  if (/[^A-Za-z0-9]/.test(pw)) score++;
  const levels = [
    { label: 'Weak', color: '#DC2626', pct: 20 },
    { label: 'Fair', color: '#F59E0B', pct: 45 },
    { label: 'Good', color: '#3B82F6', pct: 70 },
    { label: 'Strong', color: '#2563EB', pct: 90 },
    { label: 'Strong', color: '#2563EB', pct: 100 }
  ];
  return levels[Math.min(score, 4)];
}

function entryFieldsHtml(entry, includeCopy = false, reorder = false) {
  if (!entry.fields.length) {
    return `<span class="detail-row"><span class="detail-label">Details</span><span class="detail-value empty">No additional fields</span></span>`;
  }
  return entry.fields.map((field, index) => `
    <span class="detail-row" ${reorder ? `data-label-row data-entry-id="${escapeJs(entry.id)}" data-field-index="${index}" title="Hold to rearrange label"` : ''}>
      <span class="detail-label">${escapeHtml(field.label)}</span>
      <span class="detail-value">${escapeHtml(field.value)}</span>
      ${includeCopy ? `<button class="copy-btn" type="button" onclick="event.stopPropagation();copyText('${escapeJs(field.value)}')" title="Copy">${icon('copy')} Copy</button>` : ''}
      ${reorder ? `<span class="detail-reorder"><span class="detail-drag-hint" aria-hidden="true" title="Hold to rearrange">↕</span>
        <button class="detail-move" type="button" onclick="event.stopPropagation();moveEntryField('${escapeJs(entry.id)}', ${index}, -1)" title="Move label up" aria-label="Move ${escapeHtml(field.label)} up">↑</button>
        <button class="detail-move" type="button" onclick="event.stopPropagation();moveEntryField('${escapeJs(entry.id)}', ${index}, 1)" title="Move label down" aria-label="Move ${escapeHtml(field.label)} down">↓</button>
      </span>` : ''}
    </span>`).join('');
}

function passwordUsageMap() {
  const map = {};
  entries.forEach(entry => {
    entryAccounts(entry).forEach((account, accountIndex) => {
      if (!account.password) return;
      (map[account.password] = map[account.password] || []).push({
        entryId: entry.id,
        site: entry.site || 'Untitled',
        accountIndex,
        label: account.label || ''
      });
    });
  });
  return map;
}

function accountUsageName(usage) {
  if (usage.label) return usage.label;
  return usage.accountIndex === 0 ? 'Main account' : `Account ${usage.accountIndex + 1}`;
}

function showPasswordReuse(password) {
  const usages = passwordUsageMap()[password] || [];
  const description = byId('reuseDescription');
  if (description) {
    description.textContent = usages.length > 1
      ? 'This password is used for these accounts — tap one to open it:'
      : 'This password is not reused anywhere else.';
  }
  byId('reuseList').innerHTML = usages.length > 1
    ? usages.map(usage => `
        <button type="button" class="reuse-item" onclick="closeReuseModal();openEntryDetails('${escapeJs(usage.entryId)}')">
          <span class="reuse-item-site">${escapeHtml(usage.site)}</span>
          <span class="reuse-item-account">${escapeHtml(accountUsageName(usage))}</span>
        </button>`).join('')
    : '<p class="reuse-empty">No other accounts use this password.</p>';
  byId('reuseModal').classList.remove('hidden');
}

function closeReuseModal() {
  byId('reuseModal').classList.add('hidden');
}

function getVisibleEntries() {
  const query = byId('searchInput').value.trim().toLowerCase();
  return entries.filter(entry => {
    if (!query) return true;
    if (entry.site.toLowerCase().includes(query)) return true;
    if ((entry.url || '').toLowerCase().includes(query)) return true;
    if ((entry.notes || '').toLowerCase().includes(query)) return true;
    return entryAccounts(entry).some(account =>
      (account.label || '').toLowerCase().includes(query) ||
      (account.fields || []).some(field => `${field.label || ''} ${field.value || ''}`.toLowerCase().includes(query)));
  });
}

function render() {
  if (!vaultUnlocked) return;
  const playEntrance = !cardsEntrancePlayed;
  const query = byId('searchInput').value.trim().toLowerCase();
  const list = byId('list');
  const empty = byId('emptyState');
  const filtered = getVisibleEntries();

  byId('countText').textContent = entries.length === 0
    ? '0 saved'
    : `${entries.length} saved • ${filtered.length} shown`;

  if (entries.length === 0) {
    list.innerHTML = '';
    empty.classList.remove('hidden');
    return;
  }
  empty.classList.add('hidden');

  if (filtered.length === 0) {
    list.innerHTML = `<div class="empty-state"><h2>No results for “${escapeHtml(query)}”</h2><p>Try a different search.</p></div>`;
    return;
  }

  const passwordUseMap = passwordUsageMap();

  list.innerHTML = filtered.map((entry, index) => {
    const accounts = entryAccounts(entry);
    const primaryAccount = accounts[0] || { label: entry.accountLabel || '', password: entry.password || '' };
    const passwordStrength = strength(primaryAccount.password);
    const isReusedPassword = !!primaryAccount.password && (passwordUseMap[primaryAccount.password] || []).length > 1;
    const isVisible = visiblePasswords.has(entry.id);
    const displayPassword = isVisible ? primaryAccount.password : '•'.repeat(Math.min(primaryAccount.password.length, 14));
    const initial = (entry.site || '?').trim().charAt(0).toUpperCase();
    const date = new Date(entry.updated).toLocaleDateString('en-GB', { day: 'numeric', month: 'short', year: 'numeric' });
    const fieldsHtml = entryFieldsHtml(entry);
    const extraAccountsHtml = accounts.slice(1).map((account, extraIndex) => {
      const accountIndex = extraIndex + 1;
      const accountVisible = visiblePasswords.has(`${entry.id}#${accountIndex}`);
      const accountDisplay = accountVisible ? account.password : '•'.repeat(Math.min(account.password.length, 14));
      const accountFieldsHtml = (account.fields || []).map(field => `
            <span class="detail-row ps-account-field"><span class="detail-label">${escapeHtml(field.label)}</span><span class="detail-value">${escapeHtml(field.value)}</span></span>`).join('');
      const firstFieldValue = (account.fields && account.fields[0] && account.fields[0].value) || '';
      const accountHeading = account.label || (firstFieldValue ? '' : `Account ${accountIndex + 1}`);
      const showAccountHeading = accountHeading && accountHeading !== firstFieldValue;
      return `
          <div class="ps-account">
            ${showAccountHeading ? `<div class="ps-label ps-account-name">${escapeHtml(accountHeading)}</div>` : ''}${accountFieldsHtml}
            <div class="password-side">
              <div class="ps-label">Password</div>
              <div class="ps-value-row"><span class="ps-value">${escapeHtml(accountDisplay)}</span></div>
              <div class="ps-actions">
                <button class="ps-btn eye" type="button" onclick="toggleAccountPw('${escapeJs(entry.id)}', ${accountIndex})">${accountVisible ? icon('eyeOff') + ' Hide' : icon('eye') + ' Show'}</button>
                <button class="ps-btn copy" type="button" onclick="copyText('${escapeJs(account.password)}')">${icon('copy')} Copy</button>
              </div>
            </div>
          </div>`;
    }).join('');

    return `
    <article class="card${selectedEntryIds.has(entry.id) ? ' selected' : ''}${playEntrance ? ' card-enter' : ''}" data-entry-id="${escapeHtml(entry.id)}"${playEntrance ? ` style="animation-delay:${Math.min(index, 12) * 60}ms"` : ''}>
      <button type="button" class="select-badge${selectedEntryIds.has(entry.id) ? ' checked' : ''}" onclick="event.stopPropagation();toggleEntrySelection('${escapeJs(entry.id)}')" aria-label="Select this card" title="Select card"><svg class="select-check-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="3" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M4.5 12.5 9.8 17.8 19.5 6.2"/></svg></button>
      <div class="card-head">
        <span class="drag-handle" data-drag-handle role="button" tabindex="0" aria-label="Hold and drag to reorder ${escapeHtml(entry.site)}, or use arrow keys" title="Hold to rearrange">↕</span>
        <button class="avatar avatar-trigger" type="button" onclick="openEntryDetails('${escapeJs(entry.id)}')" aria-label="Open details for ${escapeHtml(entry.site)}" title="Open full details">${escapeHtml(initial)}</button>
        <div class="card-title">
          <h3>${escapeHtml(entry.site)}</h3>
          <span>${escapeHtml(entry.url)}</span>
        </div>
        <div class="card-actions">
          <button class="mini-btn reorder-btn" type="button" data-move-entry="-1" title="Move up" aria-label="Move ${escapeHtml(entry.site)} up">↑</button>
          <button class="mini-btn reorder-btn" type="button" data-move-entry="1" title="Move down" aria-label="Move ${escapeHtml(entry.site)} down">↓</button>
          <button class="mini-btn" type="button" onclick="openEdit('${escapeJs(entry.id)}')" title="Edit">${icon('edit')}</button>
          <button class="mini-btn danger" type="button" onclick="deleteEntry('${escapeJs(entry.id)}')" title="Delete">${icon('trash')}</button>
        </div>
      </div>

      <div class="card-body">
        <button class="details-list details-trigger" type="button" onclick="openEntryDetails('${escapeJs(entry.id)}')" aria-label="Open labels and notes for ${escapeHtml(entry.site)}">
          <span class="details-preview-head"><span>Labels &amp; details</span><span>Open tab →</span></span>
          ${entry.accountLabel ? `<span class="card-first-name">${escapeHtml(entry.accountLabel)}</span>` : ''}${fieldsHtml}
        </button>
        <div class="password-stack">
          <div class="password-side">
            <div class="ps-label">Password</div>
            <div class="ps-value-row"><span class="ps-value">${escapeHtml(displayPassword)}</span></div>
            <div class="ps-actions">
              <button class="ps-btn eye" type="button" onclick="togglePw('${escapeJs(entry.id)}')">${isVisible ? icon('eyeOff') + ' Hide' : icon('eye') + ' Show'}</button>
              <button class="ps-btn copy" type="button" onclick="copyText('${escapeJs(primaryAccount.password)}')">${icon('copy')} Copy</button>
            </div>
          </div>${extraAccountsHtml}
        </div>
      </div>

      <div class="card-foot">
        <div class="card-meta">
          <span><span class="strength-dot" style="background:${passwordStrength.color}"></span>${passwordStrength.label} password</span>${isReusedPassword ? `<button type="button" class="reuse-warning reuse-btn" data-reuse-password="${escapeHtml(primaryAccount.password)}" onclick="event.stopPropagation();showPasswordReuse(this.dataset.reusePassword)" title="Show accounts using this password">Reused password</button>` : ''}
          <span>•</span>
          <span>Updated ${date}</span>
        </div>
      </div>
    </article>`;
  }).join('');
  if (playEntrance) cardsEntrancePlayed = true;
}

function openEntryDetails(id) {
  if (!vaultUnlocked) return;
  const entry = entries.find(item => item.id === id);
  if (!entry) return;
  detailEntryId = id;
  byId('vaultMain').classList.add('hidden');
  byId('entryDetailTab').classList.remove('hidden');
  renderEntryDetails();
  window.scrollTo(0, 0);
}

function closeEntryDetails() {
  const wasOpen = Boolean(detailEntryId) || !byId('entryDetailTab').classList.contains('hidden');
  detailEntryId = null;
  byId('entryDetailTab').classList.add('hidden');
  byId('vaultMain').classList.remove('hidden');
  byId('detailContent').innerHTML = '';
  if (wasOpen) {
    render();
    window.scrollTo(0, 0);
  }
}

function renderEntryDetails() {
  const entry = entries.find(item => item.id === detailEntryId);
  if (!entry) {
    closeEntryDetails();
    return;
  }
  const accounts = entryAccounts(entry);
  const initial = (entry.site || '?').trim().charAt(0).toUpperCase();
  const reuseMap = passwordUsageMap();
  const passwordPanelsHtml = accounts.map((account, accountIndex) => {
    const accountVisible = accountIndex === 0 ? visiblePasswords.has(entry.id) : visiblePasswords.has(`${entry.id}#${accountIndex}`);
    const accountDisplay = accountVisible ? account.password : '•'.repeat(Math.min(account.password.length, 14));
    const accountStrength = strength(account.password);
    const accountReused = !!account.password && (reuseMap[account.password] || []).length > 1;
    const accountFieldsHtml = accountIndex === 0 ? '' : (account.fields || []).map((field, fieldIndex) => `<span class="detail-row" data-label-row data-entry-id="${escapeJs(entry.id)}" data-account-index="${accountIndex}" data-field-index="${fieldIndex}" title="Hold to rearrange label"><span class="detail-label">${escapeHtml(field.label)}</span><span class="detail-value">${escapeHtml(field.value)}</span><button class="copy-btn" type="button" onclick="event.stopPropagation();copyText('${escapeJs(field.value)}')" title="Copy">${icon('copy')} Copy</button><span class="detail-reorder"><span class="detail-drag-hint" aria-hidden="true" title="Hold to rearrange">↕</span><button class="detail-move" type="button" onclick="event.stopPropagation();moveAccountField('${escapeJs(entry.id)}', ${accountIndex}, ${fieldIndex}, -1)" title="Move label up" aria-label="Move ${escapeHtml(field.label)} up">↑</button><button class="detail-move" type="button" onclick="event.stopPropagation();moveAccountField('${escapeJs(entry.id)}', ${accountIndex}, ${fieldIndex}, 1)" title="Move label down" aria-label="Move ${escapeHtml(field.label)} down">↓</button></span></span>`).join('');
    const heading = accountIndex === 0
      ? (account.label ? `<span class="detail-name-hl">${escapeHtml(account.label)}</span> password` : 'Password')
      : `<span class="detail-name-hl">${escapeHtml(account.label || `Account ${accountIndex + 1}`)}</span>`;
    const toggle = accountIndex === 0
      ? `togglePw('${escapeJs(entry.id)}')`
      : `toggleAccountPw('${escapeJs(entry.id)}', ${accountIndex})`;
    return `<section class="detail-panel detail-password-panel"><h3>${heading} <span class="strength-dot" style="background:${accountStrength.color}"></span> ${accountStrength.label}</h3>${accountFieldsHtml}${accountIndex === 0 ? '' : '<div class="ps-label">Password</div>'}<div class="ps-value-row"><span class="ps-value">${escapeHtml(accountDisplay)}</span></div>${accountReused ? `<button type="button" class="reuse-warning reuse-btn reuse-under-password" data-reuse-password="${escapeHtml(account.password)}" onclick="showPasswordReuse(this.dataset.reusePassword)" title="Show accounts using this password">Reused password</button>` : ''}<div class="ps-actions"><button class="ps-btn eye" type="button" onclick="${toggle}">${accountVisible ? icon('eyeOff') + ' Hide' : icon('eye') + ' Show'}</button><button class="ps-btn copy" type="button" onclick="copyText('${escapeJs(account.password)}')">${icon('copy')} Copy</button></div></section>`;
  }).join('');
  const date = new Date(entry.updated).toLocaleDateString('en-GB', { day: 'numeric', month: 'short', year: 'numeric' });
  byId('detailTitle').textContent = entry.site;
  byId('detailEditBtn').disabled = false;
  byId('detailContent').innerHTML = `
    <div class="detail-hero">
      <div class="avatar">${escapeHtml(initial)}</div>
      <div><span class="detail-eyebrow">Saved password</span><h2>${escapeHtml(entry.site)}</h2><p>${escapeHtml(entry.url || 'No URL saved')}</p></div>
    </div>
    <div class="detail-section-grid">
      <section class="detail-panel"><h3>Account label</h3><p class="detail-panel-value ${entry.accountLabel ? '' : 'empty'}">${escapeHtml(entry.accountLabel || 'No account label saved')}</p></section>
      <section class="detail-panel"><h3>Website / URL</h3><p class="detail-panel-value ${entry.url ? '' : 'empty'}">${escapeHtml(entry.url || 'No URL saved')}</p></section>
    </div>
    <section class="detail-panel"><h3>Labels &amp; other details</h3><div class="details-list detail-full-fields">${entryFieldsHtml(entry, true, true)}</div></section>
    ${passwordPanelsHtml}
    <section class="detail-panel detail-notes-panel"><h3>Notes</h3><p class="detail-notes ${entry.notes ? '' : 'empty'}">${entry.notes ? escapeHtml(entry.notes).replace(/\n/g, '<br>') : 'No notes saved'}</p></section>
    <div class="detail-meta">Updated ${date}</div>`;
}

function handleAndroidBack() {
  if (document.querySelector('[data-custom-select].open')) {
    if (typeof closeCustomSelects === 'function') closeCustomSelects();
    return true;
  }
  if (!byId('deleteModal').classList.contains('hidden')) {
    closeDeleteConfirmation();
    return true;
  }
  if (!byId('modalOverlay').classList.contains('hidden')) {
    closeModal();
    return true;
  }
  if (!byId('reuseModal').classList.contains('hidden')) {
    closeReuseModal();
    return true;
  }
  if (!byId('fingerprintModal').classList.contains('hidden')) {
    byId('fingerprintModal').classList.add('hidden');
    return true;
  }
  if (!byId('generatorTab').classList.contains('hidden') && typeof closeGeneratorTab === 'function') {
    closeGeneratorTab();
    return true;
  }
  if (typeof closeSidebar === 'function' && !byId('sidebar').classList.contains('hidden')) {
    closeSidebar();
    return true;
  }
  if (selectedEntryIds.size) {
    clearSelection(true);
    return true;
  }
  if (detailEntryId) {
    closeEntryDetails();
    return true;
  }
  if (!byId('lockScreen').classList.contains('hidden') && (authMode === 'setup' || authMode === 'unlock')) {
    backFromLock();
    return true;
  }
  if (vaultUnlocked) {
    lockVault();
    return true;
  }
  return false;
}

function escapeHtml(value) {
  return String(value || '').replace(/[&<>"']/g, character => ({
    '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;'
  }[character]));
}

function escapeJs(value) {
  return String(value || '')
    .replace(/&/g, '&amp;')
    .replace(/"/g, '&quot;')
    .replace(/\\/g, '\\\\')
    .replace(/'/g, "\\'")
    .replace(/\n/g, ' ');
}

// Vector icons stay consistent across Android and iPhone.
function icon(name) {
  const icons = {
    eye: `<svg class="icon" width="20" height="20" viewBox="0 0 24 24" aria-hidden="true" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path fill="none" d="M2 12s3.5-7 10-7 10 7 10 7-3.5 7-10 7-10-7-10-7Z" stroke="currentColor"/><circle fill="none" cx="12" cy="12" r="3" stroke="currentColor"/></svg>`,
    eyeOff: `<svg class="icon" width="20" height="20" viewBox="0 0 24 24" aria-hidden="true" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path fill="none" d="M3 3l18 18" stroke="currentColor"/><path fill="none" d="M10.6 5.1A10.9 10.9 0 0 1 12 5c6.5 0 10 7 10 7a17.6 17.6 0 0 1-3.3 4.1M6.6 6.6A17.5 17.5 0 0 0 2 12s3.5 7 10 7a10.8 10.8 0 0 0 4.2-.8" stroke="currentColor"/><path fill="none" d="M9.9 9.9a3 3 0 0 0 4.2 4.2" stroke="currentColor"/></svg>`,
    copy: `<svg class="icon" width="20" height="20" viewBox="0 0 24 24" aria-hidden="true" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><rect fill="none" x="9" y="9" width="11" height="11" rx="2" stroke="currentColor"/><path fill="none" d="M5 15H4a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2h9a2 2 0 0 1 2 2v1" stroke="currentColor"/></svg>`,
    edit: `<svg class="icon" width="20" height="20" viewBox="0 0 24 24" aria-hidden="true" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path fill="none" d="M12 20h9" stroke="currentColor"/><path fill="none" d="M16.5 3.5a2.1 2.1 0 0 1 3 3L7 19l-4 1 1-4 12.5-12.5Z" stroke="currentColor"/></svg>`,
    trash: `<svg class="icon" width="20" height="20" viewBox="0 0 24 24" aria-hidden="true" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path fill="none" d="M3 6h18" stroke="currentColor"/><path fill="none" d="M8 6V4a1 1 0 0 1 1-1h6a1 1 0 0 1 1 1v2" stroke="currentColor"/><path fill="none" d="M19 6l-1 14a2 2 0 0 1-2 2H8a2 2 0 0 1-2-2L5 6" stroke="currentColor"/></svg>`,
    close: `<svg class="icon" width="20" height="20" viewBox="0 0 24 24" aria-hidden="true" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path fill="none" d="M18 6 6 18M6 6l12 12" stroke="currentColor"/></svg>`
  };
  return icons[name] || '';
}

// ACTIONS
function maskedPassword(password) {
  return '•'.repeat(Math.min(String(password || '').length, 14));
}

function updatePasswordPanel(panel, password, isVisible) {
  if (!panel) return false;
  const valueEl = panel.querySelector('.ps-value');
  const eyeBtn = panel.querySelector('.ps-btn.eye');
  if (!valueEl || !eyeBtn) return false;
  valueEl.textContent = isVisible ? password : maskedPassword(password);
  eyeBtn.innerHTML = isVisible ? icon('eyeOff') + ' Hide' : icon('eye') + ' Show';
  return true;
}

// Show/hide flips only the affected password panel(s) in place. A full
// render() here used to rebuild every card, replaying the entrance
// animation and blanking the screen for a second on every tap.
function refreshPasswordVisibilityUI(entryId, accountIndex) {
  const entry = entries.find(item => item.id === entryId);
  if (!entry) return false;
  const account = entryAccounts(entry)[accountIndex];
  if (!account) return false;
  const isVisible = accountIndex === 0
    ? visiblePasswords.has(entryId)
    : visiblePasswords.has(`${entryId}#${accountIndex}`);
  let updated = false;
  const card = cardElementById(entryId);
  if (card) {
    let panel = null;
    if (accountIndex === 0) {
      panel = card.querySelector('.password-stack > .password-side');
    } else {
      const extra = card.querySelectorAll('.ps-account')[accountIndex - 1];
      if (extra) panel = extra.querySelector('.password-side');
    }
    if (panel) updated = updatePasswordPanel(panel, account.password, isVisible) || updated;
  }
  if (detailEntryId === entryId) {
    const panel = document.querySelectorAll('#detailContent .detail-password-panel')[accountIndex];
    if (panel) updated = updatePasswordPanel(panel, account.password, isVisible) || updated;
  }
  return updated;
}

function togglePw(id) {
  if (visiblePasswords.has(id)) visiblePasswords.delete(id);
  else visiblePasswords.add(id);
  if (!refreshPasswordVisibilityUI(id, 0)) {
    render();
    if (detailEntryId === id) renderEntryDetails();
  }
}

function toggleAccountPw(entryId, index) {
  const key = `${entryId}#${index}`;
  if (visiblePasswords.has(key)) visiblePasswords.delete(key);
  else visiblePasswords.add(key);
  if (!refreshPasswordVisibilityUI(entryId, index)) {
    render();
    if (detailEntryId === entryId) renderEntryDetails();
  }
}

function copyText(text) {
  if (!navigator.clipboard) {
    showToast('Copy is unavailable in this browser');
    return;
  }
  navigator.clipboard.writeText(text)
    .then(() => showToast('Copied to clipboard'))
    .catch(() => showToast('Could not copy'));
}

var toastSwipe = null;

function resetToastTransform(toast) {
  toast.style.transform = '';
  toast.style.transition = '';
  toast.style.animation = '';
  toast.style.opacity = '';
}

function dismissToast() {
  const toast = byId('toast');
  clearTimeout(toast._hideTimer);
  toast.classList.add('hidden');
  resetToastTransform(toast);
}

// System messages (the bottom pop-ups) can be cleared by swiping them
// away in any direction. A short swipe springs back; about 55px or
// more in any direction dismisses it. Taps on the Undo button inside
// a pop-up still work as buttons.
function setupToastSwipeDismiss() {
  const toast = byId('toast');
  if (!toast || toast._swipeReady) return;
  toast._swipeReady = true;
  toast.addEventListener('pointerdown', event => {
    if (toast.classList.contains('hidden')) return;
    if (event.target.closest && event.target.closest('button')) return;
    toastSwipe = { id: event.pointerId, startX: event.clientX, startY: event.clientY, dx: 0, dy: 0, moved: false };
    toast.style.animation = 'none';
    toast.style.transition = 'none';
    try { toast.setPointerCapture(event.pointerId); } catch (e) {}
  });
  toast.addEventListener('pointermove', event => {
    if (!toastSwipe || event.pointerId !== toastSwipe.id) return;
    const dx = event.clientX - toastSwipe.startX;
    const dy = event.clientY - toastSwipe.startY;
    toastSwipe.dx = dx;
    toastSwipe.dy = dy;
    if (Math.hypot(dx, dy) > 8) toastSwipe.moved = true;
    if (toastSwipe.moved) {
      toast.style.transform = `translate(calc(-50% + ${dx}px), ${dy}px)`;
      toast.style.opacity = String(Math.max(0, 1 - Math.hypot(dx, dy) / 260));
    }
  });
  const endSwipe = event => {
    if (!toastSwipe || event.pointerId !== toastSwipe.id) return;
    const dx = toastSwipe.dx;
    const dy = toastSwipe.dy;
    const moved = toastSwipe.moved;
    toastSwipe = null;
    if (moved && Math.hypot(dx, dy) >= 55) {
      dismissToast();
      return;
    }
    toast.style.transition = 'transform .22s ease, opacity .22s ease';
    toast.style.transform = 'translate(-50%, 0)';
    toast.style.opacity = '';
    setTimeout(() => {
      if (!toastSwipe && toast.classList.contains('hidden') === false) {
        resetToastTransform(toast);
      }
    }, 240);
  };
  toast.addEventListener('pointerup', endSwipe);
  toast.addEventListener('pointercancel', endSwipe);
}

function showToast(message) {
  const toast = byId('toast');
  toastSwipe = null;
  resetToastTransform(toast);
  toast.textContent = message;
  toast.classList.remove('hidden');
  clearTimeout(toast._hideTimer);
  toast._hideTimer = setTimeout(dismissToast, 1800);
}

function showUndoToast(message, onUndo) {
  const toast = byId('toast');
  toastSwipe = null;
  resetToastTransform(toast);
  toast.textContent = '';
  const label = document.createElement('span');
  label.textContent = message;
  const button = document.createElement('button');
  button.type = 'button';
  button.className = 'toast-undo-btn';
  button.textContent = 'Undo';
  button.addEventListener('click', () => {
    toast.classList.add('hidden');
    clearTimeout(toast._hideTimer);
    onUndo();
  });
  toast.appendChild(label);
  toast.appendChild(button);
  toast.classList.remove('hidden');
  clearTimeout(toast._hideTimer);
  toast._hideTimer = setTimeout(dismissToast, 6000);
}

setupToastSwipeDismiss();

async function reorderEntries(sourceId, targetId, after) {
  if (entryReorderBusy || sourceId === targetId) return;
  const source = entries.find(item => item.id === sourceId);
  const target = entries.find(item => item.id === targetId);
  if (!source || !target) return;
  const previousEntries = entries;
  const nextEntries = entries.filter(item => item.id !== sourceId);
  const targetIndex = nextEntries.findIndex(item => item.id === targetId);
  if (targetIndex < 0) return;
  nextEntries.splice(targetIndex + (after ? 1 : 0), 0, source);
  entries = nextEntries;
  entryReorderBusy = true;
  try {
    await save();
    render();
    showToast('Password order updated');
  } catch (error) {
    entries = previousEntries;
    render();
    showToast('Could not reorder passwords. Please try again.');
  } finally {
    entryReorderBusy = false;
  }
}

// Smooth swap animation for arrow-button rearranging: the two items
// slide past each other, then settle into their new places (FLIP).
function playSwapAnimation(elA, elB, dyA, dyB) {
  if (!elA || !elB || elA === elB || (!dyA && !dyB)) return;
  [elA, elB].forEach((el, i) => {
    el.style.transition = 'none';
    el.style.animation = 'none';
    el.style.transform = `translateY(${i === 0 ? dyA : dyB}px)`;
    el.style.position = 'relative';
    el.style.zIndex = '2';
  });
  requestAnimationFrame(() => requestAnimationFrame(() => {
    [elA, elB].forEach(el => {
      el.style.transition = 'transform .3s cubic-bezier(.2,.85,.25,1)';
      el.style.transform = '';
    });
    setTimeout(() => [elA, elB].forEach(el => {
      el.style.transition = '';
      el.style.transform = '';
      el.style.zIndex = '';
      el.style.position = '';
    }), 330);
  }));
}

function animateDomSwap(elA, elB, mutate) {
  if (!elA || !elB || elA === elB) { mutate(); return; }
  const topA = elA.getBoundingClientRect().top;
  const topB = elB.getBoundingClientRect().top;
  if (topA === topB) { mutate(); return; }
  const dyA = topB - topA;
  const dyB = topA - topB;
  [elA, elB].forEach((el, i) => {
    el.style.transition = 'none';
    el.style.animation = 'none';
    el.style.transform = `translateY(${i === 0 ? dyA : dyB}px)`;
    el.style.position = 'relative';
    el.style.zIndex = '2';
  });
  mutate();
  requestAnimationFrame(() => requestAnimationFrame(() => {
    [elA, elB].forEach(el => {
      el.style.transition = 'transform .3s cubic-bezier(.2,.85,.25,1)';
      el.style.transform = '';
    });
    setTimeout(() => [elA, elB].forEach(el => {
      el.style.transition = '';
      el.style.transform = '';
      el.style.zIndex = '';
      el.style.position = '';
    }), 330);
  }));
}

function cardElementById(id) {
  return [...byId('list').querySelectorAll('.card')].find(el => el.dataset.entryId === id) || null;
}

function moveEntry(id, direction) {
  const visible = getVisibleEntries();
  const index = visible.findIndex(item => item.id === id);
  if (index < 0) return;
  const target = visible[index + direction];
  if (!target) return;
  const currentEl = cardElementById(id);
  const targetEl = cardElementById(target.id);
  const currentTop = currentEl ? currentEl.getBoundingClientRect().top : 0;
  const targetTop = targetEl ? targetEl.getBoundingClientRect().top : 0;
  return Promise.resolve(reorderEntries(id, target.id, direction > 0)).then(() => {
    playSwapAnimation(cardElementById(id), cardElementById(target.id), currentTop - targetTop, targetTop - currentTop);
  });
}

async function reorderEntryFieldTo(id, fromIndex, toIndex) {
  if (entryFieldReorderBusy) return;
  const entry = entries.find(item => item.id === id);
  if (!entry || fromIndex === toIndex) return;
  if (fromIndex < 0 || fromIndex >= entry.fields.length) return;
  toIndex = Math.max(0, Math.min(toIndex, entry.fields.length - 1));
  const previousEntries = entries;
  const fields = [...entry.fields];
  const [moved] = fields.splice(fromIndex, 1);
  fields.splice(toIndex, 0, moved);
  if (fields.every((field, i) => field === entry.fields[i])) return;
  entries = entries.map(item => item.id === id ? { ...item, fields } : item);
  entryFieldReorderBusy = true;
  try {
    await save();
    render();
    if (detailEntryId === id) renderEntryDetails();
    showToast('Label order updated');
  } catch (error) {
    entries = previousEntries;
    render();
    if (detailEntryId === id) renderEntryDetails();
    showToast('Could not reorder labels. Please try again.');
  } finally {
    entryFieldReorderBusy = false;
  }
}

async function moveEntryField(id, index, direction) {
  if (entryFieldReorderBusy) return;
  const entry = entries.find(item => item.id === id);
  const targetIndex = index + direction;
  if (!entry || targetIndex < 0 || targetIndex >= entry.fields.length) return;
  const flipRows = detailEntryId === id ? [...document.querySelectorAll('#detailContent [data-label-row]')] : [];
  const flipTops = flipRows.map(row => row.getBoundingClientRect().top);
  const previousEntries = entries;
  const fields = [...entry.fields];
  [fields[index], fields[targetIndex]] = [fields[targetIndex], fields[index]];
  entries = entries.map(item => item.id === id ? { ...item, fields } : item);
  entryFieldReorderBusy = true;
  try {
    await save();
    render();
    if (detailEntryId === id) renderEntryDetails();
    if (flipRows.length) {
      const newRows = [...document.querySelectorAll('#detailContent [data-label-row]')];
      playSwapAnimation(newRows[targetIndex], newRows[index], flipTops[index] - flipTops[targetIndex], flipTops[targetIndex] - flipTops[index]);
    }
    showToast('Label order updated');
  } catch (error) {
    entries = previousEntries;
    render();
    if (detailEntryId === id) renderEntryDetails();
    showToast('Could not reorder labels. Please try again.');
  } finally {
    entryFieldReorderBusy = false;
  }
}

async function reorderAccountFieldTo(id, accountIndex, fromIndex, toIndex) {
  if (entryFieldReorderBusy) return;
  const entry = entries.find(item => item.id === id);
  if (!entry || !Array.isArray(entry.accounts)) return;
  const account = entry.accounts[accountIndex];
  if (!account || !Array.isArray(account.fields)) return;
  if (fromIndex === toIndex || fromIndex < 0 || fromIndex >= account.fields.length) return;
  toIndex = Math.max(0, Math.min(toIndex, account.fields.length - 1));
  const previousEntries = entries;
  const fields = [...account.fields];
  const [moved] = fields.splice(fromIndex, 1);
  fields.splice(toIndex, 0, moved);
  if (fields.every((field, i) => field === account.fields[i])) return;
  entries = entries.map(item => item.id === id ? { ...item, accounts: item.accounts.map((a, i) => i === accountIndex ? { ...a, fields } : a) } : item);
  entryFieldReorderBusy = true;
  try {
    await save();
    render();
    if (detailEntryId === id) renderEntryDetails();
    showToast('Label order updated');
  } catch (error) {
    entries = previousEntries;
    render();
    if (detailEntryId === id) renderEntryDetails();
    showToast('Could not reorder labels. Please try again.');
  } finally {
    entryFieldReorderBusy = false;
  }
}

async function moveAccountField(id, accountIndex, index, direction) {
  if (entryFieldReorderBusy) return;
  const entry = entries.find(item => item.id === id);
  if (!entry || !Array.isArray(entry.accounts)) return;
  const account = entry.accounts[accountIndex];
  if (!account || !Array.isArray(account.fields)) return;
  const targetIndex = index + direction;
  if (targetIndex < 0 || targetIndex >= account.fields.length) return;
  const rowSelector = `[data-account-index="${accountIndex}"]`;
  const flipRows = detailEntryId === id ? [...document.querySelectorAll(`#detailContent [data-label-row]${rowSelector}`)] : [];
  const flipTops = flipRows.map(row => row.getBoundingClientRect().top);
  const previousEntries = entries;
  const fields = [...account.fields];
  [fields[index], fields[targetIndex]] = [fields[targetIndex], fields[index]];
  entries = entries.map(item => item.id === id ? { ...item, accounts: item.accounts.map((a, i) => i === accountIndex ? { ...a, fields } : a) } : item);
  entryFieldReorderBusy = true;
  try {
    await save();
    render();
    if (detailEntryId === id) renderEntryDetails();
    if (flipRows.length) {
      const newRows = [...document.querySelectorAll(`#detailContent [data-label-row]${rowSelector}`)];
      playSwapAnimation(newRows[targetIndex], newRows[index], flipTops[index] - flipTops[targetIndex], flipTops[targetIndex] - flipTops[index]);
    }
    showToast('Label order updated');
  } catch (error) {
    entries = previousEntries;
    render();
    if (detailEntryId === id) renderEntryDetails();
    showToast('Could not reorder labels. Please try again.');
  } finally {
    entryFieldReorderBusy = false;
  }
}

// MULTI-SELECT: the circle-check button on each card toggles its
// selection; the bottom bar (shown while anything is selected) deletes
// the picks together or combines them into one card as first, second,
// ... accounts (notes merged into one).
function clearSelection(skipRender) {
  selectedEntryIds.clear();
  syncSelectionUI();
  if (skipRender) {
    document.querySelectorAll('#list .card.selected').forEach(card => card.classList.remove('selected'));
    document.querySelectorAll('#list .select-badge.checked').forEach(badge => badge.classList.remove('checked'));
  } else {
    render();
  }
}

function syncSelectionUI() {
  const hasSelection = selectedEntryIds.size > 0;
  const bar = byId('selectionBar');
  if (bar) bar.classList.toggle('hidden', !hasSelection);
  document.body.classList.toggle('selecting', hasSelection);
  const count = byId('selectionCount');
  if (count) count.textContent = `${selectedEntryIds.size} selected`;
  const combineBtn = byId('combineSelectedBtn');
  if (combineBtn) combineBtn.disabled = selectedEntryIds.size < 2;
  const deleteBtn = byId('deleteSelectedBtn');
  if (deleteBtn) deleteBtn.disabled = selectedEntryIds.size < 1;
}

function toggleEntrySelection(id) {
  if (!id) return;
  if (selectedEntryIds.has(id)) selectedEntryIds.delete(id);
  else selectedEntryIds.add(id);
  const card = cardElementById(id);
  if (card) {
    const isSelected = selectedEntryIds.has(id);
    card.classList.toggle('selected', isSelected);
    const badge = card.querySelector('.select-badge');
    if (badge) badge.classList.toggle('checked', isSelected);
  } else {
    render();
  }
  syncSelectionUI();
}

function openBulkDeleteConfirmation() {
  if (!selectedEntryIds.size || !vaultUnlocked) return;
  pendingDeleteIds = [...selectedEntryIds];
  deleteEntryId = null;
  byId('deleteEntryName').textContent = `${pendingDeleteIds.length} password cards`;
  byId('deleteModal').classList.remove('hidden');
  setTimeout(() => {
    if (!byId('deleteModal').classList.contains('hidden')) byId('deleteCancelBtn').focus();
  }, 50);
}

async function combineSelectedEntries() {
  if (!vaultUnlocked) return;
  const chosen = entries.filter(entry => selectedEntryIds.has(entry.id));
  if (chosen.length < 2) {
    showToast('Select at least 2 cards to combine');
    return;
  }
  const mergedAccounts = chosen
    .flatMap(entry => entryAccounts(entry))
    .filter(account => account.password)
    .map(account => ({
      label: account.label || '',
      password: account.password,
      fields: (account.fields || [])
        .filter(field => field && field.value)
        .map(field => ({ label: field.label || 'Field', value: field.value }))
    }));
  if (mergedAccounts.length > 50) {
    showToast('Too many accounts to combine (max 50 in one card)');
    return;
  }
  if (!mergedAccounts.length) return;
  const noted = chosen.filter(entry => (entry.notes || '').trim());
  const mergedNotes = noted
    .map(entry => noted.length > 1 ? `${entry.site}:\n${entry.notes.trim()}` : entry.notes.trim())
    .join('\n\n');
  const first = chosen[0];
  const merged = {
    ...first,
    password: mergedAccounts[0].password,
    accountLabel: mergedAccounts[0].label,
    fields: mergedAccounts[0].fields,
    accounts: mergedAccounts,
    notes: mergedNotes,
    updated: Date.now()
  };
  const chosenIds = new Set(chosen.map(entry => entry.id));
  const previousEntries = entries;
  entries = entries
    .map(entry => entry.id === first.id ? merged : entry)
    .filter(entry => entry.id === first.id || !chosenIds.has(entry.id));
  try {
    await save();
  } catch (error) {
    entries = previousEntries;
    showToast('Could not combine. Please try again.');
    return;
  }
  clearSelection();
  showToast(`Combined ${chosen.length} cards into one`);
}

function deleteEntry(id) {
  const entry = entries.find(item => item.id === id);
  if (!entry || !vaultUnlocked) return;
  deleteEntryId = id;
  pendingDeleteIds = null;
  byId('deleteEntryName').textContent = entry.site;
  byId('deleteModal').classList.remove('hidden');
  setTimeout(() => {
    if (!byId('deleteModal').classList.contains('hidden')) byId('deleteCancelBtn').focus();
  }, 50);
}

function closeDeleteConfirmation() {
  if (deleteBusy) return;
  deleteEntryId = null;
  pendingDeleteIds = null;
  byId('deleteModal').classList.add('hidden');
}

function resetDeleteConfirmation() {
  deleteEntryId = null;
  pendingDeleteIds = null;
  deleteBusy = false;
  byId('deleteModal').classList.add('hidden');
  byId('deleteConfirmBtn').disabled = false;
  byId('deleteCancelBtn').disabled = false;
}

async function confirmDeleteEntry() {
  if (deleteBusy) return;
  const bulkIds = pendingDeleteIds;
  const id = deleteEntryId;
  if (!bulkIds && !id) return;
  if (!bulkIds && !entries.some(item => item.id === id)) {
    closeDeleteConfirmation();
    return;
  }

  const deletedItems = entries
    .map((entry, index) => ({ entry, index }))
    .filter(({ entry }) => bulkIds ? bulkIds.includes(entry.id) : entry.id === id);
  const previousEntries = entries;
  const previousVisiblePasswords = new Set(visiblePasswords);
  const confirmButton = byId('deleteConfirmBtn');
  const cancelButton = byId('deleteCancelBtn');
  deleteBusy = true;
  confirmButton.disabled = true;
  cancelButton.disabled = true;
  if (bulkIds) {
    entries = entries.filter(item => !bulkIds.includes(item.id));
    bulkIds.forEach(bulkId => visiblePasswords.delete(bulkId));
  } else {
    entries = entries.filter(item => item.id !== id);
    visiblePasswords.delete(id);
  }
  try {
    await save();
    if (bulkIds) clearSelection();
    else {
      render();
      if (detailEntryId) renderEntryDetails();
    }
    deleteBusy = false;
    closeDeleteConfirmation();
    showUndoToast(bulkIds ? `Deleted ${bulkIds.length} cards` : 'Deleted', async () => {
      const entriesBeforeRestore = [...entries];
      deletedItems.forEach(({ entry, index }) => {
        if (!entries.some(item => item.id === entry.id)) {
          entries.splice(Math.min(index, entries.length), 0, entry);
        }
      });
      try {
        await save();
        render();
        if (detailEntryId) renderEntryDetails();
        showToast('Restored');
      } catch (error) {
        entries = entriesBeforeRestore;
        render();
        if (detailEntryId) renderEntryDetails();
        showToast('Could not restore. Please try again.');
      }
    });
  } catch (error) {
    entries = previousEntries;
    visiblePasswords = previousVisiblePasswords;
    showToast('Could not delete. Please try again.');
  } finally {
    deleteBusy = false;
    confirmButton.disabled = false;
    cancelButton.disabled = false;
  }
}

// MODAL
function openAdd() {
  openAddForm();
}

function openAddForm() {
  if (!vaultUnlocked) return;
  if (detailEntryId) closeEntryDetails();
  editingId = null;
  byId('modalTitle').textContent = 'New Password';
  byId('saveBtn').textContent = 'Save Password';
  byId('fSite').value = '';
  byId('fAccountLabel').value = '';
  byId('fUrl').value = '';
  byId('fPassword').value = '';
  byId('fNotes').value = '';
  byId('fieldsList').innerHTML = '';
  byId('accountsList').innerHTML = '';
  addFieldRow('Email', '');
  addFieldRow('Username', '');
  updateStrength();
  byId('modalOverlay').classList.remove('hidden');
  document.body.classList.add('editing-active');
  setTimeout(() => byId('fSite').focus(), 50);
}

function openEdit(id) {
  if (!vaultUnlocked) return;
  const entry = entries.find(item => item.id === id);
  if (!entry) return;
  editingId = id;
  byId('modalTitle').textContent = 'Edit Password';
  byId('saveBtn').textContent = 'Save Changes';
  byId('fSite').value = entry.site;
  byId('fAccountLabel').value = entry.accountLabel || '';
  byId('fUrl').value = entry.url;
  byId('fPassword').value = entry.password;
  byId('fNotes').value = entry.notes;
  byId('fieldsList').innerHTML = '';
  (entry.fields.length ? entry.fields : [{ label: 'Email', value: '' }]).forEach(field => addFieldRow(field.label, field.value));
  byId('accountsList').innerHTML = '';
  entryAccounts(entry).slice(1).forEach(account => addAccountRow(account.label, account.password, account.fields));
  updateStrength();
  byId('modalOverlay').classList.remove('hidden');
  document.body.classList.add('editing-active');
}

function closeModal() {
  byId('modalOverlay').classList.add('hidden');
  document.body.classList.remove('editing-active');
}

function moveFieldRow(button, direction) {
  const row = button.closest('.field-row');
  if (!row) return;
  const sibling = direction < 0 ? row.previousElementSibling : row.nextElementSibling;
  if (!sibling) return;
  animateDomSwap(row, sibling, () => {
    if (direction < 0) row.parentElement.insertBefore(row, sibling);
    else row.parentElement.insertBefore(sibling, row);
  });
}

function addFieldRow(label = '', value = '') {
  const row = document.createElement('div');
  row.className = 'field-row';
  row.innerHTML = `
    <input class="input field-label-input" placeholder="Label" value="${escapeHtml(label)}">
    <input class="input field-value-input" placeholder="Value" value="${escapeHtml(value)}">
    <div class="field-row-actions">
      <button class="field-move" type="button" data-field-move="-1" onclick="moveFieldRow(this, -1)" title="Move field up" aria-label="Move field up">↑</button>
      <button class="field-move" type="button" data-field-move="1" onclick="moveFieldRow(this, 1)" title="Move field down" aria-label="Move field down">↓</button>
      <button class="remove-field" type="button" onclick="this.closest('.field-row').remove()" title="Remove" aria-label="Remove field">${icon('close')}</button>
    </div>`;
  byId('fieldsList').appendChild(row);
}

function addAccountFieldRow(list, label = '', value = '') {
  const row = document.createElement('div');
  row.className = 'account-field-row';
  row.innerHTML = `
    <input class="input account-field-label-input" placeholder="Label" value="${escapeHtml(label)}" autocomplete="off">
    <input class="input account-field-value-input" placeholder="Value" value="${escapeHtml(value)}" autocomplete="off">
    <button class="remove-field account-field-remove" type="button" onclick="this.closest('.account-field-row').remove()" title="Remove label" aria-label="Remove label">${icon('close')}</button>`;
  list.appendChild(row);
}

function addAccountField(button, label = '', value = '') {
  const accountRow = button.closest('.account-row');
  const list = accountRow && accountRow.querySelector('.account-fields-list');
  if (list) addAccountFieldRow(list, label, value);
}

function addAccountRow(label = '', password = '', fields = null) {
  const fieldsToShow = Array.isArray(fields) && fields.length
    ? fields
    : [{ label: 'Email', value: '' }, { label: 'Username', value: '' }];
  const firstFieldValue = (fieldsToShow[0] && fieldsToShow[0].value) || '';
  const nameValue = label && label !== firstFieldValue ? label : '';
  const row = document.createElement('div');
  row.className = 'account-row';
  row.dataset.accountLabel = label || '';
  row.innerHTML = `
    <div class="account-row-head">
      <input class="input account-name-input" placeholder="Account name (optional)" value="${escapeHtml(nameValue)}" autocomplete="off">
      <button class="remove-field account-remove" type="button" onclick="this.closest('.account-row').remove()" title="Remove account" aria-label="Remove account">${icon('close')}</button>
    </div>
    <div class="account-fields-list"></div>
    <button class="add-account-label-btn" type="button" onclick="addAccountField(this)">+ Add label</button>
    <label class="field-label account-password-label">Password</label>
    <div class="password-box account-password-box">
      <input type="password" class="password-input account-password-input" placeholder="Password for this account" value="${escapeHtml(password)}" autocomplete="off">
      <button type="button" class="eye-btn" onclick="toggleAccountPasswordVisibility(this)" title="Show / hide" aria-label="Show or hide account password">${icon('eye')}</button>
    </div>`;
  byId('accountsList').appendChild(row);
  const list = row.querySelector('.account-fields-list');
  fieldsToShow.forEach(field => addAccountFieldRow(list, field.label || '', field.value || ''));
}

function toggleAccountPasswordVisibility(button) {
  const box = button.closest('.account-password-box');
  const input = box && box.querySelector('.account-password-input');
  if (!input) return;
  input.type = input.type === 'password' ? 'text' : 'password';
  button.innerHTML = icon(input.type === 'password' ? 'eye' : 'eyeOff');
}

async function saveEntry() {
  if (!vaultUnlocked) return;
  const site = byId('fSite').value.trim();
  const password = byId('fPassword').value;
  if (!site) {
    alert('Please enter the website / app name.');
    return;
  }
  if (!password) {
    alert('Please enter a password.');
    return;
  }

  const fields = [...document.querySelectorAll('.field-row')].map(row => {
    const label = row.querySelector('.field-label-input').value.trim();
    const value = row.querySelector('.field-value-input').value.trim();
    return { label: label || 'Field', value };
  }).filter(field => field.value);
  const accountLabel = byId('fAccountLabel').value.trim();
  const accounts = [
    { label: accountLabel, password },
    ...[...document.querySelectorAll('.account-row')].map(row => {
      const accountFields = [...row.querySelectorAll('.account-field-row')].map(fieldRow => ({
        label: fieldRow.querySelector('.account-field-label-input').value.trim() || 'Field',
        value: fieldRow.querySelector('.account-field-value-input').value.trim()
      })).filter(field => field.value);
      return {
        label: row.querySelector('.account-name-input').value.trim() || (accountFields[0] && accountFields[0].value) || row.dataset.accountLabel || '',
        password: row.querySelector('.account-password-input').value,
        fields: accountFields
      };
    }).filter(account => account.password)
  ];
  const data = {
    site,
    accountLabel,
    url: byId('fUrl').value.trim(),
    password,
    accounts,
    fields,
    notes: byId('fNotes').value.trim(),
    updated: Date.now()
  };
  const previousEntries = entries;
  const savedEditId = editingId;

  if (savedEditId) entries = entries.map(entry => entry.id === savedEditId ? { ...entry, ...data } : entry);
  else entries.unshift({ id: Date.now().toString(), ...data });

  try {
    await save();
    closeModal();
    render();
    if (detailEntryId) renderEntryDetails();
    showToast(savedEditId ? 'Password updated' : 'Password saved');
    editingId = null;
  } catch (error) {
    entries = previousEntries;
    showToast('Could not save. Please try again.');
  }
}

function generatePassword() {
  const upper = 'ABCDEFGHJKLMNPQRSTUVWXYZ';
  const lower = 'abcdefghijkmnpqrstuvwxyz';
  const digits = '23456789';
  const symbols = '!@#$%&*';
  const sets = [upper, lower, digits, symbols];
  const pool = sets.join('');
  const randomInt = max => {
    if (window.crypto && window.crypto.getRandomValues) {
      const limit = Math.floor(0x100000000 / max) * max;
      const values = new Uint32Array(1);
      let value;
      do { window.crypto.getRandomValues(values); value = values[0]; } while (value >= limit);
      return value % max;
    }
    return Math.floor(Math.random() * max);
  };
  const pick = chars => chars.charAt(randomInt(chars.length));
  const build = () => {
    const chars = sets.map(pick); // guarantee one of each class
    while (chars.length < 16) chars.push(pick(pool));
    for (let i = chars.length - 1; i > 0; i--) {
      const j = randomInt(i + 1);
      const tmp = chars[i]; chars[i] = chars[j]; chars[j] = tmp;
    }
    return chars.join('');
  };
  let password = build();
  let guard = 0;
  while (password === byId('fPassword').value && guard++ < 5) password = build();
  byId('fPassword').value = password;
  updateStrength();
  showToast('Strong password generated');
}

function updateStrength() {
  const password = byId('fPassword').value;
  const passwordStrength = strength(password);
  const fill = byId('strengthFill');
  fill.style.width = passwordStrength.pct + '%';
  fill.style.background = passwordStrength.color;
  const text = byId('strengthText');
  text.textContent = password ? passwordStrength.label : '—';
  text.style.color = passwordStrength.color;
}

// EVENTS
byId('addBtnTop').addEventListener('click', openAdd);

byId('list').addEventListener('click', event => {
  const button = event.target.closest('[data-move-entry]');
  if (!button) return;
  const card = button.closest('.card');
  if (!card) return;
  event.preventDefault();
  event.stopPropagation();
  moveEntry(card.dataset.entryId, Number(button.dataset.moveEntry));
});

// ---- Hold-to-drag reorder (cards + labels) ----
// Press and hold the card handle or a label row, the item lifts as a smaller
// floating preview under the finger, a gap shows the landing spot, and the
// list auto-scrolls near the top/bottom edge. Release to drop.
const HOLD_DRAG_DELAY = 350;
const EDGE_SCROLL_MAX = 16; // px per frame at the very edge

let holdDrag = null;

function visibleCardSiblings(excludeCard) {
  return [...byId('list').querySelectorAll('.card')].filter(card => card !== excludeCard);
}

function holdDragIndexFromY(clientY, siblings) {
  for (let i = 0; i < siblings.length; i++) {
    const bounds = siblings[i].getBoundingClientRect();
    if (clientY < bounds.top + bounds.height / 2) return i;
  }
  return siblings.length;
}

function holdDragScrollStep(state) {
  // Edge scrolling starts gently as soon as the finger enters the top/bottom
  // third of the screen and speeds up the closer it gets to the edge.
  const viewportHeight = window.innerHeight || 600;
  const zone = Math.max(96, Math.round(viewportHeight * 0.32));
  const y = state.lastclientY;
  const speedFor = penetration => EDGE_SCROLL_MAX * Math.pow(Math.min(Math.max(penetration, 0), 1), 1.6);
  let scrollDelta = 0;
  if (y < zone) scrollDelta = -speedFor((zone - y) / zone);
  else if (y > viewportHeight - zone) scrollDelta = speedFor((y - (viewportHeight - zone)) / zone);
  if (Math.abs(scrollDelta) < 0.15) return;
  if (scrollDelta) {
    if ((state.kind === 'label' || state.kind === 'formlabel') && state.source) {
      const scroller = state.kind === 'formlabel'
        ? (state.source.closest('.modal') || state.source.parentElement)
        : (state.source.closest('.detail-content, .entry-detail-tab') || state.source.parentElement);
      let scrolled = false;
      if (scroller && scroller.scrollHeight > scroller.clientHeight) { scroller.scrollTop += scrollDelta; scrolled = true; }
      if (!scrolled) window.scrollBy(0, scrollDelta);
    } else {
      window.scrollBy(0, scrollDelta);
    }
    updateHoldDragPosition(state);
  }
}

function holdDragAnimationLoop() {
  const state = holdDrag;
  if (!state || !state.active) return;
  holdDragScrollStep(state);
  state.raf = requestAnimationFrame(holdDragAnimationLoop);
}

function updateHoldDragPosition(state) {
  const rect = state.sourceRect;
  state.ghost.style.transform = `translate(${state.lastclientX - rect.width / 2}px, ${state.lastclientY - rect.height / 2 - 6}px) scale(${state.scale})`;
  state.clampInfo.style.transform = `translate(${state.lastclientX - state.clampInfo.offsetWidth / 2}px, ${state.lastclientY - 34}px)`;
  if (state.kind === 'card') {
    positionHoldCardGap(state);
  } else {
    positionHoldLabelGap(state);
  }
}

function positionHoldCardGap(state) {
  const siblings = visibleCardSiblings(state.source);
  const index = holdDragIndexFromY(state.lastclientY, siblings);
  if (state.placeholder.parentElement !== byId('list')) byId('list').appendChild(state.placeholder);
  const reference = siblings[index] || null;
  if (reference) byId('list').insertBefore(state.placeholder, reference);
  else byId('list').appendChild(state.placeholder);
  state.targetIndex = index;
}

function positionHoldLabelGap(state) {
  const container = state.source.parentElement;
  if (!container) return;
  const siblingSelector = state.kind === 'formlabel'
    ? (state.source.classList.contains('account-field-row') ? '.account-field-row' : '.field-row')
    : '[data-label-row]';
  const siblings = [...container.querySelectorAll(siblingSelector)].filter(el => el !== state.source);
  let targetIndex = siblings.length;
  for (let i = 0; i < siblings.length; i++) {
    const bounds = siblings[i].getBoundingClientRect();
    if (state.lastclientY < bounds.top + bounds.height / 2) { targetIndex = i; break; }
  }
  if (state.placeholder.parentElement !== container) container.appendChild(state.placeholder);
  const reference = siblings[targetIndex] || null;
  if (reference) container.insertBefore(state.placeholder, reference);
  else container.appendChild(state.placeholder);
  state.targetIndex = targetIndex;
  state.container = container;
}


function startHoldDrag(state) {
  state.active = true;
  const source = state.source;
  const rect = source.getBoundingClientRect();
  state.rect = rect;
  state.sourceRect = rect;
  state.scale = state.kind === 'card' ? 0.5 : 1;
  state.lastclientX = state.startX;
  state.lastclientY = state.startY;
  state.lastScrollY = window.scrollY;

  const ghost = source.cloneNode(true);
  ghost.classList.add(state.kind === 'card' ? 'hold-drag-ghost-card' : 'hold-drag-ghost-label');
  // The clone inherits the card entrance animation (fadeUp, fill-forwards) and
  // its transform transition; left in place they override the JS transform and
  // the floating card would freeze instead of following the finger.
  ghost.removeAttribute('id');
  ghost.querySelectorAll('[id]').forEach(el => el.removeAttribute('id'));
  ghost.style.width = rect.width + 'px';
  ghost.style.height = rect.height + 'px';
  ghost.style.removeProperty('animation-delay');
  ghost.style.animation = 'none';
  ghost.style.transition = 'none';
  ghost.setAttribute('aria-hidden', 'true');
  document.body.appendChild(ghost);
  state.ghost = ghost;
  // Cloned inputs lose typed values (they live on properties, not attributes).
  ghost.querySelectorAll('input').forEach((input, inputIndex) => {
    const original = source.querySelectorAll('input')[inputIndex];
    if (original) input.value = original.value;
  });
  if (state.kind === 'formlabel') {
    if (document.activeElement && document.activeElement.blur) document.activeElement.blur();
    const selection = window.getSelection && window.getSelection();
    if (selection) selection.removeAllRanges();
  }

  state.placeholderPending = false;
  const placeholder = document.createElement('div');
  placeholder.className = 'hold-drag-placeholder';
  placeholder.style.height = rect.height + 'px';
  source.parentElement.insertBefore(placeholder, source);
  source.style.display = 'none';
  state.placeholder = placeholder;

  const clampInfo = document.createElement('div');
  clampInfo.className = 'hold-drag-clamp-info';
  clampInfo.textContent = state.kind === 'card' ? 'Release to drop' : 'Release to drop label';
  document.body.appendChild(clampInfo);
  state.clampInfo = clampInfo;

  if (state.kind === 'card') document.body.classList.add('hold-dragging');
  source.classList.add('dragging');
  updateHoldDragPosition(state);
  if (state.kind === 'card') positionHoldCardGap(state);
  else positionHoldLabelGap(state);
  state.raf = requestAnimationFrame(holdDragAnimationLoop);
  if (navigator.vibrate) navigator.vibrate(35);
}

function removeDragGhost() {
  document.querySelectorAll('.hold-drag-ghost-card, .hold-drag-ghost-label').forEach(el => el.remove());
}

function cancelHoldDrag(state, save) {
  cancelAnimationFrame(state.raf);
  if (save && state.active && state.kind === 'formlabel' && state.placeholder && state.placeholder.parentElement) {
    state.placeholder.parentElement.insertBefore(state.source, state.placeholder);
  }
  if (state.placeholder && state.placeholder.parentElement) state.placeholder.remove();
  removeDragGhost();
  if (state.clampInfo) state.clampInfo.remove();
  if (state.source) {
    state.source.style.display = '';
    state.source.classList.remove('dragging');
  }
  document.body.classList.remove('hold-dragging');
  if (holdDrag === state) holdDrag = null;
  document.removeEventListener('pointermove', onHoldDragMove, true);
  document.removeEventListener('pointerup', onHoldDragUp, true);
  document.removeEventListener('pointercancel', onHoldDragCancel, true);
  document.removeEventListener('touchmove', onHoldDragTouchMove, true);

  if (save && state.active) {
    if (state.kind === 'card') {
      const visible = getVisibleEntries();
      const sourceIndex = state.fromIndex;
      const targetIndex = Math.max(0, Math.min(state.targetIndex, visible.length - 1));
      if (sourceIndex !== targetIndex) {
        const sourceId = visible[sourceIndex] && visible[sourceIndex].id;
        const targetId = visible[targetIndex] && visible[targetIndex].id;
        const after = targetIndex > sourceIndex;
        if (sourceId && targetId && sourceId !== targetId) reorderEntries(sourceId, targetId, after);
        else render();
      } else render();
    } else if (state.kind === 'label') {
      removeDragGhost();
      const entry = entries.find(item => item.id === state.entryId);
      if (entry && state.accountIndex) reorderAccountFieldTo(state.entryId, state.accountIndex, state.fromIndex, state.targetIndex);
      else if (entry) reorderEntryFieldTo(state.entryId, state.fromIndex, state.targetIndex);
      else { renderEntryDetails(); }
    }
  } else if (!save) {
    if (state.kind === 'card') render();
    else if (state.kind === 'label' && state.entryId) renderEntryDetails();
  }
}

function onHoldDragTouchMove(event) {
  const state = holdDrag;
  if (state && state.active) event.preventDefault();
}

function onHoldDragMove(event) {
  const state = holdDrag;
  if (!state) return;
  if (!state.active) {
    const dx = event.clientX - state.startX;
    const dy = event.clientY - state.startY;
    const tolerance = state.kind === 'formlabel' ? 22 : 12;
    if (Math.hypot(dx, dy) > tolerance) cancelPendingHoldDrag(state);
    return;
  }
  state.lastclientX = event.clientX;
  state.lastclientY = event.clientY;
  updateHoldDragPosition(state);
}

function onHoldDragUp() {
  const state = holdDrag;
  if (!state) return;
  if (!state.active) { cancelPendingHoldDrag(state); return; }
  cancelHoldDrag(state, true);
}

function onHoldDragCancel() {
  const state = holdDrag;
  if (!state) return;
  if (state.active) cancelHoldDrag(state, false);
  else cancelPendingHoldDrag(state);
}

function cancelPendingHoldDrag(state) {
  clearTimeout(state.timer);
  document.removeEventListener('pointermove', onHoldDragMove, true);
  document.removeEventListener('pointerup', onHoldDragUp, true);
  document.removeEventListener('pointercancel', onHoldDragCancel, true);
  document.removeEventListener('touchmove', onHoldDragTouchMove, true);
  if (holdDrag === state) holdDrag = null;
}

function beginHoldDragWatch(kind, source, entryId, fromIndex, event, accountIndex = 0) {
  if (holdDrag || entryReorderBusy || entryFieldReorderBusy) return;
  const state = {
    kind, source, entryId, fromIndex, accountIndex,
    startX: event.clientX, startY: event.clientY,
    targetIndex: fromIndex, active: false, raf: 0, moved: false
  };
  holdDrag = state;
  document.addEventListener('pointermove', onHoldDragMove, true);
  document.addEventListener('pointerup', onHoldDragUp, true);
  document.addEventListener('pointercancel', onHoldDragCancel, true);
  document.addEventListener('touchmove', onHoldDragTouchMove, { capture: true, passive: false });
  state.timer = setTimeout(() => {
    if (holdDrag !== state || state.active) return;
    startHoldDrag(state);
  }, HOLD_DRAG_DELAY);
}

// Card drag: press and hold anywhere on the card (or its ↕ handle).
// Buttons/links/inputs keep their normal behaviour; a quick move scrolls the
// page as usual, only a steady hold turns into a drag.
byId('list').addEventListener('pointerdown', event => {
  if (!vaultUnlocked || entryReorderBusy) return;
  const card = event.target.closest('.card');
  if (!card) return;
  if (event.target.closest('button, a, input, textarea, select')) return;
  const visible = getVisibleEntries();
  const fromIndex = visible.findIndex(item => item.id === card.dataset.entryId);
  if (fromIndex < 0) return;
  event.preventDefault();
  beginHoldDragWatch('card', card, card.dataset.entryId, fromIndex, event);
});



// Label drag: press and hold a detail label row (full details tab).
byId('detailContent').addEventListener('pointerdown', event => {
  if (!vaultUnlocked || entryFieldReorderBusy) return;
  const row = event.target.closest('[data-label-row]');
  if (!row || event.target.closest('button') || event.target.closest('.detail-reorder')) return;
  const fromIndex = Number(row.dataset.fieldIndex);
  if (!Number.isInteger(fromIndex) || fromIndex < 0) return;
  const entryId = row.dataset.entryId || detailEntryId;
  if (!entryId) return;
  event.preventDefault();
  beginHoldDragWatch('label', row, entryId, fromIndex, event, Number(row.dataset.accountIndex || 0));
});

// Form label drag: press and hold a field's label box in the add/edit form
// to rearrange the rows — first account's fields and every extra account's
// labels alike. A plain tap still focuses the label input for typing; only
// a steady hold turns into a drag.
byId('fieldsList').addEventListener('pointerdown', event => {
  if (!vaultUnlocked || entryReorderBusy || entryFieldReorderBusy) return;
  if (event.target.closest('button, .field-value-input')) return;
  const row = event.target.closest('.field-row');
  if (!row) return;
  beginHoldDragWatch('formlabel', row, null, 0, event);
});
byId('accountsList').addEventListener('pointerdown', event => {
  if (!vaultUnlocked || entryReorderBusy || entryFieldReorderBusy) return;
  if (event.target.closest('button, .account-field-value-input')) return;
  const row = event.target.closest('.account-field-row');
  if (!row) return;
  beginHoldDragWatch('formlabel', row, null, 0, event);
});

byId('list').addEventListener('keydown', event => {
  const handle = event.target.closest('[data-drag-handle]');
  if (!handle || (event.key !== 'ArrowUp' && event.key !== 'ArrowDown')) return;
  event.preventDefault();
  const card = handle.closest('.card');
  if (card) moveEntry(card.dataset.entryId, event.key === 'ArrowUp' ? -1 : 1);
});
var searchInput = byId('searchInput');
var clearSearchBtn = byId('clearSearchBtn');
searchInput.addEventListener('input', () => {
  if (detailEntryId) closeEntryDetails();
  else render();
});
clearSearchBtn.addEventListener('click', () => {
  searchInput.value = '';
  if (detailEntryId) closeEntryDetails();
  else render();
  searchInput.focus();
});
byId('detailBackBtn').addEventListener('click', closeEntryDetails);
byId('detailEditBtn').addEventListener('click', () => {
  if (detailEntryId) openEdit(detailEntryId);
});
byId('fPassword').addEventListener('input', updateStrength);
byId('eyeBtnForm').addEventListener('click', () => {
  const input = byId('fPassword');
  input.type = input.type === 'password' ? 'text' : 'password';
  byId('eyeBtnForm').innerHTML = icon(input.type === 'password' ? 'eye' : 'eyeOff');
});
byId('modalOverlay').addEventListener('click', event => {
  if (event.target.id === 'modalOverlay') closeModal();
});
byId('deleteCloseBtn').addEventListener('click', closeDeleteConfirmation);
byId('deleteCancelBtn').addEventListener('click', closeDeleteConfirmation);
byId('deleteConfirmBtn').addEventListener('click', confirmDeleteEntry);
byId('deleteModal').addEventListener('click', event => {
  if (event.target.id === 'deleteModal') closeDeleteConfirmation();
});
byId('reuseCloseBtn').addEventListener('click', closeReuseModal);
byId('reuseDoneBtn').addEventListener('click', closeReuseModal);
byId('reuseModal').addEventListener('click', event => {
  if (event.target.id === 'reuseModal') closeReuseModal();
});
document.addEventListener('keydown', event => {
  if (event.key === 'Escape') {
    if (!byId('deleteModal').classList.contains('hidden')) {
      closeDeleteConfirmation();
      return;
    }
    if (!byId('reuseModal').classList.contains('hidden')) {
      closeReuseModal();
      return;
    }
    if (!byId('generatorTab').classList.contains('hidden') && typeof closeGeneratorTab === 'function') {
      closeGeneratorTab();
      return;
    }
    if (detailEntryId) closeEntryDetails();
    else if (!byId('lockScreen').classList.contains('hidden') && authMode === 'unlock') backFromLock();
    else closeModal();
  }
  if (!vaultUnlocked) return;
  if (event.key === '/' && document.activeElement.tagName !== 'INPUT' && document.activeElement.tagName !== 'TEXTAREA') {
    event.preventDefault();
    searchInput.focus();
  }
  if ((event.metaKey || event.ctrlKey) && event.key.toLowerCase() === 'k') {
    event.preventDefault();
    searchInput.focus();
  }
});
byId('lockBtn').addEventListener('click', lockVault);
byId('lockBackBtn').addEventListener('click', backFromLock);
bindAuthShowButton('masterShowBtn', 'masterInput');
bindAuthShowButton('confirmShowBtn', 'confirmInput');
byId('lockedHomeUnlockBtn').addEventListener('click', () => {
  if (homeMode === 'setup') showSetupScreen();
  else if (vaultMode === 'plain') showPlainUnlockScreen();
  else showUnlockScreen();
});

['pointerdown', 'keydown', 'input'].forEach(eventName => {
  document.addEventListener(eventName, noteActivity, { passive: true });
});
window.addEventListener('scroll', noteActivity, { passive: true });
document.addEventListener('visibilitychange', handleVisibilityChange);
window.addEventListener('pagehide', handlePageHide);
window.addEventListener('pageshow', handlePageShow);
window.addEventListener('storage', event => {
  if (event.key === SESSION_INVALID_KEY && event.newValue && vaultUnlocked) lockVault();
});

async function initialize() {
  const version = ++initializeVersion;
  entries = [];
  vaultUnlocked = false;
  vaultMode = 'encrypted';
  awayStartedAt = null;
  clearIdleTimer();
  let vaultRecord = null;
  try {
    const raw = localStorage.getItem(VAULT_STORAGE_KEY);
    vaultRecord = raw ? JSON.parse(raw) : null;
  } catch (error) {
    showSetupScreen();
    showAuthError('Browser storage is unavailable or damaged. Please check it and reload.');
    return;
  }
  if (!vaultRecord) {
    clearSession();
    showSetupScreen();
    return;
  }
  vaultMode = vaultRecord.mode === 'plain' ? 'plain' : 'encrypted';
  if (vaultMode === 'plain') {
    // A password-free vault stops at the Open vault screen on every
    // cold start, as it did before the plain-session shortcut that
    // skipped it: tap Open vault, or use fingerprint when turned on.
    clearSession();
    showPlainUnlockScreen();
    return;
  }

  // Show the password form immediately if session restoration is unsupported
  // or fails; a valid recent session can replace it without a password prompt.
  showUnlockScreen();
  if (localStorage.getItem(SESSION_INVALID_KEY)) {
    clearSession();
    return;
  }
  try {
    const restored = await restoreUnlockedSession();
    if (version !== initializeVersion) return;
    if (!restored && !vaultUnlocked) showUnlockScreen();
  } catch (error) {
    if (version !== initializeVersion) return;
    clearSession();
    showUnlockScreen();
  }
}

initializeTheme();
document.querySelectorAll('[data-theme-toggle]').forEach(button => button.addEventListener('click', toggleTheme));
initialize();
