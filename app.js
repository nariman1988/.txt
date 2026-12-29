// .txt — encrypted password vault
var LEGACY_STORAGE_KEY = '.txt_vault_v1';
var VAULT_STORAGE_KEY = '.txt_vault_v2';
var VAULT_VERSION = 2;
var PBKDF2_ITERATIONS = 250000;
var VAULT_IDLE_TIMEOUT = 5 * 60 * 1000;
var SESSION_DB_NAME = 'txt-vault-session';
var SESSION_STORE = 'sessions';
var SESSION_ID = 'current';
var SESSION_INVALID_KEY = '.txt_vault_session_invalid';
var PLAIN_SESSION_KEY = '.txt_vault_plain_session';
var THEME_STORAGE_KEY = '.txt_theme';
var textEncoder = new TextEncoder();
var textDecoder = new TextDecoder();

var entries = [];
var entryReorderBusy = false;
var entryFieldReorderBusy = false;
var editingId = null;
var detailEntryId = null;
var deleteEntryId = null;
var deleteBusy = false;
var visiblePasswords = new Set();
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
  return value.filter(item => item && typeof item === 'object').map(item => ({
    id: String(item.id || `${Date.now()}-${Math.random()}`),
    site: String(item.site || 'Untitled'),
    accountLabel: String(item.accountLabel || item.account || item.label || ''),
    url: String(item.url || ''),
    password: String(item.password || ''),
    fields: Array.isArray(item.fields) ? item.fields.filter(field => field && typeof field === 'object').map(field => ({
      label: String(field.label || 'Field'),
      value: String(field.value || '')
    })) : [],
    notes: String(item.notes || ''),
    updated: Number(item.updated) || Date.now()
  }));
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
  byId('authActionBtn').textContent = 'Unlock vault';
  byId('authActionBtn').disabled = false;
  byId('authHint').textContent = 'No master password is required. Your entries remain unencrypted.';
  byId('lockScreen').classList.remove('hidden');
}

function hasValidPlainSession() {
  if (localStorage.getItem(SESSION_INVALID_KEY)) return false;
  const raw = localStorage.getItem(PLAIN_SESSION_KEY);
  if (!raw) return true;
  try {
    const session = JSON.parse(raw);
    const referenceTime = session.closedAt || session.lastActiveAt || 0;
    if (!referenceTime || Date.now() - referenceTime >= VAULT_IDLE_TIMEOUT) {
      clearSession();
      return false;
    }
    return true;
  } catch (error) {
    clearSession();
    return false;
  }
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
  byId('lockedHomeUnlockBtn').textContent = setup ? 'Set up vault' : 'Unlock vault';
  byId('lockScreen').classList.add('hidden');
  byId('lockedHome').classList.remove('hidden');
  setAppVisible(false);
}

function showApp() {
  vaultUnlocked = true;
  awayStartedAt = null;
  byId('lockScreen').classList.add('hidden');
  byId('lockedHome').classList.add('hidden');
  setAppVisible(true);
  updateVaultModeUI();
  if (typeof updateSecurityButtons === 'function') updateSecurityButtons();
  render();
  scheduleIdleLock();
}

function clearIdleTimer() {
  if (idleTimer) clearTimeout(idleTimer);
  idleTimer = null;
}

function scheduleIdleLock() {
  clearIdleTimer();
  if (!vaultUnlocked || document.hidden) return;
  idleTimer = setTimeout(() => {
    if (vaultUnlocked && !document.hidden) lockVault();
  }, VAULT_IDLE_TIMEOUT);
}

function noteActivity() {
  if (!vaultUnlocked) return;
  const now = Date.now();
  if (awayStartedAt && now - awayStartedAt >= VAULT_IDLE_TIMEOUT) {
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
    clearIdleTimer();
    return;
  }
  if (document.hidden) {
    awayStartedAt = Date.now();
    clearIdleTimer();
    saveSession(awayStartedAt);
    return;
  }
  const awayFor = awayStartedAt ? Date.now() - awayStartedAt : 0;
  if (awayFor >= VAULT_IDLE_TIMEOUT) {
    lockVault();
    return;
  }
  awayStartedAt = null;
  saveSession(null);
  scheduleIdleLock();
}

function handlePageHide() {
  if (!vaultUnlocked) return;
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
  const awayFor = awayStartedAt ? Date.now() - awayStartedAt : 0;
  if (awayFor >= VAULT_IDLE_TIMEOUT) {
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

function lockVault() {
  if (typeof cancelReorderDrag === 'function') cancelReorderDrag();
  if (typeof resetVaultFeatures === 'function') resetVaultFeatures();
  closeModal();
  if (typeof resetDeleteConfirmation === 'function') resetDeleteConfirmation();
  detailEntryId = null;
  byId('entryDetailTab').classList.add('hidden');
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
  if (wasPlain) showPlainUnlockScreen();
  else showUnlockScreen();
  showToast('Vault locked');
}

function backFromLock() {
  const wasSetup = authMode === 'setup';
  clearAuthInputs();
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
    return `<span class="detail-row detail-row-empty"><span class="detail-label">Details</span><span class="detail-value empty">No additional fields</span></span>`;
  }
  return entry.fields.map((field, index) => {
    const copyButton = includeCopy ? `<button class="copy-btn" type="button" onclick="event.stopPropagation();copyText('${escapeJs(field.value)}')" title="Copy ${escapeHtml(field.label)} value" aria-label="Copy ${escapeHtml(field.label)} value">${icon('copy')} Copy</button>` : '';
    if (reorder) {
      return `<span class="detail-row detail-field-row" data-label-reorder data-entry-id="${escapeHtml(entry.id)}" data-field-index="${index}">
        <span class="detail-row-top">
          <span class="detail-label" data-label-drag-handle role="button" tabindex="0" aria-label="Hold to reorder ${escapeHtml(field.label)}; use arrow keys" title="Hold to rearrange">${escapeHtml(field.label)}</span>
          ${copyButton}
        </span>
        <span class="detail-value">${escapeHtml(field.value)}</span>
      </span>`;
    }
    return `<span class="detail-row card-field-row" data-label-reorder data-entry-id="${escapeHtml(entry.id)}" data-field-index="${index}">
      <span class="detail-label" data-label-drag-handle title="Hold to rearrange">${escapeHtml(field.label)}</span>
      <span class="detail-value">${escapeHtml(field.value)}</span>
    </span>`;
  }).join('');
}

function getVisibleEntries() {
  const query = byId('searchInput').value.trim().toLowerCase();
  return entries.filter(entry => !query || entry.site.toLowerCase().includes(query));
}

function render() {
  if (typeof cancelReorderDrag === 'function') cancelReorderDrag();
  if (!vaultUnlocked) return;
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

  list.innerHTML = filtered.map((entry, index) => {
    const passwordStrength = strength(entry.password);
    const isVisible = visiblePasswords.has(entry.id);
    const displayPassword = isVisible ? entry.password : '•'.repeat(Math.min(entry.password.length, 14));
    const initial = (entry.site || '?').trim().charAt(0).toUpperCase();
    const date = new Date(entry.updated).toLocaleDateString('en-GB', { day: 'numeric', month: 'short', year: 'numeric' });
    const fieldsHtml = entryFieldsHtml(entry);

    return `
    <article class="card" data-entry-id="${escapeHtml(entry.id)}" data-card-reorder style="animation-delay:${index * 60}ms">
      <div class="card-head">
        <span class="drag-handle" data-drag-handle role="button" tabindex="0" aria-label="Hold to reorder ${escapeHtml(entry.site)}; use arrow keys" title="Hold to rearrange">↕</span>
        <button class="avatar avatar-trigger" type="button" onclick="openEntryDetails('${escapeJs(entry.id)}')" aria-label="Open details for ${escapeHtml(entry.site)}" title="Open full details">${escapeHtml(initial)}</button>
        <div class="card-title">
          <h3>${escapeHtml(entry.site)}</h3>
          <span>${escapeHtml(entry.url)}</span>
        </div>
        <div class="card-actions">
          <button class="mini-btn" type="button" onclick="openEdit('${escapeJs(entry.id)}')" title="Edit">${icon('edit')}</button>
          <button class="mini-btn danger" type="button" onclick="deleteEntry('${escapeJs(entry.id)}')" title="Delete">${icon('trash')}</button>
        </div>
      </div>

      <div class="card-body">
        <button class="details-list details-trigger" type="button" onclick="openEntryDetails('${escapeJs(entry.id)}')" aria-label="Open labels and notes for ${escapeHtml(entry.site)}">
          <span class="details-preview-head"><span>Labels &amp; details</span><span>Open tab →</span></span>
          ${fieldsHtml}
        </button>
        <div class="password-side">
          <div class="ps-label">Password</div>
          <div class="ps-value-row"><span class="ps-value">${escapeHtml(displayPassword)}</span></div>
          <div class="ps-actions">
            <button class="ps-btn eye" type="button" onclick="togglePw('${escapeJs(entry.id)}')">${isVisible ? icon('eyeOff') + ' Hide' : icon('eye') + ' Show'}</button>
            <button class="ps-btn copy" type="button" onclick="copyText('${escapeJs(entry.password)}')">${icon('copy')} Copy</button>
          </div>
        </div>
      </div>

      <div class="card-foot">
        <div class="card-meta">
          <span><span class="strength-dot" style="background:${passwordStrength.color}"></span>${passwordStrength.label} password</span>
          <span>•</span>
          <span>Updated ${date}</span>
        </div>
        ${entry.accountLabel ? `<div class="account-label card-account-label">${escapeHtml(entry.accountLabel)}</div>` : ''}
      </div>
    </article>`;
  }).join('');
}

function openEntryDetails(id) {
  if (!vaultUnlocked) return;
  if (typeof cancelReorderDrag === 'function') cancelReorderDrag();
  const entry = entries.find(item => item.id === id);
  if (!entry) return;
  detailEntryId = id;
  byId('vaultMain').classList.add('hidden');
  byId('entryDetailTab').classList.remove('hidden');
  renderEntryDetails();
  window.scrollTo(0, 0);
}

function closeEntryDetails() {
  if (typeof cancelReorderDrag === 'function') cancelReorderDrag();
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
  if (typeof cancelReorderDrag === 'function') cancelReorderDrag();
  const entry = entries.find(item => item.id === detailEntryId);
  if (!entry) {
    closeEntryDetails();
    return;
  }
  const isVisible = visiblePasswords.has(entry.id);
  const displayPassword = isVisible ? entry.password : '•'.repeat(Math.min(entry.password.length, 14));
  const initial = (entry.site || '?').trim().charAt(0).toUpperCase();
  const passwordStrength = strength(entry.password);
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
    <section class="detail-panel detail-password-panel">
      <h3>Password <span class="strength-dot" style="background:${passwordStrength.color}"></span> ${passwordStrength.label}</h3>
      <div class="ps-value-row"><span class="ps-value">${escapeHtml(displayPassword)}</span></div>
      <div class="ps-actions">
        <button class="ps-btn eye" type="button" onclick="togglePw('${escapeJs(entry.id)}')">${isVisible ? icon('eyeOff') + ' Hide' : icon('eye') + ' Show'}</button>
        <button class="ps-btn copy" type="button" onclick="copyText('${escapeJs(entry.password)}')">${icon('copy')} Copy</button>
      </div>
    </section>
    <section class="detail-panel"><h3>Labels &amp; other details</h3><div class="details-list detail-full-fields">${entryFieldsHtml(entry, true, true)}</div></section>
    <section class="detail-panel detail-notes-panel"><h3>Notes</h3><p class="detail-notes ${entry.notes ? '' : 'empty'}">${entry.notes ? escapeHtml(entry.notes).replace(/\n/g, '<br>') : 'No notes saved'}</p></section>
    <div class="detail-meta">Updated ${date}</div>`;
}

function handleAndroidBack() {
  if (reorderGesture || reorderDrag) {
    cancelReorderDrag();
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
  if (typeof closeSidebar === 'function' && !byId('sidebar').classList.contains('hidden')) {
    closeSidebar();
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
function togglePw(id) {
  if (visiblePasswords.has(id)) visiblePasswords.delete(id);
  else visiblePasswords.add(id);
  render();
  if (detailEntryId === id) renderEntryDetails();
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

function showToast(message) {
  const toast = byId('toast');
  toast.textContent = message;
  toast.classList.remove('hidden');
  clearTimeout(toast._hideTimer);
  toast._hideTimer = setTimeout(() => toast.classList.add('hidden'), 1800);
}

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

function moveEntry(id, direction) {
  const visible = getVisibleEntries();
  const index = visible.findIndex(item => item.id === id);
  if (index < 0) return;
  const target = visible[index + direction];
  if (!target) return;
  return reorderEntries(id, target.id, direction > 0);
}

async function reorderEntryField(id, sourceIndex, targetIndex, after) {
  if (entryFieldReorderBusy) return;
  const entry = entries.find(item => item.id === id);
  if (!entry || sourceIndex < 0 || sourceIndex >= entry.fields.length || targetIndex < 0 || targetIndex >= entry.fields.length || sourceIndex === targetIndex) return;
  const previousEntries = entries;
  const fields = entry.fields.filter((field, index) => index !== sourceIndex);
  // Convert the drop position to an index in the array with the source row
  // removed. This handles moves in both directions without skipping a row.
  let insertionIndex = targetIndex + (after ? 1 : 0);
  if (sourceIndex < insertionIndex) insertionIndex--;
  fields.splice(insertionIndex, 0, entry.fields[sourceIndex]);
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

function moveEntryField(id, index, direction) {
  const entry = entries.find(item => item.id === id);
  const targetIndex = index + direction;
  if (!entry || targetIndex < 0 || targetIndex >= entry.fields.length) return;
  return reorderEntryField(id, index, targetIndex, direction > 0);
}

function deleteEntry(id) {
  const entry = entries.find(item => item.id === id);
  if (!entry || !vaultUnlocked) return;
  deleteEntryId = id;
  byId('deleteEntryName').textContent = entry.site;
  byId('deleteModal').classList.remove('hidden');
  setTimeout(() => {
    if (!byId('deleteModal').classList.contains('hidden')) byId('deleteCancelBtn').focus();
  }, 50);
}

function closeDeleteConfirmation() {
  if (deleteBusy) return;
  deleteEntryId = null;
  byId('deleteModal').classList.add('hidden');
}

function resetDeleteConfirmation() {
  deleteEntryId = null;
  deleteBusy = false;
  byId('deleteModal').classList.add('hidden');
  byId('deleteConfirmBtn').disabled = false;
  byId('deleteCancelBtn').disabled = false;
}

async function confirmDeleteEntry() {
  if (!deleteEntryId || deleteBusy) return;
  const id = deleteEntryId;
  const entry = entries.find(item => item.id === id);
  if (!entry) {
    closeDeleteConfirmation();
    return;
  }

  const previousEntries = entries;
  const previousVisiblePasswords = new Set(visiblePasswords);
  const confirmButton = byId('deleteConfirmBtn');
  const cancelButton = byId('deleteCancelBtn');
  deleteBusy = true;
  confirmButton.disabled = true;
  cancelButton.disabled = true;
  entries = entries.filter(item => item.id !== id);
  visiblePasswords.delete(id);
  try {
    await save();
    render();
    if (detailEntryId) renderEntryDetails();
    deleteBusy = false;
    closeDeleteConfirmation();
    showToast('Deleted');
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
  if (!vaultUnlocked) return;
  if (typeof cancelReorderDrag === 'function') cancelReorderDrag();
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
  addFieldRow('Email', '');
  addFieldRow('Username', '');
  updateStrength();
  byId('modalOverlay').classList.remove('hidden');
  setTimeout(() => byId('fSite').focus(), 50);
}

function openEdit(id) {
  if (!vaultUnlocked) return;
  if (typeof cancelReorderDrag === 'function') cancelReorderDrag();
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
  updateStrength();
  byId('modalOverlay').classList.remove('hidden');
}

function closeModal() {
  if (typeof cancelReorderDrag === 'function') cancelReorderDrag();
  byId('modalOverlay').classList.add('hidden');
}

function moveFieldRow(target, direction) {
  const row = target && target.closest ? target.closest('.field-row') : target;
  if (!row || !row.classList.contains('field-row')) return;
  const sibling = direction < 0 ? row.previousElementSibling : row.nextElementSibling;
  if (!sibling) return;
  if (direction < 0) row.parentElement.insertBefore(row, sibling);
  else row.parentElement.insertBefore(sibling, row);
}

function addFieldRow(label = '', value = '') {
  const row = document.createElement('div');
  row.className = 'field-row';
  row.dataset.fieldRowReorder = '';
  row.innerHTML = `
    <span class="field-drag-handle" data-field-row-drag-handle role="button" tabindex="0" aria-label="Hold to reorder field; use arrow keys" title="Hold to rearrange">⠿</span>
    <input class="input field-label-input" placeholder="Label" value="${escapeHtml(label)}" aria-label="Field label">
    <input class="input field-value-input" placeholder="Value" value="${escapeHtml(value)}" aria-label="Field value">
    <button class="remove-field" type="button" onclick="this.closest('.field-row').remove()" title="Remove" aria-label="Remove field">${icon('close')}</button>`;
  byId('fieldsList').appendChild(row);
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
  const data = {
    site,
    accountLabel: byId('fAccountLabel').value.trim(),
    url: byId('fUrl').value.trim(),
    password,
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
  const characters = 'ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789!@#$%&*';
  const values = new Uint32Array(16);
  if (window.crypto && window.crypto.getRandomValues) window.crypto.getRandomValues(values);
  else for (let i = 0; i < values.length; i++) values[i] = Math.floor(Math.random() * 0xFFFFFFFF);
  let password = '';
  for (let i = 0; i < values.length; i++) password += characters[values[i] % characters.length];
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

// Static vault content should not trigger Android's text selection/callout
// menu on a long press. Editable fields and the add/edit form remain exempt so
// passwords, labels, notes, and imports can still be edited normally.
function isTextSelectionAllowed(target) {
  const element = reorderEventElement(target);
  if (!element) return false;
  return !!element.closest('#modalOverlay, input:not([readonly]), textarea:not([readonly]), [contenteditable="true"]');
}

document.addEventListener('selectstart', event => {
  if (!isTextSelectionAllowed(event.target)) event.preventDefault();
}, true);
document.addEventListener('contextmenu', event => {
  if (!isTextSelectionAllowed(event.target)) event.preventDefault();
}, true);
document.addEventListener('touchstart', event => {
  if (isTextSelectionAllowed(event.target) || !window.getSelection) return;
  const selection = window.getSelection();
  if (selection && !selection.isCollapsed) selection.removeAllRanges();
}, { passive: true });

// Long-press reordering is implemented with pointer/touch events rather than
// the browser's native drag image. Native images can shrink on Android and
// take over scrolling in ways that are difficult to control in a WebView.
const REORDER_LONG_PRESS_MS = 320;
const REORDER_MOVE_TOLERANCE = 10;
const REORDER_EDGE_SIZE = 72;
const REORDER_MAX_SCROLL_PX_PER_FRAME = 6;
var reorderGesture = null;
var reorderDrag = null;
var suppressReorderClickUntil = 0;

function reorderEventElement(target) {
  return target && target.nodeType === 1 ? target : (target && target.parentElement);
}

function isInteractiveReorderTarget(element) {
  return !!element.closest('button, a, input, textarea, select, [contenteditable="true"], [data-no-reorder]');
}

function getReorderCandidate(target) {
  const element = reorderEventElement(target);
  if (!element || !vaultUnlocked) return null;

  const cardHandle = element.closest('[data-drag-handle]');
  if (cardHandle) {
    const card = cardHandle.closest('.card');
    if (card && !entryReorderBusy) return { source: card, kind: 'card' };
  }

  const labelHandle = element.closest('[data-label-drag-handle]');
  if (labelHandle) {
    const row = labelHandle.closest('[data-label-reorder]');
    if (row && !entryFieldReorderBusy) return { source: row, kind: 'label' };
  }

  const editorHandle = element.closest('[data-field-row-drag-handle]');
  if (editorHandle) {
    const row = editorHandle.closest('[data-field-row-reorder]');
    if (row) return { source: row, kind: 'editor-field' };
  }

  // The card surface also supports a hold, but interactive controls keep their
  // normal tap behavior. A small movement before the hold cancels the gesture
  // so an ordinary scroll can still begin.
  if (!isInteractiveReorderTarget(element)) {
    const card = element.closest('#list .card');
    if (card && !entryReorderBusy) return { source: card, kind: 'card' };
    const detailRow = element.closest('#detailContent [data-label-reorder]');
    if (detailRow && !entryFieldReorderBusy) return { source: detailRow, kind: 'label' };
    const editorRow = element.closest('#fieldsList [data-field-row-reorder]');
    if (editorRow) return { source: editorRow, kind: 'editor-field' };
  }
  return null;
}

function cancelReorderGesture() {
  if (!reorderGesture) return;
  clearTimeout(reorderGesture.timer);
  reorderGesture = null;
}

function clearReorderTarget(drag) {
  if (drag && drag.targetElement) {
    drag.targetElement.classList.remove('drag-before', 'drag-after');
  }
  if (drag) {
    drag.targetElement = null;
    drag.targetAfter = false;
  }
}

function stopReorderAutoScroll(drag) {
  if (!drag || drag.autoScrollFrame == null) return;
  if (window.cancelAnimationFrame) window.cancelAnimationFrame(drag.autoScrollFrame);
  else clearTimeout(drag.autoScrollFrame);
  drag.autoScrollFrame = null;
}

function cancelReorderDrag() {
  cancelReorderGesture();
  const drag = reorderDrag;
  if (!drag) return;
  stopReorderAutoScroll(drag);
  clearReorderTarget(drag);
  if (drag.preview && drag.preview.parentNode) drag.preview.remove();
  if (drag.source) drag.source.classList.remove('reorder-source');
  document.body.classList.remove('reorder-active');
  reorderDrag = null;
}

function clearDragState() {
  cancelReorderDrag();
  document.querySelectorAll('.dragging, .drag-before, .drag-after').forEach(element => {
    element.classList.remove('dragging', 'drag-before', 'drag-after');
  });
}

function startReorderGesture(candidate, x, y, pointerType, identifier) {
  if (!candidate || reorderGesture || reorderDrag) return;
  const source = candidate.source;
  const sourceRect = source.getBoundingClientRect();
  const previewElement = candidate.kind === 'card'
    ? source
    : (source.querySelector('.detail-label, .field-label-input') || source);
  const previewRect = previewElement.getBoundingClientRect();
  const gesture = {
    source,
    kind: candidate.kind,
    entryId: source.dataset.entryId || '',
    sourceIndex: candidate.kind === 'label' ? Number(source.dataset.fieldIndex) : -1,
    startX: x,
    startY: y,
    lastX: x,
    lastY: y,
    pointerType,
    pointerId: identifier,
    sourceRect,
    previewRect,
    offsetX: candidate.kind === 'card' ? x - sourceRect.left : previewRect.width / 2,
    offsetY: candidate.kind === 'card' ? y - sourceRect.top : previewRect.height / 2,
    moved: false,
    targetElement: null,
    targetAfter: false,
    preview: null,
    autoScrollFrame: null,
    timer: null
  };
  reorderGesture = gesture;
  gesture.timer = setTimeout(() => activateReorderDrag(gesture), REORDER_LONG_PRESS_MS);
}

function createReorderPreview(drag) {
  let preview;
  if (drag.kind === 'card') {
    preview = drag.source.cloneNode(true);
  } else {
    const label = drag.source.querySelector('.detail-label, .field-label-input') || drag.source;
    preview = label.cloneNode(true);
    if ((preview.tagName === 'INPUT' || preview.tagName === 'TEXTAREA') && 'value' in label) preview.value = label.value;
  }
  if (preview.id) preview.removeAttribute('id');
  preview.removeAttribute('tabindex');
  preview.removeAttribute('role');
  preview.removeAttribute('data-label-drag-handle');
  preview.removeAttribute('data-drag-handle');
  preview.removeAttribute('data-field-row-drag-handle');
  preview.querySelectorAll('[id]').forEach(element => element.removeAttribute('id'));
  preview.querySelectorAll('button, input, textarea, select, a, [tabindex]').forEach(element => element.setAttribute('tabindex', '-1'));
  preview.setAttribute('aria-hidden', 'true');
  preview.style.pointerEvents = 'none';
  preview.classList.add(drag.kind === 'card' ? 'reorder-drag-preview' : 'reorder-label-preview');
  preview.style.position = 'fixed';
  preview.style.left = '0px';
  preview.style.top = '0px';
  preview.style.width = drag.previewRect.width + 'px';
  preview.style.height = drag.previewRect.height + 'px';
  preview.style.maxWidth = 'none';
  preview.style.margin = '0';
  preview.style.boxSizing = 'border-box';
  preview.style.animation = 'none';
  preview.style.transition = 'none';
  document.body.appendChild(preview);
  drag.preview = preview;
}

function positionReorderPreview(drag, x, y) {
  if (!drag.preview) return;
  const left = x - drag.offsetX;
  const top = y - drag.offsetY;
  drag.preview.style.transform = `translate3d(${left}px, ${top}px, 0)`;
}

function reorderTargetAtY(elements, y) {
  let nearest = null;
  let nearestDistance = Infinity;
  for (const element of elements) {
    const rect = element.getBoundingClientRect();
    if (y >= rect.top && y <= rect.bottom) return element;
    const distance = Math.abs(y - (rect.top + rect.height / 2));
    if (distance < nearestDistance) {
      nearest = element;
      nearestDistance = distance;
    }
  }
  return nearest;
}

function updateReorderTarget(drag, x, y) {
  let elements;
  if (drag.kind === 'card') elements = Array.from(byId('list').querySelectorAll('.card'));
  else if (drag.kind === 'label') elements = Array.from(drag.source.parentElement.querySelectorAll('[data-label-reorder]'));
  else elements = Array.from(drag.source.parentElement.querySelectorAll('[data-field-row-reorder]'));
  const target = reorderTargetAtY(elements, y);
  clearReorderTarget(drag);
  if (!target || target === drag.source) return;
  const rect = target.getBoundingClientRect();
  drag.targetElement = target;
  drag.targetAfter = y >= rect.top + rect.height / 2;
  target.classList.add(drag.targetAfter ? 'drag-after' : 'drag-before');
}

function updateReorderDragPosition(drag, x, y) {
  drag.lastX = x;
  drag.lastY = y;
  if (Math.abs(x - drag.startX) > 4 || Math.abs(y - drag.startY) > 4) drag.moved = true;
  positionReorderPreview(drag, x, y);
  updateReorderTarget(drag, x, y);
}

function getReorderScrollElement(drag) {
  const modal = drag.source.closest('.modal');
  return modal || null;
}

function startReorderAutoScroll(drag) {
  let previousTime = performance.now();
  const tick = now => {
    if (reorderDrag !== drag) return;
    const elapsed = Math.min(50, Math.max(1, now - previousTime));
    previousTime = now;
    const scrollElement = getReorderScrollElement(drag);
    const bounds = scrollElement
      ? scrollElement.getBoundingClientRect()
      : { top: 0, bottom: window.innerHeight };
    const y = drag.lastY;
    let direction = 0;
    let distance = REORDER_EDGE_SIZE;
    if (y < bounds.top + REORDER_EDGE_SIZE) {
      direction = -1;
      distance = Math.max(0, y - bounds.top);
    } else if (y > bounds.bottom - REORDER_EDGE_SIZE) {
      direction = 1;
      distance = Math.max(0, bounds.bottom - y);
    }
    if (direction) {
      const intensity = Math.max(0, Math.min(1, (REORDER_EDGE_SIZE - distance) / REORDER_EDGE_SIZE));
      const pixels = direction * Math.min(
        REORDER_MAX_SCROLL_PX_PER_FRAME,
        (1.5 + intensity * 4.5) * (elapsed / 16.667)
      );
      if (scrollElement) scrollElement.scrollTop += pixels;
      else if (window.scrollBy) window.scrollBy(0, pixels);
      // Scrolling can move cards underneath a stationary finger, so refresh
      // the insertion target as well as the preview position.
      updateReorderTarget(drag, drag.lastX, drag.lastY);
    }
    drag.autoScrollFrame = window.requestAnimationFrame
      ? window.requestAnimationFrame(tick)
      : setTimeout(() => tick(Date.now()), 16);
  };
  drag.autoScrollFrame = window.requestAnimationFrame
    ? window.requestAnimationFrame(tick)
    : setTimeout(() => tick(Date.now()), 16);
}

function activateReorderDrag(gesture) {
  if (reorderGesture !== gesture) return;
  reorderGesture = null;
  const drag = gesture;
  drag.timer = null;
  reorderDrag = drag;
  createReorderPreview(drag);
  drag.source.classList.add('reorder-source');
  document.body.classList.add('reorder-active');
  updateReorderDragPosition(drag, drag.lastX, drag.lastY);
  startReorderAutoScroll(drag);
  if (drag.pointerType !== 'touch' && drag.pointerId != null && drag.source.setPointerCapture) {
    try { drag.source.setPointerCapture(drag.pointerId); } catch (error) {}
  }
}

function finishReorderDrag(cancelled = false) {
  const drag = reorderDrag;
  if (!drag) return;
  const shouldReorder = !cancelled && drag.moved && drag.targetElement;
  const kind = drag.kind;
  const source = drag.source;
  const target = drag.targetElement;
  const after = drag.targetAfter;
  const entryId = drag.entryId;
  const sourceIndex = drag.sourceIndex;
  const targetIndex = target ? Number(target.dataset.fieldIndex) : -1;
  const moved = drag.moved;
  cancelReorderDrag();
  if (moved || kind === 'label') suppressReorderClickUntil = Date.now() + 400;
  if (!shouldReorder || !target || target === source) return;
  if (kind === 'card') {
    reorderEntries(entryId, target.dataset.entryId, after);
  } else if (kind === 'label') {
    reorderEntryField(entryId, sourceIndex, targetIndex, after);
  } else if (kind === 'editor-field') {
    if (after) target.parentNode.insertBefore(source, target.nextSibling);
    else target.parentNode.insertBefore(source, target);
  }
}

function reorderPointerIdMatches(gesture, event) {
  return gesture && gesture.pointerType !== 'touch' && gesture.pointerId === event.pointerId;
}

function handleReorderPointerDown(event) {
  if (event.pointerType === 'touch' || event.button !== 0) return;
  if (!reorderGesture && !reorderDrag) suppressReorderClickUntil = 0;
  const candidate = getReorderCandidate(event.target);
  if (candidate) startReorderGesture(candidate, event.clientX, event.clientY, event.pointerType, event.pointerId);
}

function handleReorderPointerMove(event) {
  if (reorderGesture && reorderPointerIdMatches(reorderGesture, event)) {
    const gesture = reorderGesture;
    if (Math.abs(event.clientX - gesture.startX) > REORDER_MOVE_TOLERANCE || Math.abs(event.clientY - gesture.startY) > REORDER_MOVE_TOLERANCE) cancelReorderGesture();
    return;
  }
  const drag = reorderDrag;
  if (!drag || !reorderPointerIdMatches(drag, event)) return;
  event.preventDefault();
  updateReorderDragPosition(drag, event.clientX, event.clientY);
}

function handleReorderPointerUp(event) {
  if (reorderGesture && reorderPointerIdMatches(reorderGesture, event)) {
    cancelReorderGesture();
    return;
  }
  const drag = reorderDrag;
  if (!drag || !reorderPointerIdMatches(drag, event)) return;
  event.preventDefault();
  finishReorderDrag();
}

function handleReorderPointerCancel(event) {
  if (reorderGesture && event.pointerId === reorderGesture.pointerId) cancelReorderGesture();
  // An active touch drag is owned by the non-passive touch handlers. Some
  // WebViews emit pointercancel when panning starts; waiting for touchend or
  // touchcancel avoids stranding a drag that can still be completed.
  if (reorderDrag && reorderDrag.pointerType !== 'touch' && event.pointerId === reorderDrag.pointerId) cancelReorderDrag();
}

function findReorderTouch(list, identifier) {
  return Array.from(list).find(touch => touch.identifier === identifier);
}

function handleReorderTouchStart(event) {
  if (event.touches.length !== 1 || reorderGesture || reorderDrag) return;
  suppressReorderClickUntil = 0;
  const touch = event.touches[0];
  const candidate = getReorderCandidate(event.target);
  if (candidate) startReorderGesture(candidate, touch.clientX, touch.clientY, 'touch', touch.identifier);
}

function handleReorderTouchMove(event) {
  if (reorderGesture && reorderGesture.pointerType === 'touch') {
    const gesture = reorderGesture;
    const touch = findReorderTouch(event.touches, gesture.pointerId);
    if (!touch) return;
    if (Math.abs(touch.clientX - gesture.startX) > REORDER_MOVE_TOLERANCE || Math.abs(touch.clientY - gesture.startY) > REORDER_MOVE_TOLERANCE) cancelReorderGesture();
    return;
  }
  const drag = reorderDrag;
  if (!drag || drag.pointerType !== 'touch') return;
  const touch = findReorderTouch(event.touches, drag.pointerId);
  if (!touch) return;
  // Once the hold has activated, prevent native panning. Before activation
  // this listener does nothing, leaving normal scrolling untouched.
  event.preventDefault();
  updateReorderDragPosition(drag, touch.clientX, touch.clientY);
}

function handleReorderTouchEnd(event) {
  if (reorderGesture && reorderGesture.pointerType === 'touch') {
    if (findReorderTouch(event.changedTouches, reorderGesture.pointerId)) cancelReorderGesture();
    return;
  }
  const drag = reorderDrag;
  if (!drag || drag.pointerType !== 'touch' || !findReorderTouch(event.changedTouches, drag.pointerId)) return;
  event.preventDefault();
  finishReorderDrag();
}

function handleReorderTouchCancel(event) {
  if ((reorderGesture && reorderGesture.pointerType === 'touch' && findReorderTouch(event.changedTouches, reorderGesture.pointerId)) ||
      (reorderDrag && reorderDrag.pointerType === 'touch' && findReorderTouch(event.changedTouches, reorderDrag.pointerId))) cancelReorderDrag();
}

function handleReorderClick(event) {
  if (Date.now() >= suppressReorderClickUntil) return;
  event.preventDefault();
  event.stopPropagation();
  suppressReorderClickUntil = 0;
}

function handleReorderKeydown(event) {
  if (event.key !== 'ArrowUp' && event.key !== 'ArrowDown') return;
  const element = reorderEventElement(event.target);
  if (!element) return;
  const direction = event.key === 'ArrowUp' ? -1 : 1;
  const cardHandle = element.closest('[data-drag-handle]');
  if (cardHandle) {
    const card = cardHandle.closest('.card');
    if (card) {
      event.preventDefault();
      moveEntry(card.dataset.entryId, direction);
    }
    return;
  }
  const labelHandle = element.closest('[data-label-drag-handle]');
  if (labelHandle) {
    const row = labelHandle.closest('[data-label-reorder]');
    if (row) {
      event.preventDefault();
      moveEntryField(row.dataset.entryId, Number(row.dataset.fieldIndex), direction);
    }
    return;
  }
  const editorHandle = element.closest('[data-field-row-drag-handle]');
  if (editorHandle) {
    event.preventDefault();
    moveFieldRow(editorHandle, direction);
  }
}

document.addEventListener('pointerdown', handleReorderPointerDown, true);
document.addEventListener('pointermove', handleReorderPointerMove, { passive: false });
document.addEventListener('pointerup', handleReorderPointerUp, { passive: false });
document.addEventListener('pointercancel', handleReorderPointerCancel);
document.addEventListener('touchstart', handleReorderTouchStart, { passive: true });
document.addEventListener('touchmove', handleReorderTouchMove, { passive: false });
document.addEventListener('touchend', handleReorderTouchEnd, { passive: false });
document.addEventListener('touchcancel', handleReorderTouchCancel);
document.addEventListener('click', handleReorderClick, true);
document.addEventListener('keydown', handleReorderKeydown);
window.addEventListener('blur', cancelReorderDrag);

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
document.addEventListener('keydown', event => {
  if (event.key === 'Escape') {
    if (!byId('deleteModal').classList.contains('hidden')) {
      closeDeleteConfirmation();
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
    if (!hasValidPlainSession()) {
      clearSession();
      showPlainUnlockScreen();
      return;
    }
    unlockPlainVault();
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
