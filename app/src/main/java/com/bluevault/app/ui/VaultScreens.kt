package com.bluevault.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bluevault.app.AppPrefs
import com.bluevault.app.CATEGORIES
import com.bluevault.app.PasswordTools
import com.bluevault.app.VaultEntry
import com.bluevault.app.VaultViewModel
import java.util.UUID

// ---------------------------------------------------------------------------
// Small shared pieces for this file
// ---------------------------------------------------------------------------

@Composable
private fun BlueSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
) {
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        enabled = enabled,
        colors = SwitchDefaults.colors(
            checkedThumbColor = Color.White,
            checkedTrackColor = BlueVaultColors.Primary,
            uncheckedThumbColor = Color.White,
            uncheckedTrackColor = BlueVaultColors.OutlineStrong,
            disabledUncheckedTrackColor = BlueVaultColors.Outline,
        ),
    )
}

@Composable
private fun SettingsCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        border = BorderStroke(1.dp, BlueVaultColors.Outline),
        elevation = CardDefaults.cardElevation(0.dp),
    ) {
        Column(content = content)
    }
}

@Composable
private fun SettingsRow(
    icon: ImageVector,
    title: String,
    description: String,
    onClick: (() -> Unit)? = null,
    iconTint: Color = BlueVaultColors.Primary,
    titleColor: Color = BlueVaultColors.OnBackground,
    trailing: @Composable (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(shape = CircleShape, color = BlueVaultColors.PrimaryContainer) {
            Box(
                Modifier
                    .size(42.dp)
                    .padding(10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.fillMaxSize())
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = titleColor)
            Spacer(Modifier.height(2.dp))
            Text(
                description,
                style = MaterialTheme.typography.bodySmall,
                color = BlueVaultColors.OnSurfaceVariant,
            )
        }
        if (trailing != null) {
            trailing()
        } else if (onClick != null) {
            Icon(
                Icons.Filled.ChevronRight,
                contentDescription = null,
                tint = BlueVaultColors.OutlineStrong,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OptionChips(
    options: List<Pair<Int, String>>,
    selected: Int,
    onSelect: (Int) -> Unit,
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { (value, label) ->
            val isSelected = value == selected
            Surface(
                shape = RoundedCornerShape(50),
                color = if (isSelected) BlueVaultColors.Primary else Color.White,
                border = BorderStroke(
                    1.dp,
                    if (isSelected) BlueVaultColors.Primary else BlueVaultColors.Outline,
                ),
                modifier = Modifier.clickable { onSelect(value) },
            ) {
                Text(
                    label,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    color = if (isSelected) Color.White else BlueVaultColors.OnSurfaceVariant,
                    style = MaterialTheme.typography.labelLarge,
                    fontSize = 13.sp,
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Add / edit entry
// ---------------------------------------------------------------------------

@Composable
fun EditScreen(vm: VaultViewModel, entryId: String?) {
    val existing = entryId?.let { vm.entryById(it) }
    var prefill by remember(entryId) {
        mutableStateOf(if (entryId == null) vm.pendingGeneratedPassword else "")
    }
    LaunchedEffect(entryId) {
        if (entryId == null) vm.consumePendingPassword()
    }

    var title by remember(entryId) { mutableStateOf(existing?.title ?: "") }
    var username by remember(entryId) { mutableStateOf(existing?.username ?: "") }
    var password by remember(entryId) {
        mutableStateOf(existing?.password ?: prefill)
    }
    var url by remember(entryId) { mutableStateOf(existing?.url ?: "") }
    var notes by remember(entryId) { mutableStateOf(existing?.notes ?: "") }
    var category by remember(entryId) {
        mutableStateOf(existing?.category ?: CATEGORIES.first())
    }
    var favorite by remember(entryId) { mutableStateOf(existing?.favorite ?: false) }
    var localError by remember { mutableStateOf<String?>(null) }
    var showGenerator by remember { mutableStateOf(false) }
    var showDelete by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SoftIconButton(
                icon = Icons.Filled.ArrowBack,
                contentDescription = "Back",
                onClick = {
                    if (existing != null) vm.openEntry(existing.id) else vm.goHome()
                },
            )
            Spacer(Modifier.width(16.dp))
            Text(
                if (existing != null) "Edit entry" else "New entry",
                style = MaterialTheme.typography.titleLarge,
            )
        }

        Spacer(Modifier.height(24.dp))
        SectionLabel("Site or app")
        Spacer(Modifier.height(10.dp))
        VaultTextField(
            value = title,
            onValueChange = { title = it; localError = null },
            placeholder = "e.g. Gmail, Spotify, Bank…",
            leadingIcon = Icons.Filled.Lock,
            imeAction = ImeAction.Next,
        )

        Spacer(Modifier.height(20.dp))
        SectionLabel("Username")
        Spacer(Modifier.height(10.dp))
        VaultTextField(
            value = username,
            onValueChange = { username = it },
            placeholder = "Email or username",
            leadingIcon = Icons.Filled.Person,
            imeAction = ImeAction.Next,
        )

        Spacer(Modifier.height(20.dp))
        SectionLabel("Password")
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.Top) {
            Box(Modifier.weight(1f)) {
                PasswordField(
                    value = password,
                    onValueChange = { password = it },
                    label = "Password",
                )
            }
            Spacer(Modifier.width(10.dp))
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = BlueVaultColors.PrimaryContainer,
                modifier = Modifier
                    .size(56.dp)
                    .clickable { showGenerator = true },
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Filled.VpnKey,
                        contentDescription = "Generate password",
                        tint = BlueVaultColors.Primary,
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        StrengthMeter(password)
        Spacer(Modifier.height(6.dp))
        Text(
            "Tap the key icon to generate a strong one for you.",
            style = MaterialTheme.typography.bodySmall,
            color = BlueVaultColors.OnSurfaceVariant,
        )

        Spacer(Modifier.height(20.dp))
        SectionLabel("Category")
        Spacer(Modifier.height(12.dp))
        CategoryPicker(selected = category, onSelect = { category = it })

        Spacer(Modifier.height(20.dp))
        SectionLabel("Website")
        Spacer(Modifier.height(10.dp))
        VaultTextField(
            value = url,
            onValueChange = { url = it },
            placeholder = "example.com",
            leadingIcon = Icons.Filled.Language,
            imeAction = ImeAction.Next,
        )

        Spacer(Modifier.height(20.dp))
        SectionLabel("Notes")
        Spacer(Modifier.height(10.dp))
        VaultTextField(
            value = notes,
            onValueChange = { notes = it },
            placeholder = "Recovery codes, hints, plan details…",
            singleLine = false,
            minLines = 3,
            imeAction = ImeAction.None,
        )

        Spacer(Modifier.height(20.dp))
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = BlueVaultColors.PrimaryContainer),
            elevation = CardDefaults.cardElevation(0.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Favorite, contentDescription = null, tint = BlueVaultColors.Primary)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Favorite", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Pin important logins to Favorites.",
                        style = MaterialTheme.typography.bodySmall,
                        color = BlueVaultColors.OnSurfaceVariant,
                    )
                }
                BlueSwitch(checked = favorite, onCheckedChange = { favorite = it })
            }
        }

        if (localError != null) {
            Spacer(Modifier.height(16.dp))
            Text(localError!!, color = DangerRed, style = MaterialTheme.typography.bodyMedium)
        }

        Spacer(Modifier.height(28.dp))
        PrimaryButton(
            text = if (existing != null) "Save changes" else "Add to vault",
            onClick = {
                if (title.isBlank()) {
                    localError = "Give this entry a title first."
                } else {
                    val now = System.currentTimeMillis()
                    vm.saveEntry(
                        VaultEntry(
                            id = existing?.id ?: UUID.randomUUID().toString(),
                            title = title.trim(),
                            username = username.trim(),
                            password = password,
                            url = url.trim(),
                            notes = notes.trim(),
                            category = category,
                            favorite = favorite,
                            createdAt = existing?.createdAt ?: now,
                            updatedAt = now,
                        )
                    )
                }
            },
            modifier = Modifier.fillMaxWidth(),
            icon = Icons.Filled.Check,
        )

        if (existing != null) {
            Spacer(Modifier.height(12.dp))
            OutlinedButton(
                onClick = { showDelete = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, DangerRed.copy(alpha = 0.5f)),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = DangerRed),
            ) {
                Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(19.dp))
                Spacer(Modifier.width(8.dp))
                Text("Delete entry", style = MaterialTheme.typography.labelLarge)
            }
        }
        Spacer(Modifier.height(24.dp))
    }

    if (showGenerator) {
        var generated by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showGenerator = false },
            containerColor = Color.White,
            shape = RoundedCornerShape(24.dp),
            title = { Text("Generate password") },
            text = {
                GeneratorSection(
                    clearAfterSeconds = vm.clipboardClearSeconds,
                    onPassword = { generated = it },
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        password = generated
                        showGenerator = false
                    },
                    enabled = generated.isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = BlueVaultColors.Primary,
                    ),
                    shape = RoundedCornerShape(12.dp),
                ) { Text("Use password") }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = { showGenerator = false },
                    shape = RoundedCornerShape(12.dp),
                ) { Text("Cancel") }
            },
        )
    }

    if (showDelete && existing != null) {
        AlertDialog(
            onDismissRequest = { showDelete = false },
            containerColor = Color.White,
            shape = RoundedCornerShape(24.dp),
            title = { Text("Delete this entry?") },
            text = {
                Text(
                    "“${existing.title}” will be permanently removed from your vault.",
                    color = BlueVaultColors.OnSurfaceVariant,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDelete = false
                        vm.deleteEntry(existing.id)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = DangerRed),
                    shape = RoundedCornerShape(12.dp),
                ) { Text("Delete") }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = { showDelete = false },
                    shape = RoundedCornerShape(12.dp),
                ) { Text("Cancel") }
            },
        )
    }
}


@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CategoryPicker(selected: String, onSelect: (String) -> Unit) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        CATEGORIES.forEach { category ->
            val isSelected = category == selected
            Surface(
                shape = RoundedCornerShape(50),
                color = if (isSelected) BlueVaultColors.Primary else Color.White,
                border = BorderStroke(
                    1.dp,
                    if (isSelected) BlueVaultColors.Primary else BlueVaultColors.Outline,
                ),
                modifier = Modifier.clickable { onSelect(category) },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        categoryIcon(category),
                        contentDescription = null,
                        tint = if (isSelected) Color.White else BlueVaultColors.Primary,
                        modifier = Modifier.size(17.dp),
                    )
                    Spacer(Modifier.width(7.dp))
                    Text(
                        category,
                        color = if (isSelected) Color.White else BlueVaultColors.OnSurfaceVariant,
                        style = MaterialTheme.typography.labelLarge,
                        fontSize = 13.sp,
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Password generator (shared by dialog + tab)
// ---------------------------------------------------------------------------

@Composable
fun GeneratorSection(
    clearAfterSeconds: Int,
    onPassword: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var length by remember { mutableStateOf(16f) }
    var useLower by remember { mutableStateOf(true) }
    var useUpper by remember { mutableStateOf(true) }
    var useDigits by remember { mutableStateOf(true) }
    var useSymbols by remember { mutableStateOf(true) }

    var password by remember { mutableStateOf("") }
    val copy = rememberCopyAction(clearAfterSeconds)

    fun generateNow(
        len: Int = length.toInt(),
        lower: Boolean = useLower,
        upper: Boolean = useUpper,
        digits: Boolean = useDigits,
        symbols: Boolean = useSymbols,
    ): String = PasswordTools.generate(len, lower, upper, digits, symbols)

    LaunchedEffect(length, useLower, useUpper, useDigits, useSymbols) {
        password = generateNow()
    }
    LaunchedEffect(password) {
        if (password.isNotEmpty()) onPassword(password)
    }

    Column(modifier) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = BlueVaultColors.PrimaryContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    password.ifBlank { "…" },
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontFamily = FontFamily.Monospace,
                    ),
                    fontWeight = FontWeight.Medium,
                    color = BlueVaultColors.PrimaryDark,
                    modifier = Modifier.weight(1f),
                    maxLines = 3,
                )
                IconButton(onClick = { if (password.isNotEmpty()) copy(password) }) {
                    Icon(Icons.Filled.ContentCopy, contentDescription = "Copy password", tint = BlueVaultColors.Primary)
                }
                IconButton(onClick = { password = generateNow() }) {
                    Icon(Icons.Filled.Refresh, contentDescription = "Generate another", tint = BlueVaultColors.Primary)
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        StrengthMeter(password)

        Spacer(Modifier.height(20.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Length",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            Surface(shape = RoundedCornerShape(50), color = BlueVaultColors.PrimaryContainer) {
                Text(
                    length.toInt().toString(),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    color = BlueVaultColors.PrimaryDark,
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
        Slider(
            value = length,
            onValueChange = { length = it },
            valueRange = 8f..40f,
            steps = 31,
            colors = SliderDefaults.colors(
                thumbColor = BlueVaultColors.Primary,
                activeTrackColor = BlueVaultColors.Primary,
                inactiveTrackColor = BlueVaultColors.Outline,
            ),
        )

        Spacer(Modifier.height(4.dp))
        GeneratorToggle(
            label = "Lowercase",
            example = "a b c",
            checked = useLower,
            onCheckedChange = { value ->
                if (value || countEnabled(useLower, useUpper, useDigits, useSymbols) > 1) {
                    useLower = value
                }
            },
        )
        GeneratorToggle(
            label = "Uppercase",
            example = "A B C",
            checked = useUpper,
            onCheckedChange = { value ->
                if (value || countEnabled(useLower, useUpper, useDigits, useSymbols) > 1) {
                    useUpper = value
                }
            },
        )
        GeneratorToggle(
            label = "Numbers",
            example = "0 1 2",
            checked = useDigits,
            onCheckedChange = { value ->
                if (value || countEnabled(useLower, useUpper, useDigits, useSymbols) > 1) {
                    useDigits = value
                }
            },
        )
        GeneratorToggle(
            label = "Symbols",
            example = "! @ #",
            checked = useSymbols,
            onCheckedChange = { value ->
                if (value || countEnabled(useLower, useUpper, useDigits, useSymbols) > 1) {
                    useSymbols = value
                }
            },
        )
    }
}

private fun countEnabled(vararg flags: Boolean): Int = flags.count { it }

@Composable
private fun GeneratorToggle(
    label: String,
    example: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(
                example,
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                color = BlueVaultColors.OnSurfaceVariant,
            )
        }
        BlueSwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
fun GeneratorTab(vm: VaultViewModel) {
    var currentPassword by remember { mutableStateOf("") }
    var history by remember { mutableStateOf<List<String>>(emptyList()) }
    val copy = rememberCopyAction(vm.clipboardClearSeconds)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 20.dp),
    ) {
        Text("Password generator", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(6.dp))
        Text(
            "Strong, random passwords made on this device —\nnever uploaded anywhere.",
            style = MaterialTheme.typography.bodyMedium,
            color = BlueVaultColors.OnSurfaceVariant,
        )

        Spacer(Modifier.height(20.dp))
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White),
            border = BorderStroke(1.dp, BlueVaultColors.Outline),
            elevation = CardDefaults.cardElevation(0.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(20.dp)) {
                GeneratorSection(
                    clearAfterSeconds = vm.clipboardClearSeconds,
                    onPassword = { newPassword ->
                        if (newPassword.isNotEmpty() && newPassword != currentPassword) {
                            currentPassword = newPassword
                            history = (listOf(newPassword) + history)
                                .distinct()
                                .take(5)
                        }
                    },
                )
                Spacer(Modifier.height(20.dp))
                PrimaryButton(
                    text = "Use for a new entry",
                    onClick = { vm.openNewEntry(currentPassword) },
                    enabled = currentPassword.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth(),
                    icon = Icons.Filled.Add,
                )
            }
        }

        Spacer(Modifier.height(20.dp))
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White),
            border = BorderStroke(1.dp, BlueVaultColors.Outline),
            elevation = CardDefaults.cardElevation(0.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Info, contentDescription = null, tint = BlueVaultColors.Primary)
                    Spacer(Modifier.width(10.dp))
                    Text("Good to know", style = MaterialTheme.typography.titleMedium)
                }
                Spacer(Modifier.height(14.dp))
                listOf(
                    "16+ characters with symbols takes centuries to guess offline.",
                    "Generated passwords are only kept if you save them to an entry.",
                    "Never reuse a password — BlueVault flags duplicates in your vault.",
                ).forEach { tip ->
                    Row(modifier = Modifier.padding(vertical = 5.dp)) {
                        Icon(
                            Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = BlueVaultColors.Primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            tip,
                            style = MaterialTheme.typography.bodyMedium,
                            color = BlueVaultColors.OnSurfaceVariant,
                        )
                    }
                }
            }
        }

        if (history.isNotEmpty()) {
            Spacer(Modifier.height(24.dp))
            SectionLabel("Recently generated")
            Spacer(Modifier.height(12.dp))
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White),
                border = BorderStroke(1.dp, BlueVaultColors.Outline),
                elevation = CardDefaults.cardElevation(0.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column {
                    history.forEachIndexed { index, item ->
                        Row(
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 13.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                item,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontFamily = FontFamily.Monospace,
                                ),
                                color = BlueVaultColors.PrimaryDark,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(onClick = { copy(item) }) {
                                Icon(
                                    Icons.Filled.ContentCopy,
                                    contentDescription = "Copy password",
                                    tint = BlueVaultColors.Primary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                        if (index < history.lastIndex) {
                            HorizontalDivider(color = BlueVaultColors.Outline)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

// ---------------------------------------------------------------------------
// Settings
// ---------------------------------------------------------------------------

@Composable
fun SettingsTab(vm: VaultViewModel) {
    val context = LocalContext.current
    var showChangePassword by remember { mutableStateOf(false) }
    var showErase by remember { mutableStateOf(false) }
    var showImportPassword by remember { mutableStateOf(false) }
    var pendingImport by remember { mutableStateOf<ByteArray?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri ->
        if (uri != null) {
            val bytes = vm.exportBytes()
            if (bytes == null) {
                vm.setError("Nothing to export yet.")
            } else {
                try {
                    context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                    vm.setNotice("Encrypted backup saved.")
                } catch (_: Exception) {
                    vm.setError("Could not write the backup file.")
                }
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            try {
                val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                if (bytes == null) {
                    vm.setError("Could not read that file.")
                } else {
                    pendingImport = bytes
                    showImportPassword = true
                }
            } catch (_: Exception) {
                vm.setError("Could not read that file.")
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 20.dp),
    ) {
        Text("Settings", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(6.dp))
        Text(
            "Security, backups and preferences.",
            style = MaterialTheme.typography.bodyMedium,
            color = BlueVaultColors.OnSurfaceVariant,
        )

        Spacer(Modifier.height(22.dp))
        SectionLabel("Security")
        Spacer(Modifier.height(12.dp))
        SettingsCard {
            Column(Modifier.padding(horizontal = 18.dp, vertical = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Schedule, contentDescription = null, tint = BlueVaultColors.Primary)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text("Auto-lock vault", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Lock after inactivity",
                            style = MaterialTheme.typography.bodySmall,
                            color = BlueVaultColors.OnSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.height(14.dp))
                OptionChips(
                    options = AppPrefs.AUTO_LOCK_OPTIONS.map { minutes ->
                        minutes to if (minutes == 0) "Never" else "${minutes}m"
                    },
                    selected = vm.autoLockMinutes,
                    onSelect = { vm.setAutoLockMinutes(it) },
                )
            }
            HorizontalDivider(color = BlueVaultColors.Outline)
            Column(Modifier.padding(horizontal = 18.dp, vertical = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.ContentCopy, contentDescription = null, tint = BlueVaultColors.Primary)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text("Clear clipboard", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "After copying a password",
                            style = MaterialTheme.typography.bodySmall,
                            color = BlueVaultColors.OnSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.height(14.dp))
                OptionChips(
                    options = listOf(
                        0 to "Keep",
                        15 to "15s",
                        30 to "30s",
                        45 to "45s",
                        60 to "60s",
                    ),
                    selected = vm.clipboardClearSeconds,
                    onSelect = { vm.setClipboardClearSeconds(it) },
                )
            }
            HorizontalDivider(color = BlueVaultColors.Outline)
            SettingsRow(
                icon = Icons.Filled.Fingerprint,
                title = "Fingerprint unlock",
                description = "Quick unlock with biometrics",
                trailing = {
                    BlueSwitch(
                        checked = vm.biometricEnabled,
                        onCheckedChange = { enabled ->
                            vm.setBiometricEnabled(enabled)
                            vm.setNotice(
                                if (enabled) "Fingerprint unlock on" else "Fingerprint unlock off"
                            )
                        },
                    )
                },
            )
        }

        Spacer(Modifier.height(22.dp))
        SectionLabel("Backup & data")
        Spacer(Modifier.height(12.dp))
        SettingsCard {
            SettingsRow(
                icon = Icons.Filled.Download,
                title = "Export encrypted backup",
                description = "Same AES-256 encryption, use your master password to restore",
                onClick = { exportLauncher.launch("bluevault-backup.enc") },
            )
            HorizontalDivider(color = BlueVaultColors.Outline)
            SettingsRow(
                icon = Icons.Filled.Upload,
                title = "Restore backup",
                description = "Import a bluevault-backup.enc file",
                onClick = { importLauncher.launch(arrayOf("*/*")) },
            )
            HorizontalDivider(color = BlueVaultColors.Outline)
            SettingsRow(
                icon = Icons.Filled.Lock,
                title = "Vault storage",
                description = "${vm.entries.size} entries · vault.enc on this device only",
                trailing = {},
            )
        }

        Spacer(Modifier.height(22.dp))
        SectionLabel("Vault actions")
        Spacer(Modifier.height(12.dp))
        SettingsCard {
            SettingsRow(
                icon = Icons.Filled.VpnKey,
                title = "Change master password",
                description = "Re-encrypts the whole vault",
                onClick = { showChangePassword = true },
            )
            HorizontalDivider(color = BlueVaultColors.Outline)
            SettingsRow(
                icon = Icons.Filled.LockOpen,
                title = "Lock vault now",
                description = "Entries stay encrypted at rest",
                onClick = { vm.lock() },
            )
        }

        Spacer(Modifier.height(22.dp))
        SectionLabel("Danger zone")
        Spacer(Modifier.height(12.dp))
        SettingsCard {
            SettingsRow(
                icon = Icons.Filled.Delete,
                title = "Erase vault",
                description = "Deletes all entries on this device",
                iconTint = DangerRed,
                titleColor = DangerRed,
                onClick = { showErase = true },
            )
        }

        Spacer(Modifier.height(20.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Filled.Security,
                contentDescription = null,
                tint = BlueVaultColors.Primary,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                "BlueVault 1.0 · No account. No cloud. No tracking.",
                style = MaterialTheme.typography.bodySmall,
                color = BlueVaultColors.OnSurfaceVariant,
            )
        }
        Spacer(Modifier.height(24.dp))
    }

    if (showChangePassword) {
        ChangePasswordDialog(
            vm = vm,
            onDismiss = { showChangePassword = false; vm.clearMessages() },
        )
    }

    if (showImportPassword) {
        ImportPasswordDialog(
            vm = vm,
            bytes = pendingImport,
            onDismiss = {
                showImportPassword = false
                pendingImport = null
                vm.clearMessages()
            },
            onDone = {
                showImportPassword = false
                pendingImport = null
            },
        )
    }

    if (showErase) {
        AlertDialog(
            onDismissRequest = { showErase = false },
            containerColor = Color.White,
            shape = RoundedCornerShape(24.dp),
            title = { Text("Erase the whole vault?") },
            text = {
                Text(
                    "All ${vm.entries.size} entries will be permanently deleted from this " +
                        "device. Export a backup first if you might need them again.",
                    color = BlueVaultColors.OnSurfaceVariant,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showErase = false
                        vm.eraseVault()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = DangerRed),
                    shape = RoundedCornerShape(12.dp),
                ) { Text("Erase everything") }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = { showErase = false },
                    shape = RoundedCornerShape(12.dp),
                ) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun ChangePasswordDialog(vm: VaultViewModel, onDismiss: () -> Unit) {
    var current by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var localError by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color.White,
        shape = RoundedCornerShape(24.dp),
        title = { Text("Change master password") },
        text = {
            Column {
                Text(
                    "Your vault will be re-encrypted with the new password.",
                    color = BlueVaultColors.OnSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(16.dp))
                PasswordField(
                    value = current,
                    onValueChange = { current = it; localError = null },
                    label = "Current password",
                    imeAction = ImeAction.Next,
                )
                Spacer(Modifier.height(12.dp))
                PasswordField(
                    value = newPassword,
                    onValueChange = { newPassword = it; localError = null },
                    label = "New password",
                    imeAction = ImeAction.Next,
                )
                Spacer(Modifier.height(12.dp))
                StrengthMeter(newPassword)
                Spacer(Modifier.height(12.dp))
                PasswordField(
                    value = confirm,
                    onValueChange = { confirm = it; localError = null },
                    label = "Confirm new password",
                )
                val error = localError ?: vm.errorMessage
                if (error != null) {
                    Spacer(Modifier.height(12.dp))
                    Text(error, color = DangerRed, style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    when {
                        newPassword.length < 8 ->
                            localError = "Use at least 8 characters."
                        newPassword != confirm ->
                            localError = "New passwords do not match."
                        vm.changeMasterPassword(
                            current.toCharArray(),
                            newPassword.toCharArray(),
                        ) -> onDismiss()
                        else -> localError = vm.errorMessage
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = BlueVaultColors.Primary),
                shape = RoundedCornerShape(12.dp),
            ) { Text("Change password") }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss, shape = RoundedCornerShape(12.dp)) {
                Text("Cancel")
            }
        },
    )
}

@Composable
private fun ImportPasswordDialog(
    vm: VaultViewModel,
    bytes: ByteArray?,
    onDismiss: () -> Unit,
    onDone: () -> Unit,
) {
    var password by remember { mutableStateOf("") }
    var localError by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color.White,
        shape = RoundedCornerShape(24.dp),
        title = { Text("Restore backup") },
        text = {
            Column {
                Text(
                    "Enter the master password for this backup. " +
                        "It replaces the current vault on this device.",
                    color = BlueVaultColors.OnSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(16.dp))
                PasswordField(
                    value = password,
                    onValueChange = { password = it; localError = null },
                    label = "Backup master password",
                )
                val error = localError ?: vm.errorMessage
                if (error != null) {
                    Spacer(Modifier.height(12.dp))
                    Text(error, color = DangerRed, style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val data = bytes
                    if (data == null) {
                        localError = "No backup file selected."
                    } else if (vm.importBackup(data, password.toCharArray())) {
                        onDone()
                    } else {
                        localError = vm.errorMessage
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = BlueVaultColors.Primary),
                shape = RoundedCornerShape(12.dp),
            ) { Text("Restore vault") }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss, shape = RoundedCornerShape(12.dp)) {
                Text("Cancel")
            }
        },
    )
}
