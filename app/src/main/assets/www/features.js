// Sidebar, password management, and portable vault import/export.
let pendingImport = null;
let importFileLoad = null;
let importFileRequest = 0;
let securityMode = 'change';
let currentExport = null;
let sidebarGeneratedPassword = '';
let sidebarGeneratedReference = '';
const SIDEBAR_PASSWORD_PRESETS = {
  weak: { length: 8, substitutions: 0, digits: 0, symbols: 0, capitalize: false },
  fair: { length: 10, substitutions: 1, digits: 2, symbols: 0, capitalize: true },
  good: { length: 12, substitutions: 2, digits: 4, symbols: 1, capitalize: true },
  strong: { length: 16, substitutions: 3, digits: 6, symbols: 2, capitalize: true }
};

function showFeatureError(id, message) {
  const element = byId(id);
  element.textContent = message;
  element.classList.remove('hidden');
}

function clearFeatureError(id) {
  const element = byId(id);
  element.textContent = '';
  element.classList.add('hidden');
}

// Custom dropdowns: a themed button + menu replaces the native
// <select> popup (which phones render in ugly system styling). A
// hidden native select keeps the same id, so existing code reading
// .value / listening for 'change' keeps working unchanged. Picking an
// option sets the native value and dispatches a real change event.
function closeCustomSelects() {
  document.querySelectorAll('[data-custom-select].open').forEach(wrapper => {
    wrapper.classList.remove('open');
    const button = wrapper.querySelector('.custom-select-btn');
    const menu = wrapper.querySelector('.custom-select-menu');
    if (button) button.setAttribute('aria-expanded', 'false');
    if (menu) menu.classList.add('hidden');
  });
}

function syncCustomSelect(selectId) {
  const native = byId(selectId);
  if (!native) return;
  const wrapper = document.querySelector('[data-custom-select="' + selectId + '"]');
  if (!wrapper) return;
  const label = wrapper.querySelector('.custom-select-label');
  const selected = native.options && native.options[native.selectedIndex];
  if (label && selected) label.textContent = selected.textContent.trim();
  wrapper.querySelectorAll('.custom-select-option').forEach(option => {
    const isSelected = option.dataset.value === native.value;
    option.classList.toggle('selected', isSelected);
    option.setAttribute('aria-selected', String(isSelected));
  });
}

function initCustomSelects() {
  document.querySelectorAll('[data-custom-select]').forEach(wrapper => {
    const selectId = wrapper.dataset.customSelect;
    const native = byId(selectId);
    const button = wrapper.querySelector('.custom-select-btn');
    const menu = wrapper.querySelector('.custom-select-menu');
    if (!native || !button || !menu) return;
    button.addEventListener('click', event => {
      event.stopPropagation();
      const willOpen = menu.classList.contains('hidden');
      closeCustomSelects();
      if (willOpen) {
        menu.classList.remove('hidden');
        wrapper.classList.add('open');
        button.setAttribute('aria-expanded', 'true');
      }
    });
    menu.querySelectorAll('.custom-select-option').forEach(option => {
      option.addEventListener('click', event => {
        event.stopPropagation();
        const value = option.dataset.value;
        closeCustomSelects();
        if (native.value !== value) {
          native.value = value;
          syncCustomSelect(selectId);
          native.dispatchEvent(new Event('change', { bubbles: true }));
        } else {
          syncCustomSelect(selectId);
        }
        button.focus();
      });
    });
    native.addEventListener('change', () => syncCustomSelect(selectId));
    syncCustomSelect(selectId);
  });
  document.addEventListener('click', event => {
    if (!event.target.closest || !event.target.closest('[data-custom-select]')) closeCustomSelects();
  });
  document.addEventListener('keydown', event => {
    if (event.key !== 'Escape') return;
    if (document.querySelector('[data-custom-select].open')) {
      closeCustomSelects();
      event.stopPropagation();
    }
  }, true);
}

function openSidebar() {
  if (!vaultUnlocked) return;
  refreshAutofillDebug();
  byId('sidebar').classList.remove('hidden');
  byId('sidebarOverlay').classList.remove('hidden');
  byId('menuBtn').setAttribute('aria-expanded', 'true');
}

function closeSidebar() {
  if (typeof closeCustomSelects === 'function') closeCustomSelects();
  byId('sidebar').classList.add('hidden');
  byId('sidebarOverlay').classList.add('hidden');
  byId('menuBtn').setAttribute('aria-expanded', 'false');
}

let generatorReturnTo = 'main';

function openGeneratorTab() {
  if (!vaultUnlocked) return;
  closeSidebar();
  generatorReturnTo = detailEntryId ? 'details' : 'main';
  byId('vaultMain').classList.add('hidden');
  byId('entryDetailTab').classList.add('hidden');
  byId('generatorTab').classList.remove('hidden');
  window.scrollTo(0, 0);
}

function closeGeneratorTab() {
  byId('generatorTab').classList.add('hidden');
  if (generatorReturnTo === 'details' && detailEntryId) {
    byId('entryDetailTab').classList.remove('hidden');
    renderEntryDetails();
  } else {
    byId('vaultMain').classList.remove('hidden');
  }
  window.scrollTo(0, 0);
}

function resetSidebarGenerator() {
  sidebarGeneratedPassword = '';
  sidebarGeneratedReference = '';
  byId('genPasswordReference').value = '';
  byId('genPasswordStrength').value = 'good';
  syncCustomSelect('genPasswordStrength');
  byId('genGeneratedPassword').value = '';
  byId('genGeneratedPasswordWrap').classList.add('hidden');
  clearFeatureError('genGeneratorError');
}

function cryptoRandomInt(max) {
  // Unbiased random integer in [0, max) from the WebCrypto RNG (Math.random fallback).
  max = Math.floor(max);
  if (max <= 1) return 0;
  if (window.crypto && window.crypto.getRandomValues) {
    const limit = Math.floor(0x100000000 / max) * max;
    const values = new Uint32Array(1);
    let value;
    do {
      window.crypto.getRandomValues(values);
      value = values[0];
    } while (value >= limit);
    return value % max;
  }
  return Math.floor(Math.random() * max);
}

function cryptoShuffle(items) {
  for (let i = items.length - 1; i > 0; i--) {
    const j = cryptoRandomInt(i + 1);
    const tmp = items[i];
    items[i] = items[j];
    items[j] = tmp;
  }
  return items;
}

function randomPickChar(characters) {
  return characters.charAt(cryptoRandomInt(characters.length));
}

function sidebarRandomCharacters(length, characters) {
  let result = '';
  for (let index = 0; index < length; index++) result += randomPickChar(characters);
  return result;
}

function generateRandomPassword(preset) {
  // Fully random fallback, used only when no reference was entered.
  const length = Math.max(6, preset.length + cryptoRandomInt(3) - 1);
  const lower = 'abcdefghijkmnpqrstuvwxyz';
  const upper = 'ABCDEFGHJKLMNPQRSTUVWXYZ';
  const chars = Array.from({ length }, () => randomPickChar(lower));
  const usedPositions = new Set();
  const pickPosition = () => {
    if (usedPositions.size >= length) usedPositions.clear();
    let position;
    do { position = cryptoRandomInt(length); } while (usedPositions.has(position));
    usedPositions.add(position);
    return position;
  };

  const replacements = { a: '@', e: '3', i: '1', o: '0', s: '$' };
  let remaining = preset.substitutions;
  if (remaining > 0) {
    const candidates = cryptoShuffle(chars.map((c, i) => i).filter(i => replacements[chars[i].toLowerCase()]));
    for (const position of candidates) {
      if (!remaining) break;
      chars[position] = replacements[chars[position].toLowerCase()];
      usedPositions.add(position);
      remaining--;
    }
  }

  for (let i = 0; i < preset.digits; i++) chars[pickPosition()] = randomPickChar('0123456789');
  for (let i = 0; i < preset.symbols; i++) chars[pickPosition()] = randomPickChar('@#$%&*');

  if (preset.capitalize) {
    chars[pickPosition()] = randomPickChar(upper);
    if (!chars.some(c => /[a-z]/.test(c))) chars[pickPosition()] = randomPickChar(lower);
  }

  return cryptoShuffle(chars).join('');
}

function generateReferencePassword(reference, presetName = 'good') {
  const preset = SIDEBAR_PASSWORD_PRESETS[presetName] || SIDEBAR_PASSWORD_PRESETS.good;
  const cleanReference = String(reference || '').trim().replace(/[^A-Za-z0-9]/g, '');
  if (!cleanReference) return generateRandomPassword(preset);

  // Keep the reference as the recognizable main layout: repeat it to fill the
  // word part (same letters, same order), then swap a few randomly chosen
  // letters for numbers/signs (a->@, e->3, i->1, o->0, s->$). The preset's
  // digits and symbols are appended at the end. The word part itself is
  // never shuffled or scrambled, so the result still looks like the reference.
  const suffixLength = preset.digits + preset.symbols;
  const baseLength = Math.max(1, preset.length - suffixLength);
  let base = cleanReference;
  while (base.length < baseLength) base += cleanReference;
  base = base.slice(0, baseLength);
  base = preset.capitalize
    ? base.charAt(0).toUpperCase() + base.slice(1).toLowerCase()
    : base.toLowerCase();
  const chars = [...base];

  const replacements = { a: '@', e: '3', i: '1', o: '0', s: '$' };
  const candidates = cryptoShuffle(
    chars.map((character, index) => index).filter(index => replacements[chars[index].toLowerCase()])
  );
  const maxSubstitutions = Math.min(preset.substitutions, candidates.length);
  // A few substitutions, with a random count/positions on every tap.
  const substitutionCount = maxSubstitutions ? 1 + cryptoRandomInt(maxSubstitutions) : 0;
  for (let i = 0; i < substitutionCount; i++) {
    const position = candidates[i];
    chars[position] = replacements[chars[position].toLowerCase()];
  }

  // Numeric-only references still get the letter variety promised by the preset.
  const upper = 'ABCDEFGHJKLMNPQRSTUVWXYZ';
  const lower = 'abcdefghijkmnpqrstuvwxyz';
  if (preset.capitalize) {
    let upperPosition = -1;
    if (!chars.some(character => /[A-Z]/.test(character))) {
      upperPosition = cryptoRandomInt(chars.length);
      chars[upperPosition] = randomPickChar(upper);
    }
    if (!chars.some(character => /[a-z]/.test(character))) {
      let lowerPosition = cryptoRandomInt(chars.length);
      if (chars.length > 1) {
        while (lowerPosition === upperPosition) lowerPosition = cryptoRandomInt(chars.length);
      }
      chars[lowerPosition] = randomPickChar(lower);
    }
  }

  const suffix = cryptoShuffle([
    ...sidebarRandomCharacters(preset.digits, '23456789'),
    ...sidebarRandomCharacters(preset.symbols, '@#$%&*')
  ]);
  return chars.join('') + suffix.join('');
}

function generateSidebarPassword() {
  clearFeatureError('genGeneratorError');
  try {
    const reference = byId('genPasswordReference').value.trim();
    const preset = byId('genPasswordStrength').value;
    let password = generateReferencePassword(reference, preset);
    // Every tap must yield a new password, never the same one twice in a row.
    let guard = 0;
    while (password === sidebarGeneratedPassword && guard++ < 5) {
      password = generateReferencePassword(reference, preset);
    }
    sidebarGeneratedReference = reference;
    sidebarGeneratedPassword = password;
    byId('genGeneratedPassword').value = password;
    byId('genGeneratedPasswordWrap').classList.remove('hidden');
    showToast('Password generated');
  } catch (error) {
    sidebarGeneratedPassword = '';
    sidebarGeneratedReference = '';
    byId('genGeneratedPasswordWrap').classList.add('hidden');
    showFeatureError('genGeneratorError', error.message);
  }
}

function invalidateSidebarGeneratedPassword() {
  sidebarGeneratedPassword = '';
  sidebarGeneratedReference = '';
  byId('genGeneratedPassword').value = '';
  byId('genGeneratedPasswordWrap').classList.add('hidden');
}

function addSidebarPasswordToForm() {
  if (!vaultUnlocked || !sidebarGeneratedPassword) return;
  const reference = sidebarGeneratedReference;
  const password = sidebarGeneratedPassword;
  if (!byId('generatorTab').classList.contains('hidden')) closeGeneratorTab();
  closeSidebar();
  openAddForm(false);
  byId('fSite').value = reference;
  byId('fPassword').value = password;
  updateStrength();
  setTimeout(() => byId('fAccountLabel').focus(), 60);
  showToast('Generated password ready to save');
}

function closeFeatureModal(id) {
  byId(id).classList.add('hidden');
}

function makeLocalTextUrl(content) {
  return 'data:text/plain;charset=utf-8,' + encodeURIComponent(content);
}

function hasNativeFileBridge() {
  return Boolean(window.AndroidVault && typeof window.AndroidVault.saveTextFile === 'function');
}

function resetExportResult() {
  currentExport = null;
  byId('exportOutput').value = '';
  byId('exportOutputLabel').textContent = 'Export text — copy or download';
  byId('exportCopyHint').textContent = 'The file is created locally on your device — no online storage. If your preview blocks Download, use Copy text and save the pasted text as a .txt file.';
  byId('exportCopyBtn').disabled = false;
  byId('exportOutputWrap').classList.add('hidden');
  const downloadLink = byId('exportDownloadBtn');
  downloadLink.href = '#';
  downloadLink.setAttribute('download', 'txt-passwords.txt');
  downloadLink.setAttribute('aria-disabled', 'true');
}

function prepareExportDownload(content, filename) {
  const link = byId('exportDownloadBtn');
  // Text exports use a local data URL; no binary runtime is required.
  currentExport.dataUrl = makeLocalTextUrl(content);
  link.href = currentExport.dataUrl;
  link.setAttribute('download', filename);
  link.removeAttribute('aria-disabled');
}

function resetVaultFeatures() {
  importFileRequest++;
  importFileLoad = null;
  closeSidebar();
  resetSidebarGenerator();
  ['exportModal', 'importModal', 'securityModal', 'reuseModal', 'fingerprintModal'].forEach(closeFeatureModal);
  byId('fingerprintConfirmPassword').value = '';
  byId('generatorTab').classList.add('hidden');
  generatorReturnTo = 'main';
  ['exportPassword', 'importPassword', 'currentMasterPassword', 'newMasterPassword', 'confirmNewMasterPassword'].forEach(id => {
    byId(id).value = '';
  });
  byId('importText').value = '';
  byId('importFile').value = '';
  resetExportResult();
  pendingImport = null;
  resetFeaturePasswords();
  ['exportError', 'importError', 'securityError'].forEach(clearFeatureError);
}

function updateSecurityButtons() {
  const plain = vaultMode === 'plain';
  byId('sidebarChangePasswordBtn').textContent = plain ? 'Set master password' : 'Change master password';
  byId('sidebarRemovePasswordBtn').classList.toggle('hidden', plain);
  byId('fingerprintSettingWrap').classList.toggle('hidden', plain);
  const box = byId('fingerprintToggle');
  if (box) box.checked = !plain && fingerprintEnabledInStorage();
  updateAutofillSettingVisibility();
}

function fingerprintEnabledInStorage() {
  try { return localStorage.getItem(FINGERPRINT_PREF_KEY) === '1'; } catch (e) { return false; }
}

function setFingerprintEnabledPref(on) {
  try {
    if (on) localStorage.setItem(FINGERPRINT_PREF_KEY, '1');
    else localStorage.removeItem(FINGERPRINT_PREF_KEY);
  } catch (e) {}
}

function disableFingerprintUnlock(showMessage = true) {
  setFingerprintEnabledPref(false);
  const box = byId('fingerprintToggle');
  if (box) box.checked = false;
  if (window.AndroidVault && typeof window.AndroidVault.setFingerprintEnabled === 'function') {
    try { window.AndroidVault.setFingerprintEnabled(false); } catch (e) {}
  }
  if (typeof updateFingerprintUnlockButton === 'function') updateFingerprintUnlockButton();
  if (showMessage) showToast('Fingerprint unlock off');
}

function openFingerprintModal() {
  if (!vaultUnlocked || vaultMode !== 'encrypted') return;
  closeSidebar();
  byId('fingerprintConfirmPassword').value = '';
  clearFeatureError('fingerprintError');
  resetFeaturePassword('fingerprintConfirmPassword', 'fingerprintShowBtn');
  byId('fingerprintModal').classList.remove('hidden');
  setTimeout(() => byId('fingerprintConfirmPassword').focus(), 50);
}

async function confirmFingerprintEnable() {
  clearFeatureError('fingerprintError');
  const password = byId('fingerprintConfirmPassword').value;
  if (!password) {
    showFeatureError('fingerprintError', 'Enter your current master password.');
    return;
  }
  const bridge = window.AndroidVault;
  if (!bridge || typeof bridge.enrollFingerprint !== 'function' || !bridge.biometricAvailable()) {
    showFeatureError('fingerprintError', 'Fingerprint unlock is not available on this phone.');
    return;
  }
  try {
    await decryptVault(password);
  } catch (error) {
    showFeatureError('fingerprintError', 'Incorrect master password.');
    return;
  }
  byId('fingerprintConfirmPassword').value = '';
  closeFeatureModal('fingerprintModal');
  try {
    bridge.enrollFingerprint(password);
  } catch (error) {
    showToast('Fingerprint unlock could not start. Please try again.');
  }
}

function onFingerprintEnrollResult(success, message) {
  const box = byId('fingerprintToggle');
  if (success) {
    setFingerprintEnabledPref(true);
    if (box) box.checked = true;
    if (typeof updateFingerprintUnlockButton === 'function') updateFingerprintUnlockButton();
    showToast('Fingerprint unlock on');
  } else {
    if (box) box.checked = false;
    if (message) showToast(message);
  }
}

// ANDROID AUTOFILL: when the sidebar toggle is on, the login list is
// synced (on unlock and after every save) to the native side, which
// seals it with an AndroidKeyStore key for TxtAutofillService to
// read in other apps/browsers. It deliberately stays synced while
// the vault is locked — that is what makes autofill usable — and is
// wiped only when the toggle is turned off.
function autofillBridge() {
  const bridge = window.AndroidVault;
  return bridge && typeof bridge.autofillAvailable === 'function' && bridge.autofillAvailable()
    ? bridge
    : null;
}

function autofillEnabledInStorage() {
  try { return localStorage.getItem(AUTOFILL_PREF_KEY) === '1'; } catch (e) { return false; }
}

function setAutofillEnabledPref(on) {
  try {
    if (on) localStorage.setItem(AUTOFILL_PREF_KEY, '1');
    else localStorage.removeItem(AUTOFILL_PREF_KEY);
  } catch (e) {}
}

function autofillHostFromUrl(url) {
  try {
    const text = String(url || '').trim();
    if (!text) return '';
    const parsed = new URL(/^https?:\/\//i.test(text) ? text : 'https://' + text);
    return parsed.hostname.toLowerCase();
  } catch (e) {
    return '';
  }
}

function autofillFieldValue(fields, labels) {
  for (const label of labels) {
    const found = (fields || []).find(field => String(field.label || '').trim().toLowerCase() === label);
    if (found && found.value) return found.value;
  }
  return '';
}

function autofillIdentityValue(fields, kind) {
  const patterns = {
    username: ['user', 'login'],
    email: ['mail'],
    phone: ['phone', 'mobile', 'tel']
  }[kind] || [];
  const found = (fields || []).find(field => {
    if (!field || !field.value) return false;
    const label = String(field.label || '').trim().toLowerCase();
    return patterns.some(pattern => label.includes(pattern));
  });
  return found ? found.value : '';
}

function autofillCredentialsList() {
  const list = [];
  entries.forEach(entry => {
    entryAccounts(entry).forEach(account => {
      const fields = account.fields || [];
      list.push({
        site: entry.site || '',
        url: entry.url || '',
        host: autofillHostFromUrl(entry.url),
        label: account.label || entry.accountLabel || '',
        // Keep the identity values separate: the autofill service
        // offers each login once per value (username / email /
        // phone) and the user picks the one the site expects,
        // always with the same password. Labels are matched by
        // containment so "E-mail address", "Phone number" etc. work.
        username: autofillIdentityValue(fields, 'username'),
        email: autofillIdentityValue(fields, 'email'),
        phone: autofillIdentityValue(fields, 'phone'),
        password: account.password || ''
      });
    });
  });
  return list.filter(credential => credential.password);
}

let pendingAutofillImporting = false;

// Logins confirmed at the in-browser "Save to .txt?" prompt are
// queued (encrypted) on the native side. On unlock — sync runs
// from every unlock path — import them into the vault: update the
// password when the site + username already exist, add an account
// when the site exists under another name, otherwise create a new
// entry with the website address and username/email. The queue is
// cleared before importing so a re-entrant save() cannot loop.
function importPendingAutofillSaves() {
  if (pendingAutofillImporting || !vaultUnlocked) return;
  const bridge = window.AndroidVault;
  if (!bridge || typeof bridge.getPendingAutofillSaves !== 'function') return;
  let items = [];
  try { items = JSON.parse(bridge.getPendingAutofillSaves() || '[]'); } catch (e) { return; }
  if (!Array.isArray(items) || !items.length) return;
  pendingAutofillImporting = true;
  try {
    if (typeof bridge.clearPendingAutofillSaves === 'function') {
      try { bridge.clearPendingAutofillSaves(); } catch (e) {}
    }
    let changed = false;
    const savedNames = [];
    items.forEach(item => {
      const domain = String(item.domain || '').trim().toLowerCase();
      const username = String(item.username || '').trim();
      const password = String(item.password || '');
      if (!password) return;
      let hostEntry = null;
      if (domain) {
        entries.forEach(entry => {
          if (hostEntry) return;
          const host = autofillHostFromUrl(entry.url) ||
            String(entry.site || '').trim().toLowerCase();
          if (host && (host === domain || host.endsWith('.' + domain) || domain.endsWith('.' + host))) {
            hostEntry = entry;
          }
        });
      }
      let handled = false;
      if (hostEntry) {
        const accounts = entryAccounts(hostEntry)
          .map(account => ({ label: account.label, password: account.password, fields: account.fields }));
        const index = username
          ? accounts.findIndex(account =>
              autofillFieldValue(account.fields, ['username', 'user', 'login', 'email', 'e-mail', 'mail']) === username)
          : -1;
        if (index >= 0) {
          accounts[index].password = password;
          handled = true;
        } else if (accounts.length) {
          accounts.push({
            label: '',
            password,
            fields: username ? [{ label: 'Username', value: username }] : []
          });
          handled = true;
        }
        if (handled && accounts.length) {
          hostEntry.accounts = accounts;
          hostEntry.password = accounts[0].password;
          hostEntry.fields = accounts[0].fields;
          changed = true;
        }
      }
      if (!handled) {
        entries.unshift({
          id: Date.now().toString(36) + Math.random().toString(36).slice(2, 8),
          site: domain || 'Login',
          url: domain ? 'https://' + domain : '',
          password,
          accountLabel: '',
          fields: username ? [{ label: 'Username', value: username }] : [],
          notes: '',
          updated: Date.now()
        });
        changed = true;
      }
      savedNames.push(domain || (hostEntry && hostEntry.site) || 'login');
    });
    if (changed) {
      save();
      if (typeof render === 'function') render();
      showToast(savedNames.length > 1
        ? 'Saved ' + savedNames.length + ' login(s) from autofill'
        : 'Saved login for ' + (savedNames[0] || 'site') + ' to .txt');
    }
  } finally {
    pendingAutofillImporting = false;
  }
}

function syncAutofillCredentials() {
  if (!autofillEnabledInStorage() || !vaultUnlocked) return;
  importPendingAutofillSaves();
  const bridge = autofillBridge();
  if (!bridge || typeof bridge.setAutofillCredentials !== 'function') return;
  try {
    bridge.setAutofillCredentials(JSON.stringify(autofillCredentialsList()));
  } catch (e) {}
}

function refreshAutofillDebug() {
  const element = byId('autofillDebugLog');
  if (!element) return;
  const bridge = window.AndroidVault;
  let log = '';
  if (bridge && typeof bridge.getAutofillDebugLog === 'function') {
    try { log = bridge.getAutofillDebugLog() || ''; } catch (e) {}
  }
  element.textContent = log;
  element.classList.toggle('hidden', !log);
}

function updateAutofillSettingVisibility() {
  const wrap = byId('autofillSettingWrap');
  if (!wrap) return;
  const available = !!autofillBridge();
  wrap.classList.toggle('hidden', !available);
  const box = byId('autofillToggle');
  if (box) box.checked = autofillEnabledInStorage();
  const settingsButton = byId('openAutofillSettingsBtn');
  if (settingsButton) {
    settingsButton.classList.toggle('hidden', !(available && autofillEnabledInStorage()));
  }
  const chromeButton = byId('openChromeAutofillSettingsBtn');
  if (chromeButton) {
    chromeButton.classList.toggle('hidden', !(available && autofillEnabledInStorage()));
  }
  refreshAutofillDebug();
}

function setAutofillEnabled(on, showMessage = true) {
  setAutofillEnabledPref(on);
  const bridge = window.AndroidVault;
  if (bridge && typeof bridge.setAutofillEnabled === 'function') {
    try { bridge.setAutofillEnabled(on); } catch (e) {}
  }
  updateAutofillSettingVisibility();
  if (on) syncAutofillCredentials();
  if (showMessage) {
    showToast(on ? 'Autofill on — choose .txt in Android Settings' : 'Autofill off');
  }
}

function resetFeaturePassword(inputId, buttonId) {
  byId(inputId).type = 'password';
  byId(buttonId).textContent = 'Show';
}

function resetFeaturePasswords() {
  resetFeaturePassword('exportPassword', 'exportShowBtn');
  resetFeaturePassword('importPassword', 'importShowBtn');
  resetFeaturePassword('currentMasterPassword', 'currentMasterShowBtn');
  resetFeaturePassword('newMasterPassword', 'newMasterShowBtn');
  resetFeaturePassword('confirmNewMasterPassword', 'confirmNewMasterShowBtn');
}

function openExportModal() {
  if (!vaultUnlocked) return;
  closeSidebar();
  closeFeatureModal('importModal');
  closeFeatureModal('securityModal');
  resetExportResult();
  clearFeatureError('exportError');
  byId('exportPassword').value = '';
  resetFeaturePassword('exportPassword', 'exportShowBtn');
  const encrypted = document.querySelector('input[name="exportType"][value="encrypted"]');
  encrypted.checked = true;
  updateExportChoice();
  byId('exportModal').classList.remove('hidden');
}

function updateExportChoice() {
  if (currentExport) resetExportResult();
  const type = document.querySelector('input[name="exportType"]:checked').value;
  const encrypted = type === 'encrypted';
  byId('exportPasswordWrap').classList.toggle('hidden', !encrypted);
  byId('exportInfo').textContent = encrypted
    ? 'Encrypted .txt: protected with your export password and only for this app. The readable text inside uses Site -> password with indented details.'
    : type === 'csv'
      ? 'CSV file: one row per account with columns name,url,username,email,password,notes — for importing into other password apps (Chrome, Bitwarden, KeePass…). It is NOT protected: anyone with this file can read every password. Handle it carefully and delete it when done.'
      : 'Decrypted .txt: Site -> password, with optional indented Account, Email, Username, and Notes lines. Create the export, then Copy text or Download file.';
}

function csvEscapeCell(value) {
  const text = value === undefined || value === null ? '' : String(value);
  return /[",\r\n]/.test(text) ? '"' + text.replace(/"/g, '""') + '"' : text;
}

function buildCsvExport(items) {
  const rows = [['name', 'url', 'username', 'email', 'password', 'notes']];
  (items || []).forEach(entry => {
    entryAccounts(entry).forEach(account => {
      const fields = account.fields || [];
      const fieldValue = label => {
        const found = fields.find(field => String(field.label || '').trim().toLowerCase() === label);
        return found ? found.value : '';
      };
      const username = fieldValue('username');
      const email = fieldValue('email');
      rows.push([
        entry.site || '',
        entry.url || '',
        username || email,
        email,
        account.password || '',
        entry.notes || ''
      ]);
    });
  });
  return rows.map(row => row.map(csvEscapeCell).join(',')).join('\r\n') + '\r\n';
}

function openImportModal() {
  if (!vaultUnlocked) return;
  importFileRequest++;
  importFileLoad = null;
  closeSidebar();
  closeFeatureModal('exportModal');
  closeFeatureModal('securityModal');
  resetExportResult();
  pendingImport = null;
  byId('importFile').value = '';
  byId('importText').value = '';
  byId('importPassword').value = '';
  byId('importPasswordWrap').classList.add('hidden');
  resetFeaturePassword('importPassword', 'importShowBtn');
  clearFeatureError('importError');
  byId('importInfo').textContent = 'Choose a .txt, .json or .csv export file, or an encrypted .txt (enter its export password when asked).';
  byId('importModal').classList.remove('hidden');
}

function openSecurityModal(mode) {
  if (!vaultUnlocked) return;
  closeSidebar();
  if (mode === 'change' && vaultMode === 'plain') mode = 'set';
  if (mode === 'remove' && vaultMode !== 'encrypted') return;
  securityMode = mode;
  resetFeaturePasswords();
  ['currentMasterPassword', 'newMasterPassword', 'confirmNewMasterPassword'].forEach(id => { byId(id).value = ''; });
  clearFeatureError('securityError');

  const set = mode === 'set';
  const remove = mode === 'remove';
  byId('securityTitle').textContent = set ? 'Set master password' : (remove ? 'Remove master password' : 'Change master password');
  byId('securityDescription').textContent = set
    ? 'Protect this password-free vault with a master password'
    : (remove ? 'Verify your current password before removing protection' : 'Verify your current password first');
  byId('currentPasswordField').classList.toggle('hidden', set);
  byId('newPasswordField').classList.toggle('hidden', remove);
  byId('confirmNewPasswordField').classList.toggle('hidden', remove);
  byId('securityInfo').textContent = remove
    ? 'Warning: removing the master password stores your entries unencrypted on this device.'
    : (set ? 'Choose a new master password for this vault.' : 'Your current master password is required to make this change.');
  byId('securityConfirmBtn').textContent = set ? 'Set password' : (remove ? 'Remove password' : 'Change password');
  byId('securityModal').classList.remove('hidden');
}

function quoteExportValue(value) {
  return JSON.stringify(String(value ?? ''));
}

function formatExportPassword(value) {
  const password = String(value ?? '');
  // Keep the usual line format literal ("-> password"), quoting only when
  // whitespace, a newline, or a leading quote would make it ambiguous.
  return /[\r\n]/.test(password) || /^\s|\s$/.test(password) || password.startsWith('"')
    ? quoteExportValue(password)
    : password;
}

// Friendly plain-text exports look like a notebook: Site -> password,
// followed by optional indented Account, URL, Email, Username, or Notes lines.
function formatFriendlyText(value) {
  return String(value ?? '').replace(/[\r\n]+/g, ' ');
}

function formatFriendlyValue(value) {
  const text = String(value ?? '');
  return /[\r\n]/.test(text) || /^\s|\s$/.test(text) || text.startsWith('"')
    ? quoteExportValue(text)
    : text;
}

function formatFriendlyName(value) {
  const text = String(value ?? '');
  if (!text) return 'Untitled';
  // Quote the whole site when its contents would otherwise be ambiguous.
  // In particular, quotes must not be allowed to hide the -> delimiter.
  return /[\r\n"]/.test(text) || /^\s|\s$/.test(text) || text.includes(' -> ')
    ? quoteExportValue(text)
    : text;
}

function buildTextExport(items) {
  return items.map(entry => {
    const lines = [`${formatFriendlyName(entry.site)} -> ${formatExportPassword(entry.password)}`];
    if (entry.accountLabel) lines.push(`  Account: ${formatFriendlyValue(entry.accountLabel)}`);
    if (entry.url) lines.push(`  URL: ${formatFriendlyValue(entry.url)}`);
    const accounts = typeof entryAccounts === 'function' ? entryAccounts(entry) : [];
    accounts.slice(1).forEach((account, offset) => {
      const number = offset + 2;
      if (account.label && !(account.fields && account.fields[0] && account.fields[0].value === account.label)) lines.push(`  Account ${number}: ${formatFriendlyValue(account.label)}`);
      lines.push(`  Account ${number} password: ${formatExportPassword(account.password)}`);
      (account.fields || []).forEach(field => {
        const fieldLabel = formatFriendlyText(field.label || 'Field').replace(/:/g, ' ');
        lines.push(`  Account ${number} ${fieldLabel}: ${formatFriendlyValue(field.value)}`);
      });
    });
    entry.fields.forEach(field => {
      const label = formatFriendlyText(field.label || 'Field').replace(/:/g, ' ');
      lines.push(`  ${label}: ${formatFriendlyValue(field.value)}`);
    });
    if (entry.notes) lines.push(`  Notes: ${formatFriendlyValue(entry.notes)}`);
    return lines.join('\n');
  }).join('\n');
}

function readQuotedToken(line, start) {
  let cursor = start;
  while (cursor < line.length && /\s/.test(line[cursor])) cursor++;
  if (line[cursor] !== '"') throw new Error('Expected a quoted value');
  const startQuote = cursor;
  cursor++;
  while (cursor < line.length) {
    if (line[cursor] === '\\') {
      cursor += 2;
      continue;
    }
    if (line[cursor] === '"') {
      const raw = line.slice(startQuote, cursor + 1);
      return { value: JSON.parse(raw), next: cursor + 1, quoted: true };
    }
    cursor++;
  }
  throw new Error('Unclosed quoted value');
}

function readToken(line, start) {
  let cursor = start;
  while (cursor < line.length && /\s/.test(line[cursor])) cursor++;
  if (cursor >= line.length) throw new Error('Missing value');
  if (line[cursor] === '"') return readQuotedToken(line, cursor);
  const startValue = cursor;
  while (cursor < line.length && !/\s/.test(line[cursor])) cursor++;
  return { value: line.slice(startValue, cursor), next: cursor, quoted: false };
}

function findArrowOutsideQuotes(line) {
  let quoted = false;
  let escaped = false;
  for (let index = 0; index < line.length - 1; index++) {
    const character = line[index];
    if (escaped) {
      escaped = false;
      continue;
    }
    if (quoted && character === '\\') {
      escaped = true;
      continue;
    }
    if (character === '"') {
      quoted = !quoted;
      continue;
    }
    if (!quoted && character === '-' && line[index + 1] === '>') {
      return index;
    }
  }
  // Older exports could contain an unmatched literal quote in an unquoted
  // site name. If no quoted delimiter was found, retry the first arrow for
  // those legacy lines; properly quoted lines never reach this fallback.
  const firstCharacter = line.search(/\S/);
  if (firstCharacter >= 0 && line[firstCharacter] !== '"') return line.indexOf('->');
  return -1;
}

function parseTextValue(text) {
  const value = text.trim();
  if (!value) return '';
  if (value.startsWith('"')) {
    const token = readQuotedToken(value, 0);
    if (value.slice(token.next).trim()) throw new Error('Unexpected text after quoted value');
    return token.value;
  }
  return value;
}

function parsePrefixTokens(prefix) {
  const tokens = [];
  let cursor = 0;
  while (cursor < prefix.length) {
    while (cursor < prefix.length && /\s/.test(prefix[cursor])) cursor++;
    if (cursor >= prefix.length) break;
    const token = readToken(prefix, cursor);
    tokens.push(token);
    cursor = token.next;
  }
  return tokens;
}

function applyTextDetail(entry, label, value) {
  const normalizedLabel = label.toLowerCase().replace(/[_-]/g, ' ').trim();
  const accountPasswordMatch = normalizedLabel.match(/^account\s+(\d+)\s+password$/);
  const accountMatch = normalizedLabel.match(/^account\s+(\d+)$/);
  const accountFieldMatch = normalizedLabel.match(/^account\s+(\d+)\s+(.+)$/);
  const ensureAccountSlot = accountIndex => {
    if (!Array.isArray(entry.accounts)) entry.accounts = [];
    while (entry.accounts.length <= accountIndex) entry.accounts.push({ label: '', password: '', fields: [] });
    if (!Array.isArray(entry.accounts[accountIndex].fields)) entry.accounts[accountIndex].fields = [];
    return entry.accounts[accountIndex];
  };
  if (accountPasswordMatch || accountMatch) {
    const accountIndex = Number((accountPasswordMatch || accountMatch)[1]) - 1;
    if (accountIndex >= 0 && accountIndex < 50) {
      const account = ensureAccountSlot(accountIndex);
      if (accountPasswordMatch) account.password = value;
      else account.label = value;
    }
  } else if (accountFieldMatch) {
    const accountIndex = Number(accountFieldMatch[1]) - 1;
    const fieldLabel = label.trim().replace(/^account\s+\d+\s+/i, '').trim();
    if (accountIndex >= 0 && accountIndex < 50 && fieldLabel) {
      ensureAccountSlot(accountIndex).fields.push({ label: fieldLabel, value });
    }
  } else if (['account', 'account label', 'accountlabel', 'accounttype', 'account type', 'category'].includes(normalizedLabel)) {
    entry.accountLabel = value;
  } else if (normalizedLabel === 'url') {
    entry.url = value;
  } else if (normalizedLabel === 'notes' || normalizedLabel === 'note') {
    entry.notes = value;
  } else {
    entry.fields.push({ label, value });
  }
}

function isKnownTextDetailLabel(label) {
  const normalized = label.toLowerCase().replace(/[_-]/g, ' ').trim();
  if (/^account\s+\d+(\s+password)?$/.test(normalized)) return true;
  if (/^account\s+\d+\s+.+$/.test(normalized)) return true;
  return ['account', 'account label', 'accountlabel', 'accounttype', 'account type', 'category', 'url', 'notes', 'note', 'email', 'username', 'phone', 'phone number'].includes(normalized);
}

function makeTextEntry(site, password) {
  return { site, accountLabel: '', url: '', password, accounts: [], fields: [], notes: '', updated: Date.now() };
}

function normalizeJsonEntries(data) {
  if (Array.isArray(data)) return normalizeEntries(data);
  if (!data || typeof data !== 'object') return null;
  for (const key of ['entries', 'passwords', 'items']) {
    if (Array.isArray(data[key])) return normalizeEntries(data[key]);
  }
  // Some older/other exporters write one object instead of an array.
  if (['site', 'password', 'accountLabel', 'url'].some(key => typeof data[key] === 'string')) {
    return normalizeEntries([data]);
  }
  return null;
}

function parseFriendlySite(prefix) {
  const value = prefix.trim();
  if (value.startsWith('"')) {
    try {
      return parseTextValue(value) || 'Untitled';
    } catch (error) {
      // An unmatched quote can be literal text in an older export.
      return value;
    }
  }
  // Do not tokenize and rejoin an ordinary site: that would discard quotes
  // and normalize meaningful whitespace.
  return value || 'Untitled';
}

function parseTextExport(text) {
  const trimmed = text.trim();
  if (!trimmed) return [];
  if (trimmed.startsWith('[') || trimmed.startsWith('{')) {
    try {
      const parsed = JSON.parse(trimmed);
      const jsonEntries = normalizeJsonEntries(parsed);
      if (jsonEntries) return jsonEntries;
    } catch (error) {
      // A plain-text site name can also begin with a bracket or brace.
    }
  }

  const imported = [];
  const skippedLines = [];
  let currentEntry = null;
  const lines = text.split(/\r?\n/);

  for (let lineIndex = 0; lineIndex < lines.length; lineIndex++) {
    const rawLine = lines[lineIndex];
    const line = rawLine.trim();
    if (!line || line.startsWith('#')) continue;
    const indented = /^\s/.test(rawLine);
    const arrowIndex = findArrowOutsideQuotes(line);
    const colonIndex = line.indexOf(':');
    const labelBeforeColon = colonIndex > 0 ? line.slice(0, colonIndex).trim() : '';

    try {
      const isContinuation = currentEntry && colonIndex > 0 &&
        (arrowIndex < 0 || colonIndex < arrowIndex) &&
        (indented || isKnownTextDetailLabel(labelBeforeColon));

      if (isContinuation) {
        const value = parseTextValue(line.slice(colonIndex + 1));
        applyTextDetail(currentEntry, labelBeforeColon, value);
        continue;
      }

      if (arrowIndex < 0) {
        // Also accept notebook-style "Site: password" lines. Unindented
        // unknown labels are entries, not details from the previous entry.
        if (colonIndex > 0) {
          const site = line.slice(0, colonIndex).trim();
          const password = parseTextValue(line.slice(colonIndex + 1));
          if (site && password) {
            currentEntry = makeTextEntry(site, password);
            imported.push(currentEntry);
          } else {
            skippedLines.push(lineIndex + 1);
          }
        } else {
          skippedLines.push(lineIndex + 1);
        }
        continue;
      }

      const prefix = line.slice(0, arrowIndex).trim();
      const password = parseTextValue(line.slice(arrowIndex + 2));
      let tokens;
      try {
        tokens = parsePrefixTokens(prefix);
      } catch (error) {
        if (prefix.includes('=')) throw error;
        // Preserve a literal unmatched quote in an older friendly site name.
        tokens = [{ value: prefix, quoted: false }];
      }
      if (!tokens.length) {
        skippedLines.push(lineIndex + 1);
        continue;
      }
      const entry = makeTextEntry('', password);
      const hasLegacyLabels = tokens.length > 1 && tokens.slice(1).some(token => token.value.includes('='));

      if (hasLegacyLabels) {
        // Backwards compatibility with "Site" "Email=value" -> "password".
        entry.site = tokens[0].value;
        const labels = tokens.slice(1);
        const labelValues = [];
        for (let index = 0; index < labels.length; index++) {
          let token = labels[index];
          if (!token.quoted && token.value.includes('=')) {
            const parts = [token.value];
            while (index + 1 < labels.length && !labels[index + 1].quoted && !labels[index + 1].value.includes('=')) {
              parts.push(labels[++index].value);
            }
            token = { ...token, value: parts.join(' ') };
          }
          labelValues.push(token.value);
        }
        labelValues.forEach(token => {
          const separator = token.indexOf('=');
          if (separator < 1) return;
          applyTextDetail(entry, token.slice(0, separator), token.slice(separator + 1));
        });
      } else {
        // Friendly format: preserve the site verbatim unless it was quoted.
        entry.site = parseFriendlySite(prefix);
      }
      if (!entry.site) {
        skippedLines.push(lineIndex + 1);
        continue;
      }
      imported.push(entry);
      currentEntry = entry;
    } catch (error) {
      // One malformed line should not discard other valid passwords.
      skippedLines.push(lineIndex + 1);
    }
  }

  const result = normalizeEntries(imported);
  result.skippedLines = skippedLines;
  return result;
}

// CSV IMPORT: password exports from other apps (Chrome, Bitwarden,
// KeePass, 1Password, LastPass...) are comma-separated rows with a
// header line. Common column names are mapped onto a card (name/url
// become site+URL, username/email become labels, password, notes,
// folder, TOTP); any other non-empty column is preserved as its own
// label so nothing in the file is silently lost.
const CSV_NAME_HEADERS = new Set(['name', 'title', 'site', 'sitename', 'app', 'appname', 'account', 'accountname', 'service', 'servicename', 'nameextra', 'itemname']);
const CSV_URL_HEADERS = new Set(['url', 'website', 'webpage', 'link', 'uri', 'loginuri', 'siteurl', 'websiteurl', 'loginurl', 'address', 'host', 'hostname', 'domain']);
const CSV_USERNAME_HEADERS = new Set(['username', 'loginname', 'loginusername', 'login', 'user', 'userid', 'loginid', 'usernameoremail', 'emailorusername']);
const CSV_EMAIL_HEADERS = new Set(['email', 'emailaddress', 'mail', 'loginemail']);
const CSV_PASSWORD_HEADERS = new Set(['password', 'pass', 'pwd', 'passcode', 'loginpassword']);
const CSV_NOTES_HEADERS = new Set(['notes', 'note', 'comment', 'comments', 'description', 'remark', 'remarks', 'memo']);
const CSV_FOLDER_HEADERS = new Set(['folder', 'group', 'category', 'collection']);
const CSV_TOTP_HEADERS = new Set(['totp', 'logintotp', 'otp', 'onetimepassword', 'authenticatorcode']);
const CSV_TYPE_HEADERS = new Set(['type', 'itemtype', 'kind', 'entrytype']);
const CSV_IGNORE_HEADERS = new Set(['uuid', 'id', 'favorite', 'isfavorite', 'favourite', 'reprompt', 'sharedfrom', 'httprealm', 'formaction', 'createdtime', 'creationtime', 'datemodified', 'datecreated', 'lastmodified', 'lastmodifiedtime', 'lastmodifieddate', 'lastusedtime', 'timesused', 'expirytime', 'disabled', 'archived', 'deleted', 'trash', 'sortorder', 'groupid', 'parentgroup', 'iconid', 'modifiedtime', 'timecreated', 'timeupdated', 'creationdate', 'modificationdate']);

function parseCsvRows(text, delimiter) {
  let source = String(text || '');
  if (source.charCodeAt(0) === 0xFEFF) source = source.slice(1);
  const rows = [];
  let row = [];
  let field = '';
  let inQuotes = false;
  for (let i = 0; i < source.length; i++) {
    const character = source[i];
    if (inQuotes) {
      if (character === '"') {
        if (source[i + 1] === '"') { field += '"'; i++; }
        else inQuotes = false;
      } else {
        field += character;
      }
      continue;
    }
    if (character === '"' && field === '') { inQuotes = true; continue; }
    if (character === delimiter) { row.push(field); field = ''; continue; }
    if (character === '\r' || character === '\n') {
      if (character === '\r' && source[i + 1] === '\n') i++;
      row.push(field);
      rows.push(row);
      row = [];
      field = '';
      continue;
    }
    field += character;
  }
  if (field !== '' || row.length) { row.push(field); rows.push(row); }
  return rows;
}

function detectCsvDelimiter(firstLine) {
  const candidates = [',', ';', '\t'];
  let best = ',';
  let bestCount = -1;
  candidates.forEach(candidate => {
    let count = 0;
    let inQuotes = false;
    for (const character of firstLine) {
      if (character === '"') inQuotes = !inQuotes;
      else if (!inQuotes && character === candidate) count++;
    }
    if (count > bestCount) { bestCount = count; best = candidate; }
  });
  return best;
}

function normalizeCsvHeader(value) {
  return String(value || '').trim().toLowerCase().replace(/[^a-z0-9]/g, '');
}

function csvSiteFromUrl(url) {
  const cleaned = String(url || '').trim().split(/\r?\n/)[0].trim();
  if (!cleaned) return '';
  try {
    const withProtocol = /^[a-z][a-z0-9+.-]*:\/\//i.test(cleaned) ? cleaned : 'https://' + cleaned;
    return new URL(withProtocol).hostname.replace(/^www\./i, '') || cleaned;
  } catch (e) {
    return cleaned.replace(/^https?:\/\//i, '').split('/')[0].replace(/^www\./i, '');
  }
}

function parseCsvExport(text) {
  const source = String(text || '');
  const firstLine = source.split(/\r?\n/).find(line => line.trim()) || '';
  if (!/[,;\t]/.test(firstLine)) return null;
  const delimiter = detectCsvDelimiter(firstLine);
  const rows = parseCsvRows(source, delimiter).filter(row => row.some(cell => String(cell).trim() !== ''));
  if (!rows.length) return null;
  const rawHeaders = rows[0].map(header => String(header).trim());
  const headers = rawHeaders.map(normalizeCsvHeader);
  const hasPassword = headers.some(header => CSV_PASSWORD_HEADERS.has(header));
  const hasIdentity = headers.some(header => CSV_NAME_HEADERS.has(header) || CSV_URL_HEADERS.has(header) || CSV_USERNAME_HEADERS.has(header) || CSV_EMAIL_HEADERS.has(header));
  if (!hasPassword || !hasIdentity || headers.length < 3) return null;

  const columnByHeader = new Map();
  headers.forEach((header, index) => {
    if (header && !columnByHeader.has(header)) columnByHeader.set(header, index);
  });
  const pickColumn = set => {
    for (const header of headers) {
      if (set.has(header)) return columnByHeader.get(header);
    }
    return -1;
  };
  const nameColumn = pickColumn(CSV_NAME_HEADERS);
  const urlColumn = pickColumn(CSV_URL_HEADERS);
  const usernameColumn = pickColumn(CSV_USERNAME_HEADERS);
  const emailColumn = pickColumn(CSV_EMAIL_HEADERS);
  const passwordColumn = pickColumn(CSV_PASSWORD_HEADERS);
  const notesColumn = pickColumn(CSV_NOTES_HEADERS);
  const folderColumn = pickColumn(CSV_FOLDER_HEADERS);
  const totpColumn = pickColumn(CSV_TOTP_HEADERS);
  const typeColumn = pickColumn(CSV_TYPE_HEADERS);
  const mappedColumns = new Set([nameColumn, urlColumn, usernameColumn, emailColumn, passwordColumn, notesColumn, folderColumn, totpColumn, typeColumn].filter(column => column >= 0));
  const cell = (row, column) => column >= 0 && column < row.length && row[column] !== undefined ? String(row[column]) : '';

  const entries = [];
  const skippedLines = [];
  rows.slice(1).forEach((row, rowIndex) => {
    const lineNumber = rowIndex + 2;
    try {
      const type = cell(row, typeColumn).trim().toLowerCase();
      if (type && type !== 'login' && type !== 'password') { skippedLines.push(lineNumber); return; }
      const password = cell(row, passwordColumn);
      if (!password) { skippedLines.push(lineNumber); return; }
      const rawUrl = cell(row, urlColumn).trim().split(/\r?\n/).map(value => value.trim()).filter(Boolean)[0] || '';
      const site = cell(row, nameColumn).trim() || csvSiteFromUrl(rawUrl) || 'Untitled';
      const fields = [];
      const username = cell(row, usernameColumn).trim();
      const email = cell(row, emailColumn).trim();
      if (username) fields.push({ label: 'Username', value: username });
      if (email && email !== username) fields.push({ label: 'Email', value: email });
      const folder = cell(row, folderColumn).trim();
      if (folder) fields.push({ label: headers[folderColumn] === 'category' ? 'Category' : 'Folder', value: folder });
      const totp = cell(row, totpColumn).trim();
      if (totp) fields.push({ label: 'TOTP', value: totp });
      row.forEach((value, columnIndex) => {
        if (mappedColumns.has(columnIndex)) return;
        const header = headers[columnIndex];
        if (!header || CSV_IGNORE_HEADERS.has(header)) return;
        const trimmed = String(value).trim();
        if (trimmed) fields.push({ label: rawHeaders[columnIndex] || 'Field', value: trimmed });
      });
      entries.push({
        site,
        url: rawUrl,
        password,
        accountLabel: '',
        fields,
        accounts: [{ label: '', password, fields }],
        notes: cell(row, notesColumn).trim(),
        updated: Date.now()
      });
    } catch (error) {
      skippedLines.push(lineNumber);
    }
  });
  const result = normalizeEntries(entries);
  result.skippedLines = skippedLines;
  return result;
}

function parseImportPayload(text) {
  const trimmed = String(text || '').replace(/^\uFEFF/, '').trim();
  try {
    const data = JSON.parse(trimmed);
    if (data && data.format === '.txt-encrypted') return { encrypted: true, record: data };
    const jsonEntries = normalizeJsonEntries(data);
    if (jsonEntries) return { encrypted: false, entries: jsonEntries };
  } catch (error) {
    // Plain text and CSV exports are handled below.
  }
  const csvEntries = parseCsvExport(text);
  if (csvEntries) return { encrypted: false, entries: csvEntries, csv: true };
  return { encrypted: false, text };
}

async function decryptExportText(record, password) {
  if (!record.salt || !record.iv || !record.ciphertext || !record.iterations) throw new Error('Invalid encrypted export');
  const key = await deriveVaultKey(password, base64ToBytes(record.salt), record.iterations);
  const decrypted = await window.crypto.subtle.decrypt(
    { name: 'AES-GCM', iv: base64ToBytes(record.iv) },
    key,
    base64ToBytes(record.ciphertext)
  );
  const payload = JSON.parse(textDecoder.decode(decrypted));
  if (typeof payload.text !== 'string') throw new Error('Invalid export payload');
  return payload.text;
}

function downloadExport(content, filename) {
  const link = document.createElement('a');
  link.href = makeLocalTextUrl(content);
  link.setAttribute('download', filename);
  document.body.appendChild(link);
  link.click();
  link.remove();
}

async function exportVault() {
  if (!vaultUnlocked) return;
  clearFeatureError('exportError');
  const selectedType = document.querySelector('input[name="exportType"]:checked');
  if (!selectedType) return;
  const type = selectedType.value;
  const encrypted = type === 'encrypted';
  const password = byId('exportPassword').value;
  if (encrypted && password.length < 8) {
    showFeatureError('exportError', 'Use at least 8 characters for the export password.');
    return;
  }
  const button = byId('exportConfirmBtn');
  button.disabled = true;
  try {
    const text = buildTextExport(entries);
    let content = text;
    let filename = 'txt-passwords.txt';
    if (type === 'csv') {
      content = buildCsvExport(entries);
      filename = 'txt-passwords.csv';
    } else if (encrypted) {
      if (!cryptoAvailable()) throw new Error('Encryption unavailable');
      const salt = window.crypto.getRandomValues(new Uint8Array(16));
      const key = await deriveVaultKey(password, salt, PBKDF2_ITERATIONS);
      const encryptedPayload = await encryptEntries({ text }, key);
      content = JSON.stringify({
        format: '.txt-encrypted',
        version: 1,
        salt: bytesToBase64(salt),
        iterations: PBKDF2_ITERATIONS,
        ...encryptedPayload
      });
      filename = 'txt-passwords-encrypted.txt';
    }
    currentExport = { content, filename, dataUrl: null };
    prepareExportDownload(content, filename);
    byId('exportOutputLabel').textContent = 'Export text — copy or download';
    byId('exportCopyHint').textContent = 'The file is created locally on your device — no online storage. If your preview blocks Download, use Copy text and save the pasted text as a .txt file.';
    byId('exportCopyBtn').disabled = false;
    byId('exportOutput').value = content;
    byId('exportOutputWrap').classList.remove('hidden');
    if (hasNativeFileBridge()) {
      // Android's Download file button opens the local Save File picker.
      showToast('Export ready — tap Download file to save it locally');
    } else {
      try {
        downloadExport(content, filename);
      } catch (downloadError) {
        // The visible text remains available when a preview blocks downloads.
      }
      showToast('Export ready — download it or copy the text');
    }
  } catch (error) {
    showFeatureError('exportError', 'Could not create the export. Please try again.');
  } finally {
    button.disabled = false;
  }
}

function selectExportText(showMessage = true) {
  if (!currentExport) return;
  const output = byId('exportOutput');
  output.focus();
  output.select();
  try {
    output.setSelectionRange(0, output.value.length);
  } catch (error) {
    // select() above is sufficient in browsers without setSelectionRange.
  }
  if (showMessage) showToast('Text selected — use your device Copy option');
}

async function copyExportText() {
  if (!currentExport) return;
  const output = byId('exportOutput');
  output.focus();
  output.select();
  let copied = false;
  try {
    if (navigator.clipboard && window.isSecureContext) {
      await navigator.clipboard.writeText(currentExport.content);
      copied = true;
    }
  } catch (error) {
    // Try the selection-based fallback below.
  }
  if (!copied) {
    try {
      copied = !!(document.execCommand && document.execCommand('copy'));
    } catch (error) {
      copied = false;
    }
  }
  if (copied) {
    showToast('Export text copied');
  } else {
    selectExportText(false);
    showToast('Text selected — tap Copy in your device menu');
  }
}

async function downloadCurrentExport(event) {
  if (!currentExport) {
    if (event) event.preventDefault();
    showToast('Create an export first, or copy the text instead');
    return;
  }

  if (hasNativeFileBridge()) {
    if (event) event.preventDefault();
    try {
      window.AndroidVault.saveTextFile(currentExport.filename, currentExport.content);
    } catch (error) {
      showToast('File picker unavailable — use Copy text');
    }
    return;
  }

  const downloadLink = byId('exportDownloadBtn');
  const supportsDownload = typeof downloadLink.download === 'string' && downloadLink.hasAttribute('download');
  const inPreview = window.self !== window.top;
  const onAndroid = /Android/i.test(navigator.userAgent || '');
  const hasSavePicker = typeof window.showSaveFilePicker === 'function';
  if (supportsDownload && currentExport.dataUrl && !inPreview && !hasSavePicker) {
    // Let a normal browser handle the local data URL directly.
    showToast('Download requested — if blocked, use Copy text');
    return;
  }

  let fallbackDownloadNeeded = !supportsDownload;
  if (hasSavePicker) {
    if (event) event.preventDefault();
    fallbackDownloadNeeded = true;
    try {
      const handle = await window.showSaveFilePicker({ suggestedName: currentExport.filename });
      const writable = await handle.createWritable();
      await writable.write(currentExport.content);
      await writable.close();
      showToast('File saved locally');
      return;
    } catch (error) {
      if (error && error.name === 'AbortError') return;
    }
  }

  if ((inPreview || onAndroid) && typeof navigator.share === 'function') {
    if (event) event.preventDefault();
    fallbackDownloadNeeded = true;
    try {
      const file = new File([currentExport.content], currentExport.filename, {
        type: 'text/plain;charset=utf-8'
      });
      const canShare = !navigator.canShare || navigator.canShare({ files: [file] });
      if (canShare) {
        await navigator.share({ files: [file], title: currentExport.filename });
        showToast('Share sheet opened — choose Save to Files or a text editor');
        return;
      }
    } catch (error) {
      if (error && error.name === 'AbortError') return;
    }
  }

  if (fallbackDownloadNeeded) {
    try {
      downloadExport(currentExport.content, currentExport.filename);
    } catch (error) {
      // Copy text remains available below.
    }
  }
  if (!currentExport.dataUrl && !fallbackDownloadNeeded) {
    if (event) event.preventDefault();
    showToast('Copy text and paste into a text editor instead');
    return;
  }
  showToast('Download requested — if blocked, use Copy text');
}

function readFileWithReader(file) {
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onload = () => resolve(String(reader.result || ''));
    reader.onerror = () => reject(reader.error || new Error('File read failed'));
    reader.readAsText(file);
  });
}

async function readFileText(file) {
  if (!file) throw new Error('No file selected');
  if (typeof file.text === 'function') {
    try {
      const text = await file.text();
      if (text) return String(text);
    } catch (error) {
      // Some Android WebViews expose File.text() but reject content:// files.
      // FileReader below handles those files as well as older browsers.
    }
  }
  return readFileWithReader(file);
}

function loadImportFile(file) {
  if (importFileLoad && importFileLoad.file === file) return importFileLoad.promise;
  const promise = readFileText(file).then(text => ({
    kind: 'text',
    file,
    text: String(text || '').replace(/^\uFEFF/, '')
  }));
  importFileLoad = { file, promise };
  const clear = () => {
    if (importFileLoad && importFileLoad.promise === promise) importFileLoad = null;
  };
  promise.then(clear, clear);
  return promise;
}

function updateImportSource(text = byId('importText').value, showErrors = false) {
  clearFeatureError('importError');
  const source = String(text || '');
  if (!source.trim()) {
    pendingImport = null;
    byId('importPasswordWrap').classList.add('hidden');
    byId('importInfo').textContent = 'Paste export text or choose a .txt, .json or .csv file — the chooser can browse every folder on your phone. Text accepts Site -> password or Site: password; CSV files use columns such as name,url,username,password.';
    return;
  }
  try {
    const payload = parseImportPayload(source);
    pendingImport = { kind: 'text', rawText: source, payload };
    byId('importPasswordWrap').classList.toggle('hidden', !payload.encrypted);
    byId('importInfo').textContent = payload.encrypted
      ? 'Encrypted .txt loaded. Enter its export password, then tap Import passwords.'
      : payload.csv
        ? 'CSV passwords loaded. Tap Import passwords to add them to your vault.'
        : 'Readable text loaded. Tap Import passwords to add the entries to your vault.';
  } catch (error) {
    pendingImport = null;
    byId('importPasswordWrap').classList.add('hidden');
    if (showErrors) showFeatureError('importError', 'Could not read that export text.');
  }
}

async function handleImportFile() {
  if (!vaultUnlocked) return;
  clearFeatureError('importError');
  const file = byId('importFile').files[0];
  if (!file) return;
  const request = ++importFileRequest;
  pendingImport = null;
  byId('importText').value = '';
  byId('importPassword').value = '';
  byId('importPasswordWrap').classList.add('hidden');
  try {
    const loaded = await loadImportFile(file);
    if (request !== importFileRequest) return;
    byId('importText').value = loaded.text;
    updateImportSource(loaded.text, true);
    if (pendingImport) {
      pendingImport.kind = 'text';
      pendingImport.file = file;
    }
  } catch (error) {
    if (request !== importFileRequest) return;
    pendingImport = null;
    showFeatureError('importError', 'Could not read that file. Choose a .txt, .json or .csv export, or paste its text below.');
  }
}

async function importVault() {
  if (!vaultUnlocked) return;
  clearFeatureError('importError');
  const button = byId('importConfirmBtn');
  const selectedFile = byId('importFile').files && byId('importFile').files[0];
  let source = byId('importText').value;
  const request = importFileRequest;

  try {
    if (selectedFile) {
      // A selected file is authoritative. Manual textarea edits clear the
      // file input, so they cannot be overwritten by this path.
      let loaded;
      try {
        loaded = pendingImport && pendingImport.file === selectedFile
          ? pendingImport
          : await loadImportFile(selectedFile);
      } catch (error) {
        if (request === importFileRequest) showFeatureError('importError', 'Could not read the selected file. Choose it again or paste its text.');
        return;
      }
      if (request !== importFileRequest) return;
      source = loaded.text || loaded.rawText || '';
      byId('importText').value = source;
      updateImportSource(source, true);
      if (pendingImport) {
        pendingImport.kind = 'text';
        pendingImport.file = selectedFile;
      }
    } else if (!source.trim() && pendingImport && pendingImport.rawText) {
      source = pendingImport.rawText;
    }

    if (!source.trim()) {
      showFeatureError('importError', selectedFile
        ? 'The selected file is empty. Choose a non-empty export or paste export text.'
        : 'Choose an export file or paste export text first.');
      return;
    }

    button.disabled = true;
    const payload = parseImportPayload(source);
    pendingImport = { kind: 'text', rawText: source, payload };
    if (selectedFile) pendingImport.file = selectedFile;
    byId('importPasswordWrap').classList.toggle('hidden', !payload.encrypted);

    let imported;
    if (payload.encrypted) {
      const password = byId('importPassword').value;
      if (!password) {
        showFeatureError('importError', 'Enter the export password.');
        return;
      }
      if (!cryptoAvailable()) throw new Error('Decryption unavailable');
      const text = await decryptExportText(payload.record, password);
      if (request !== importFileRequest) return;
      imported = parseTextExport(text);
    } else if (payload.entries) {
      imported = payload.entries;
    } else {
      imported = parseTextExport(payload.text);
    }

    if (request !== importFileRequest) return;
    const skippedCount = imported.skippedLines ? imported.skippedLines.length : 0;
    if (!imported.length) {
      showFeatureError('importError', `No passwords were found in that file or text.${skippedCount ? ` ${skippedCount} line${skippedCount === 1 ? '' : 's'} could not be read.` : ''} Use Site -> password, Site: password, or a CSV with name,url,username,password columns.`);
      return;
    }
    const previousEntries = entries;
    const newEntries = imported.map(entry => ({ ...entry, id: `${Date.now()}-${Math.random()}` }));
    entries = [...newEntries, ...entries];
    try {
      await save();
    } catch (error) {
      entries = previousEntries;
      throw error;
    }
    closeFeatureModal('importModal');
    pendingImport = null;
    byId('importText').value = '';
    byId('importFile').value = '';
    byId('importPassword').value = '';
    byId('importPasswordWrap').classList.add('hidden');
    byId('searchInput').value = '';
    render();
    showToast(`Imported ${newEntries.length} password${newEntries.length === 1 ? '' : 's'}${skippedCount ? `; ${skippedCount} unreadable line${skippedCount === 1 ? '' : 's'} skipped` : ''}`);
  } catch (error) {
    if (request !== importFileRequest) return;
    showFeatureError('importError', 'Could not import this export. Check the text and export password.');
  } finally {
    button.disabled = false;
  }
}

async function writeEncryptedRecord(items, password) {
  const salt = window.crypto.getRandomValues(new Uint8Array(16));
  const key = await deriveVaultKey(password, salt, PBKDF2_ITERATIONS);
  const encrypted = await encryptEntries(items, key);
  const record = {
    version: VAULT_VERSION,
    mode: 'encrypted',
    salt: bytesToBase64(salt),
    iterations: PBKDF2_ITERATIONS,
    ...encrypted
  };
  localStorage.setItem(VAULT_STORAGE_KEY, JSON.stringify(record));
  localStorage.removeItem(LEGACY_STORAGE_KEY);
  return { key, salt };
}

async function confirmSecurityChange() {
  if (!vaultUnlocked) return;
  const mode = securityMode;
  clearFeatureError('securityError');
  const current = byId('currentMasterPassword').value;
  const next = byId('newMasterPassword').value;
  const confirmation = byId('confirmNewMasterPassword').value;
  if (mode !== 'set' && !current) {
    showFeatureError('securityError', 'Enter your current master password.');
    return;
  }
  if (mode !== 'remove') {
    if (next.length < 8) {
      showFeatureError('securityError', 'Use at least 8 characters for the new master password.');
      return;
    }
    if (next !== confirmation) {
      showFeatureError('securityError', 'The new master passwords do not match.');
      return;
    }
  }
  const button = byId('securityConfirmBtn');
  button.disabled = true;
  try {
    let verifiedEntries = entries;
    if (mode !== 'set') {
      const unlocked = await decryptVault(current);
      verifiedEntries = unlocked.entries;
    }
    if (mode === 'remove') {
      localStorage.setItem(VAULT_STORAGE_KEY, JSON.stringify({
        version: VAULT_VERSION,
        mode: 'plain',
        entries: verifiedEntries
      }));
      entries = verifiedEntries;
      vaultMode = 'plain';
      vaultKey = null;
      vaultSalt = null;
      vaultUnlocked = true;
      localStorage.removeItem(SESSION_INVALID_KEY);
      clearSession();
      disableFingerprintUnlock(false);
      closeFeatureModal('securityModal');
      showApp();
      saveSession(null);
      showToast('Master password removed — entries are now unencrypted');
    } else {
      const { key, salt } = await writeEncryptedRecord(verifiedEntries, next);
      entries = verifiedEntries;
      vaultMode = 'encrypted';
      vaultKey = key;
      vaultSalt = salt;
      vaultIterations = PBKDF2_ITERATIONS;
      vaultUnlocked = true;
      localStorage.removeItem(SESSION_INVALID_KEY);
      clearSession();
      saveSession(null);
      // The sealed fingerprint credential held the old password (or
      // the plain-vault sentinel); wipe it so a stale credential can
      // never be offered on the lock screen again.
      disableFingerprintUnlock(false);
      closeFeatureModal('securityModal');
      showApp();
      showToast(mode === 'set' ? 'Master password set' : 'Master password changed');
    }
    updateSecurityButtons();
  } catch (error) {
    showFeatureError('securityError', mode === 'set'
      ? 'Could not set the master password. Please try again.'
      : 'Incorrect current master password or could not update the vault.');
  } finally {
    button.disabled = false;
  }
}

const IDLE_TIMEOUT_MINUTE_LABELS = {
  '0': 'Immediately',
  '60000': '1 minute',
  '300000': '5 minutes',
  '900000': '15 minutes',
  '1800000': '30 minutes',
  'never': 'Never'
};

function applySecureWindow(enabled) {
  if (window.AndroidVault && typeof window.AndroidVault.setSecureWindow === 'function') {
    try { window.AndroidVault.setSecureWindow(enabled); } catch (e) {}
  }
}

function initializeVaultSettings() {
  const idleSelect = byId('idleTimeoutSelect');
  if (idleSelect) idleSelect.value = idleTimeoutStorageValue(VAULT_IDLE_TIMEOUT);
  syncCustomSelect('idleTimeoutSelect');
  const secureBox = byId('secureWindowCheckbox');
  let secureEnabled = false;
  try { secureEnabled = localStorage.getItem('.txt_secure_window') === '1'; } catch (e) {}
  if (secureBox) secureBox.checked = secureEnabled;
  if (secureEnabled) applySecureWindow(true);
  const fingerprintBox = byId('fingerprintToggle');
  let fingerprintOn = fingerprintEnabledInStorage();
  if (fingerprintOn) {
    let usable = false;
    try {
      const bridge = window.AndroidVault;
      usable = !!bridge && typeof bridge.hasFingerprintUnlock === 'function' && bridge.hasFingerprintUnlock();
    } catch (e) {}
    if (!usable) {
      setFingerprintEnabledPref(false);
      fingerprintOn = false;
    }
  }
  if (fingerprintBox) fingerprintBox.checked = fingerprintOn;
  updateAutofillSettingVisibility();
}

// SIDEBAR AND DIALOG EVENTS
byId('menuBtn').addEventListener('click', openSidebar);
byId('closeSidebarBtn').addEventListener('click', closeSidebar);
byId('sidebarOverlay').addEventListener('click', closeSidebar);
byId('sidebarImportBtn').addEventListener('click', openImportModal);
byId('sidebarExportBtn').addEventListener('click', openExportModal);
byId('sidebarChangePasswordBtn').addEventListener('click', () => openSecurityModal('change'));
byId('sidebarRemovePasswordBtn').addEventListener('click', () => openSecurityModal('remove'));
byId('idleTimeoutSelect').addEventListener('change', event => {
  const raw = event.target.value;
  const value = raw === 'never' ? Infinity : parseInt(raw, 10);
  if (raw !== 'never' && IDLE_TIMEOUT_OPTIONS.indexOf(value) < 0) {
    event.target.value = idleTimeoutStorageValue(VAULT_IDLE_TIMEOUT);
    syncCustomSelect('idleTimeoutSelect');
    return;
  }
  VAULT_IDLE_TIMEOUT = value;
  try { localStorage.setItem(IDLE_TIMEOUT_STORAGE_KEY, idleTimeoutStorageValue(value)); } catch (e) {}
  scheduleIdleLock();
  showToast(`Auto-lock set to ${IDLE_TIMEOUT_MINUTE_LABELS[idleTimeoutStorageValue(value)]}`);
});
byId('secureWindowCheckbox').addEventListener('change', event => {
  const enabled = event.target.checked;
  try { localStorage.setItem('.txt_secure_window', enabled ? '1' : '0'); } catch (e) {}
  applySecureWindow(enabled);
  showToast(enabled ? 'Screenshot blocking on' : 'Screenshot blocking off');
});
byId('fingerprintToggle').addEventListener('change', event => {
  if (!event.target.checked) {
    disableFingerprintUnlock(true);
    return;
  }
  if (vaultMode !== 'encrypted') {
    event.target.checked = false;
    showToast('Set a master password first');
    return;
  }
  const bridge = window.AndroidVault;
  if (!bridge || typeof bridge.biometricAvailable !== 'function' || !bridge.biometricAvailable()) {
    event.target.checked = false;
    showToast('Fingerprint unlock is not available on this phone');
    return;
  }
  event.target.checked = false;
  openFingerprintModal();
});
byId('fingerprintConfirmBtn').addEventListener('click', confirmFingerprintEnable);
byId('autofillToggle').addEventListener('change', event => {
  if (!event.target.checked) {
    setAutofillEnabled(false, true);
    return;
  }
  if (!autofillBridge()) {
    event.target.checked = false;
    showToast('Autofill is not available on this phone');
    return;
  }
  setAutofillEnabled(true, true);
});
byId('openAutofillSettingsBtn').addEventListener('click', () => {
  const bridge = window.AndroidVault;
  if (bridge && typeof bridge.openAutofillSettings === 'function') {
    try { bridge.openAutofillSettings(); } catch (e) {}
  }
});
byId('openChromeAutofillSettingsBtn').addEventListener('click', () => {
  const bridge = window.AndroidVault;
  if (bridge && typeof bridge.openChromeAutofillSettings === 'function') {
    try { bridge.openChromeAutofillSettings(); } catch (e) {}
  }
});
byId('openGeneratorTabBtn').addEventListener('click', openGeneratorTab);
byId('generatorBackBtn').addEventListener('click', closeGeneratorTab);
byId('genGenerateBtn').addEventListener('click', generateSidebarPassword);
byId('genCopyPasswordBtn').addEventListener('click', () => copyText(sidebarGeneratedPassword));
byId('genAddPasswordBtn').addEventListener('click', addSidebarPasswordToForm);
byId('genPasswordReference').addEventListener('input', () => { invalidateSidebarGeneratedPassword(); });
byId('genPasswordStrength').addEventListener('change', () => { invalidateSidebarGeneratedPassword(); });
document.querySelectorAll('[data-close]').forEach(button => {
  button.addEventListener('click', () => closeFeatureModal(button.dataset.close));
});
['exportModal', 'importModal', 'securityModal'].forEach(id => {
  byId(id).addEventListener('click', event => {
    if (event.target.id === id) closeFeatureModal(id);
  });
});
document.querySelectorAll('input[name="exportType"]').forEach(input => input.addEventListener('change', updateExportChoice));
byId('exportConfirmBtn').addEventListener('click', exportVault);
byId('exportCopyBtn').addEventListener('click', copyExportText);
byId('exportDownloadBtn').addEventListener('click', downloadCurrentExport);
byId('importFile').addEventListener('change', handleImportFile);
byId('importText').addEventListener('input', () => {
  // Pasting or editing text explicitly chooses text over a previously
  // selected file.
  importFileRequest++;
  importFileLoad = null;
  pendingImport = null;
  byId('importFile').value = '';
  updateImportSource();
});
byId('importConfirmBtn').addEventListener('click', importVault);
byId('securityConfirmBtn').addEventListener('click', confirmSecurityChange);
byId('noMasterCheckbox').addEventListener('change', updateNoMasterChoice);

bindAuthShowButton('exportShowBtn', 'exportPassword');
bindAuthShowButton('importShowBtn', 'importPassword');
bindAuthShowButton('currentMasterShowBtn', 'currentMasterPassword');
bindAuthShowButton('newMasterShowBtn', 'newMasterPassword');
bindAuthShowButton('fingerprintShowBtn', 'fingerprintConfirmPassword');
bindAuthShowButton('confirmNewMasterShowBtn', 'confirmNewMasterPassword');

document.addEventListener('keydown', event => {
  if (event.key === 'Escape') {
    if (document.querySelector('[data-custom-select].open')) { closeCustomSelects(); return; }
    closeSidebar();
    ['exportModal', 'importModal', 'securityModal', 'reuseModal', 'fingerprintModal'].forEach(closeFeatureModal);
    if (!byId('generatorTab').classList.contains('hidden')) closeGeneratorTab();
  }
});

initCustomSelects();
updateSecurityButtons();
initializeVaultSettings();
