// Sidebar, password management, and portable vault import/export.
let pendingImport = null;
let importFileLoad = null;
let importFileRequest = 0;
let securityMode = 'change';
let currentExport = null;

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

function openSidebar() {
  if (!vaultUnlocked) return;
  byId('sidebar').classList.remove('hidden');
  byId('sidebarOverlay').classList.remove('hidden');
  byId('menuBtn').setAttribute('aria-expanded', 'true');
}

function closeSidebar() {
  byId('sidebar').classList.add('hidden');
  byId('sidebarOverlay').classList.add('hidden');
  byId('menuBtn').setAttribute('aria-expanded', 'false');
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

function hasNativeBinaryFileBridge() {
  return Boolean(window.AndroidVault && typeof window.AndroidVault.saveBinaryFile === 'function');
}

function isBlobContent(content) {
  return typeof Blob !== 'undefined' && content instanceof Blob;
}

function isBinaryExport() {
  return Boolean(currentExport && (currentExport.kind === 'zip' || isBlobContent(currentExport.content)));
}

function resetExportResult() {
  if (currentExport && currentExport.url && typeof URL.revokeObjectURL === 'function') {
    URL.revokeObjectURL(currentExport.url);
  }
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
  currentExport.dataUrl = null;
  currentExport.url = null;
  try {
    if (isBlobContent(content)) {
      // ZIP data stays binary and is downloaded from a local Blob URL.
      if (typeof URL.createObjectURL === 'function') currentExport.url = URL.createObjectURL(content);
    } else {
      // Text exports remain small, local data URLs with no network request.
      currentExport.dataUrl = makeLocalTextUrl(content);
    }
  } catch (error) {
    try {
      const blob = isBlobContent(content) ? content : new Blob([content], { type: 'text/plain;charset=utf-8' });
      currentExport.url = URL.createObjectURL(blob);
    } catch (blobError) {
      currentExport.url = null;
    }
  }
  link.href = currentExport.dataUrl || currentExport.url || '#';
  link.setAttribute('download', filename);
  link.removeAttribute('aria-disabled');
}

function resetVaultFeatures() {
  importFileRequest++;
  importFileLoad = null;
  closeSidebar();
  ['exportModal', 'importModal', 'securityModal'].forEach(closeFeatureModal);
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
  const decrypted = document.querySelector('input[name="exportType"][value="decrypted"]');
  decrypted.checked = true;
  updateExportChoice();
  byId('exportModal').classList.remove('hidden');
}

function updateExportChoice() {
  if (currentExport) resetExportResult();
  const type = document.querySelector('input[name="exportType"]:checked').value;
  const encrypted = type === 'encrypted' || type === 'encryptedZip';
  byId('exportPasswordWrap').classList.toggle('hidden', !encrypted);
  byId('exportInfo').textContent = type === 'encryptedZip'
    ? 'Encrypted ZIP: AES-256 password protection with passwords.txt inside. Use an AES-capable ZIP app such as 7-Zip to open it elsewhere.'
    : type === 'encrypted'
      ? 'Encrypted .txt: protected with your export password and only for this app. The readable text inside uses Site -> password with indented details.'
      : 'Decrypted .txt: Site -> password, with optional indented Account, Email, Username, and Notes lines. Create the export, then Copy text or Download file.';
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
  byId('importInfo').textContent = 'Choose a readable .txt/.json file, an encrypted .txt, or a .zip. ZIPs can be password-protected; enter their password when asked.';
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
  if (['account', 'account label', 'accountlabel', 'accounttype', 'account type', 'category'].includes(normalizedLabel)) {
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
  return ['account', 'account label', 'accountlabel', 'accounttype', 'account type', 'category', 'url', 'notes', 'note', 'email', 'username', 'phone', 'phone number'].includes(normalized);
}

function makeTextEntry(site, password) {
  return { site, accountLabel: '', url: '', password, fields: [], notes: '', updated: Date.now() };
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

function parseImportPayload(text) {
  const trimmed = String(text || '').replace(/^\uFEFF/, '').trim();
  try {
    const data = JSON.parse(trimmed);
    if (data && data.format === '.txt-encrypted') return { encrypted: true, record: data };
    const jsonEntries = normalizeJsonEntries(data);
    if (jsonEntries) return { encrypted: false, entries: jsonEntries };
  } catch (error) {
    // Plain text exports are parsed line by line below.
  }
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
  let url = currentExport && (currentExport.dataUrl || currentExport.url);
  let temporaryUrl = false;
  if (!url) {
    try {
      const blob = isBlobContent(content)
        ? content
        : new Blob([content], { type: 'text/plain;charset=utf-8' });
      url = URL.createObjectURL(blob);
      temporaryUrl = true;
    } catch (error) {
      if (isBlobContent(content)) throw error;
      url = makeLocalTextUrl(content);
    }
  }
  const link = document.createElement('a');
  link.href = url;
  link.setAttribute('download', filename);
  document.body.appendChild(link);
  link.click();
  link.remove();
  if (temporaryUrl) setTimeout(() => URL.revokeObjectURL(url), 1000);
}

async function exportVault() {
  if (!vaultUnlocked) return;
  clearFeatureError('exportError');
  const selectedType = document.querySelector('input[name="exportType"]:checked');
  if (!selectedType) return;
  const type = selectedType.value;
  const zip = type === 'encryptedZip';
  const encrypted = type === 'encrypted' || zip;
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
    let kind = 'text';
    let mimeType = 'text/plain;charset=utf-8';
    if (zip) {
      if (!cryptoAvailable()) throw new Error('Encryption unavailable');
      content = await createEncryptedZip(text, password);
      filename = 'txt-passwords-encrypted.zip';
      kind = 'zip';
      mimeType = 'application/zip';
    } else if (type === 'encrypted') {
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
    if (currentExport && currentExport.url && typeof URL.revokeObjectURL === 'function') {
      URL.revokeObjectURL(currentExport.url);
    }
    currentExport = { content, filename, url: null, dataUrl: null, kind, mimeType };
    prepareExportDownload(content, filename);
    byId('exportOutputLabel').textContent = zip ? 'ZIP export — download file' : 'Export text — copy or download';
    byId('exportCopyHint').textContent = zip
      ? 'The ZIP is created locally. Download it and open it with an AES-capable app such as 7-Zip; its password is required.'
      : 'The file is created locally on your device — no online storage. If your preview blocks Download, use Copy text and save the pasted text as a .txt file.';
    byId('exportCopyBtn').disabled = zip;
    byId('exportOutput').value = zip
      ? 'Password-protected ZIP created. Use Download file to save it.'
      : content;
    byId('exportOutputWrap').classList.remove('hidden');
    const nativeSave = zip ? hasNativeBinaryFileBridge() : hasNativeFileBridge();
    if (nativeSave) {
      // Android's Download file button opens the local Save File picker.
      // Do not launch a second, automatic WebView download here.
      showToast('Export ready — tap Download file to save it locally');
    } else {
      try {
        downloadExport(content, filename);
      } catch (downloadError) {
        // The visible status/text is a preview-safe fallback.
      }
      showToast(zip ? 'Export ready — download the ZIP file' : 'Export ready — download it or copy the text');
    }
  } catch (error) {
    showFeatureError('exportError', error && error.message === 'ZIP support unavailable'
      ? 'ZIP support is unavailable in this browser. Encrypted .txt export is still available.'
      : 'Could not create the export. Please try again.');
  } finally {
    button.disabled = false;
  }
}

function selectExportText(showMessage = true) {
  if (!currentExport) return;
  if (isBinaryExport()) {
    if (showMessage) showToast('ZIP export is binary — use Download file');
    return;
  }
  const output = byId('exportOutput');
  output.focus();
  output.select();
  try {
    output.setSelectionRange(0, output.value.length);
  } catch (error) {
    // select() above is sufficient on browsers without setSelectionRange.
  }
  if (showMessage) showToast('Text selected — use your device Copy option');
}

async function copyExportText() {
  if (!currentExport) return;
  if (isBinaryExport()) {
    showToast('ZIP export is binary — use Download file');
    return;
  }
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

  const binary = isBinaryExport();
  if ((!binary && hasNativeFileBridge()) || (binary && hasNativeBinaryFileBridge())) {
    if (event) event.preventDefault();
    try {
      if (binary) {
        const base64 = await blobToBase64(currentExport.content);
        window.AndroidVault.saveBinaryFile(currentExport.filename, base64);
      } else {
        window.AndroidVault.saveTextFile(currentExport.filename, currentExport.content);
      }
      return;
    } catch (error) {
      showToast(binary ? 'File picker unavailable — try Download file again' : 'File picker unavailable — use Copy text');
      return;
    }
  }

  const downloadLink = byId('exportDownloadBtn');
  const supportsDownload = typeof downloadLink.download === 'string' && downloadLink.hasAttribute('download');
  const inPreview = window.self !== window.top;
  const onAndroid = /Android/i.test(navigator.userAgent || '');
  const hasSavePicker = typeof window.showSaveFilePicker === 'function';
  const hasLocalFile = Boolean(currentExport.dataUrl || currentExport.url);
  if (supportsDownload && hasLocalFile && !inPreview && !hasSavePicker) {
    // Let a normal browser handle the local data/Blob URL directly. No
    // network request or online storage is involved.
    showToast(binary ? 'Download requested — if blocked, try again' : 'Download requested — if blocked, use Copy text');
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
        type: currentExport.mimeType || (binary ? 'application/zip' : 'text/plain')
      });
      const canShare = !navigator.canShare || navigator.canShare({ files: [file] });
      if (canShare) {
        await navigator.share({ files: [file], title: currentExport.filename });
        showToast(binary ? 'Share sheet opened — choose Save to Files' : 'Share sheet opened — choose Save to Files or a text editor');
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
  if (!currentExport.url && !currentExport.dataUrl && !fallbackDownloadNeeded) {
    if (event) event.preventDefault();
    showToast(binary ? 'Download the ZIP file instead' : 'Copy text and paste into a text editor instead');
    return;
  }
  showToast(binary ? 'Download requested — if blocked, try again' : 'Download requested — if blocked, use Copy text');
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

function readFileBytesWithReader(file) {
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onload = () => resolve(new Uint8Array(reader.result));
    reader.onerror = () => reject(reader.error || new Error('File read failed'));
    reader.readAsArrayBuffer(file);
  });
}

async function readFileBytes(file) {
  if (!file) throw new Error('No file selected');
  if (typeof file.arrayBuffer === 'function') {
    try {
      const buffer = await file.arrayBuffer();
      if (buffer) return new Uint8Array(buffer);
    } catch (error) {
      // Use FileReader for content:// files that reject arrayBuffer().
    }
  }
  return readFileBytesWithReader(file);
}

function isZipFile(file, bytes) {
  const name = String(file && file.name || '').toLowerCase();
  const type = String(file && file.type || '').toLowerCase();
  if (name.endsWith('.zip') || type === 'application/zip' || type === 'application/x-zip-compressed') return true;
  return bytes.length >= 4 && bytes[0] === 0x50 && bytes[1] === 0x4b &&
    ((bytes[2] === 3 && bytes[3] === 4) ||
      (bytes[2] === 5 && bytes[3] === 6) ||
      (bytes[2] === 7 && bytes[3] === 8));
}

function loadImportFile(file) {
  if (importFileLoad && importFileLoad.file === file) return importFileLoad.promise;
  const promise = (async () => {
    const bytes = await readFileBytes(file);
    if (isZipFile(file, bytes)) return { kind: 'zip', file, bytes };
    return { kind: 'text', file, text: textDecoder.decode(bytes).replace(/^\uFEFF/, '') };
  })();
  importFileLoad = { file, promise };
  const clear = () => {
    if (importFileLoad && importFileLoad.promise === promise) importFileLoad = null;
  };
  promise.then(clear, clear);
  return promise;
}

function zipAvailable() {
  return Boolean(window.zip &&
    typeof window.zip.ZipReader === 'function' && typeof window.zip.ZipWriter === 'function' &&
    typeof window.zip.Uint8ArrayReader === 'function' && typeof window.zip.Uint8ArrayWriter === 'function');
}

async function createEncryptedZip(text, password) {
  if (!zipAvailable()) throw new Error('ZIP support unavailable');
  const writer = new window.zip.ZipWriter(
    new window.zip.Uint8ArrayWriter(),
    { useWebWorkers: false }
  );
  await writer.add('passwords.txt', new window.zip.Uint8ArrayReader(textEncoder.encode(text)), {
    password,
    encryptionStrength: 3,
    zipCrypto: false
  });
  const bytes = await writer.close();
  return new Blob([bytes], { type: 'application/zip' });
}

function isTextZipEntry(entry) {
  const name = String(entry.filename || '').toLowerCase();
  return /\.(txt|text|json|csv|md)$/.test(name) || String(entry.type || '').toLowerCase().startsWith('text/');
}

async function readZipExportText(file, password) {
  if (!zipAvailable()) throw new Error('ZIP support unavailable');
  const bytes = await readFileBytes(file);
  const reader = new window.zip.ZipReader(new window.zip.Uint8ArrayReader(bytes), {
    password: password || undefined,
    useWebWorkers: false
  });
  try {
    const entries = await reader.getEntries();
    const files = entries.filter(entry => !entry.directory);
    if (!files.length) throw new Error('ZIP archive is empty');
    if (!password && files.some(entry => entry.encrypted)) {
      const error = new Error('ZIP password required');
      error.code = 'ZIP_PASSWORD_REQUIRED';
      throw error;
    }
    const textEntries = files.filter(isTextZipEntry);
    const selectedEntries = textEntries.length ? textEntries : files;
    let text = '';
    for (const entry of selectedEntries) {
      const contentBytes = await entry.getData(new window.zip.Uint8ArrayWriter());
      const content = textDecoder.decode(contentBytes);
      if (content) text += (text ? '\n' : '') + content;
    }
    return text;
  } finally {
    try { await reader.close(); } catch (error) { /* The read result/error is more useful. */ }
  }
}

async function blobToBase64(blob) {
  try {
    if (typeof blob.arrayBuffer === 'function') {
      const bytes = new Uint8Array(await blob.arrayBuffer());
      let binary = '';
      for (let index = 0; index < bytes.length; index += 8192) {
        binary += String.fromCharCode.apply(null, bytes.subarray(index, index + 8192));
      }
      return btoa(binary);
    }
  } catch (error) {
    // Fall through to FileReader for older WebViews.
  }
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onload = () => resolve(String(reader.result || '').split(',')[1] || '');
    reader.onerror = () => reject(reader.error || new Error('Could not encode file'));
    reader.readAsDataURL(blob);
  });
}

function updateImportSource(text = byId('importText').value, showErrors = false) {
  clearFeatureError('importError');
  const source = String(text || '');
  if (!source.trim()) {
    pendingImport = null;
    byId('importPasswordWrap').classList.add('hidden');
    byId('importInfo').textContent = 'Paste export text or choose a .txt, .json, or .zip file. Text accepts Site -> password or Site: password, with optional indented details.';
    return;
  }
  try {
    const payload = parseImportPayload(source);
    pendingImport = { kind: 'text', rawText: source, payload };
    byId('importPasswordWrap').classList.toggle('hidden', !payload.encrypted);
    byId('importInfo').textContent = payload.encrypted
      ? 'Encrypted .txt loaded. Enter its export password, then tap Import passwords.'
      : 'Readable text loaded. Tap Import passwords to add the entries to your vault.';
  } catch (error) {
    pendingImport = null;
    byId('importPasswordWrap').classList.add('hidden');
    if (showErrors) showFeatureError('importError', 'Could not read that export text.');
  }
}

function showZipImportPrompt(file) {
  pendingImport = { kind: 'zip', file };
  byId('importText').value = '';
  byId('importPasswordWrap').classList.remove('hidden');
  byId('importInfo').textContent = 'ZIP loaded. Enter its password if it is encrypted, then tap Import passwords.';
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
    if (loaded.kind === 'zip') {
      showZipImportPrompt(loaded.file);
      return;
    }
    byId('importText').value = loaded.text;
    updateImportSource(loaded.text, true);
    if (pendingImport) {
      pendingImport.kind = 'text';
      pendingImport.file = file;
    }
  } catch (error) {
    if (request !== importFileRequest) return;
    pendingImport = null;
    showFeatureError('importError', 'Could not read that file. You can also paste its text below.');
  }
}

async function importVault() {
  if (!vaultUnlocked) return;
  clearFeatureError('importError');
  const button = byId('importConfirmBtn');
  const selectedFile = byId('importFile').files && byId('importFile').files[0];
  let source = byId('importText').value;
  let zipFile = null;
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
      if (loaded.kind === 'zip') {
        zipFile = loaded.file;
        showZipImportPrompt(loaded.file);
      } else {
        source = loaded.text || loaded.rawText || '';
        byId('importText').value = source;
        updateImportSource(source, true);
        if (pendingImport) {
          pendingImport.kind = 'text';
          pendingImport.file = selectedFile;
        }
      }
    } else if (!source.trim() && pendingImport && pendingImport.kind === 'zip') {
      zipFile = pendingImport.file;
      byId('importPasswordWrap').classList.remove('hidden');
    } else if (!source.trim() && pendingImport && pendingImport.rawText) {
      source = pendingImport.rawText;
    }

    if (!zipFile && !source.trim()) {
      showFeatureError('importError', selectedFile
        ? 'The selected file is empty. Choose a non-empty export or paste export text.'
        : 'Choose an export file or paste export text first.');
      return;
    }

    button.disabled = true;
    let imported;
    if (zipFile) {
      const text = await readZipExportText(zipFile, byId('importPassword').value);
      if (request !== importFileRequest) return;
      imported = parseTextExport(text);
    } else {
      const payload = parseImportPayload(source);
      pendingImport = { kind: 'text', rawText: source, payload };
      if (selectedFile) pendingImport.file = selectedFile;
      byId('importPasswordWrap').classList.toggle('hidden', !payload.encrypted);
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
    }

    if (request !== importFileRequest) return;
    const skippedCount = imported.skippedLines ? imported.skippedLines.length : 0;
    if (!imported.length) {
      showFeatureError('importError', `No passwords were found in that file or text.${skippedCount ? ` ${skippedCount} line${skippedCount === 1 ? '' : 's'} could not be read.` : ''} Use Site -> password or Site: password.`);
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
    if (error && error.code === 'ZIP_PASSWORD_REQUIRED') {
      showFeatureError('importError', 'Enter the ZIP export password.');
    } else if (zipFile) {
      showFeatureError('importError', byId('importPassword').value
        ? 'Could not decrypt or read this ZIP. Check its password and text contents.'
        : 'Enter the ZIP export password, or choose an unencrypted text export.');
    } else {
      showFeatureError('importError', 'Could not import this export. Check the text and export password.');
    }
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

// SIDEBAR AND DIALOG EVENTS
byId('menuBtn').addEventListener('click', openSidebar);
byId('closeSidebarBtn').addEventListener('click', closeSidebar);
byId('sidebarOverlay').addEventListener('click', closeSidebar);
byId('sidebarImportBtn').addEventListener('click', openImportModal);
byId('sidebarExportBtn').addEventListener('click', openExportModal);
byId('sidebarChangePasswordBtn').addEventListener('click', () => openSecurityModal('change'));
byId('sidebarRemovePasswordBtn').addEventListener('click', () => openSecurityModal('remove'));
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
  // selected file, including a ZIP file.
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
bindAuthShowButton('confirmNewMasterShowBtn', 'confirmNewMasterPassword');

document.addEventListener('keydown', event => {
  if (event.key === 'Escape') {
    closeSidebar();
    ['exportModal', 'importModal', 'securityModal'].forEach(closeFeatureModal);
  }
});

updateSecurityButtons();
