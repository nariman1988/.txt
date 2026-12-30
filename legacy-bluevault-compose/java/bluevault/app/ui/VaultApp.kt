package com.bluevault.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material.icons.filled.Work
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bluevault.app.CATEGORIES
import com.bluevault.app.MainTab
import com.bluevault.app.PasswordTools
import com.bluevault.app.Screen
import com.bluevault.app.VaultEntry
import com.bluevault.app.VaultViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Locale

/** Destructive-action red — the only non-blue accent, used sparingly. */
val DangerRed = Color(0xFFDC2626)

// ---------------------------------------------------------------------------
// Root
// ---------------------------------------------------------------------------

@Composable
fun BlueVaultApp(
    vm: VaultViewModel,
    biometricSupported: Boolean,
    onBiometricUnlock: () -> Unit,
) {
    // Inactivity auto-lock.
    LaunchedEffect(vm.interactionTick, vm.autoLockMinutes) {
        if (vm.isUnlocked && vm.autoLockMinutes > 0) {
            delay(vm.autoLockMinutes * 60_000L)
            vm.lock()
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        var lastBump = 0L
                        while (true) {
                            awaitPointerEvent(PointerEventPass.Initial)
                            val now = System.currentTimeMillis()
                            if (now - lastBump > 10_000L) {
                                lastBump = now
                                vm.bumpInteraction()
                            }
                        }
                    }
                },
        ) {
            when (val current = vm.screen) {
                Screen.Setup -> SetupScreen(vm, biometricSupported)
                Screen.Locked -> UnlockScreen(vm, biometricSupported, onBiometricUnlock)
                Screen.Main -> MainScaffold(vm)
                is Screen.Detail -> DetailScreen(vm, current.entryId)
                is Screen.Edit -> EditScreen(vm, current.entryId)
            }

            vm.noticeMessage?.let { message ->
                LaunchedEffect(message) {
                    delay(3_500)
                    vm.setNotice(null)
                }
                Surface(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 92.dp, start = 24.dp, end = 24.dp),
                    shape = RoundedCornerShape(50),
                    color = BlueVaultColors.Primary,
                    shadowElevation = 8.dp,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Filled.Check,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            message,
                            color = Color.White,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Shared little pieces
// ---------------------------------------------------------------------------

@Composable
fun LogoMark(size: androidx.compose.ui.unit.Dp = 64.dp) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.32f))
            .background(
                Brush.verticalGradient(
                    listOf(BlueVaultColors.Primary, BlueVaultColors.PrimaryDark)
                )
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.Filled.Lock,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(size * 0.52f),
        )
    }
}

@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(54.dp),
        shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = BlueVaultColors.Primary,
            contentColor = Color.White,
            disabledContainerColor = BlueVaultColors.Primary.copy(alpha = 0.35f),
        ),
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, style = MaterialTheme.typography.labelLarge, fontSize = 16.sp)
    }
}

@Composable
fun SoftIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = BlueVaultColors.Primary,
) {
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = BlueVaultColors.PrimaryContainer,
    ) {
        IconButton(onClick = onClick) {
            Icon(icon, contentDescription = contentDescription, tint = tint)
        }
    }
}

@Composable
fun VaultTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String = "",
    leadingIcon: ImageVector? = null,
    trailing: @Composable (() -> Unit)? = null,
    keyboardType: KeyboardType = KeyboardType.Text,
    imeAction: ImeAction = ImeAction.Next,
    singleLine: Boolean = true,
    minLines: Int = 1,
    readOnly: Boolean = false,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        label = label?.let { { Text(it) } },
        placeholder = if (placeholder.isNotEmpty()) {
            { Text(placeholder, color = BlueVaultColors.OnSurfaceVariant) }
        } else null,
        leadingIcon = leadingIcon?.let {
            { Icon(it, contentDescription = null, tint = BlueVaultColors.Primary) }
        },
        trailingIcon = trailing,
        singleLine = singleLine,
        minLines = minLines,
        readOnly = readOnly,
        keyboardOptions = KeyboardOptions(
            keyboardType = keyboardType,
            imeAction = imeAction,
        ),
        shape = RoundedCornerShape(16.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = BlueVaultColors.Primary,
            unfocusedBorderColor = BlueVaultColors.Outline,
            focusedContainerColor = BlueVaultColors.SurfaceSoft,
            unfocusedContainerColor = BlueVaultColors.SurfaceSoft,
            focusedLabelColor = BlueVaultColors.Primary,
            cursorColor = BlueVaultColors.Primary,
        ),
    )
}

@Composable
fun PasswordField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String = "Password",
    imeAction: ImeAction = ImeAction.Done,
) {
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        label = { Text(label) },
        leadingIcon = {
            Icon(Icons.Filled.Lock, contentDescription = null, tint = BlueVaultColors.Primary)
        },
        trailingIcon = {
            IconButton(onClick = { visible = !visible }) {
                Icon(
                    if (visible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                    contentDescription = if (visible) "Hide password" else "Show password",
                    tint = BlueVaultColors.OnSurfaceVariant,
                )
            }
        },
        singleLine = true,
        visualTransformation = if (visible) {
            VisualTransformation.None
        } else {
            PasswordVisualTransformation()
        },
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Password,
            imeAction = imeAction,
        ),
        shape = RoundedCornerShape(16.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = BlueVaultColors.Primary,
            unfocusedBorderColor = BlueVaultColors.Outline,
            focusedContainerColor = BlueVaultColors.SurfaceSoft,
            unfocusedContainerColor = BlueVaultColors.SurfaceSoft,
            focusedLabelColor = BlueVaultColors.Primary,
            cursorColor = BlueVaultColors.Primary,
        ),
    )
}

/** Four blue segments + label. Stays in palette even for weak passwords. */
@Composable
fun StrengthMeter(password: String, modifier: Modifier = Modifier) {
    val strength = PasswordTools.strengthOf(password)
    val filled = if (password.isEmpty()) 0 else strength.score.coerceAtLeast(1)
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            repeat(4) { index ->
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(6.dp)
                        .clip(RoundedCornerShape(50))
                        .background(
                            if (index < filled) BlueVaultColors.Primary
                            else BlueVaultColors.Outline
                        ),
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Text(
            if (password.isEmpty()) "No password yet" else strength.label,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
            color = if (password.isEmpty()) {
                BlueVaultColors.OnSurfaceVariant
            } else {
                BlueVaultColors.PrimaryDark
            },
        )
    }
    if (password.isNotEmpty()) {
        Spacer(Modifier.height(4.dp))
        Text(
            "~${PasswordTools.entropyBits(password)} bits of entropy",
            style = MaterialTheme.typography.bodySmall,
            color = BlueVaultColors.OnSurfaceVariant,
        )
    }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(Locale.ROOT),
        modifier = modifier,
        style = MaterialTheme.typography.labelLarge,
        fontSize = 12.sp,
        letterSpacing = 1.2.sp,
        color = BlueVaultColors.OnSurfaceVariant,
        fontWeight = FontWeight.Bold,
    )
}

fun categoryIcon(category: String): ImageVector = when (category) {
    "Web" -> Icons.Filled.Language
    "App" -> Icons.Filled.PhoneAndroid
    "Finance" -> Icons.Filled.AccountBalance
    "Social" -> Icons.Filled.People
    "Work" -> Icons.Filled.Work
    "Shopping" -> Icons.Filled.ShoppingBag
    else -> Icons.Filled.Folder
}

/** Returns a lambda that copies text and (optionally) clears the clipboard later. */
@Composable
fun rememberCopyAction(clearAfterSeconds: Int): (String) -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    return remember(clearAfterSeconds) {
        { text: String ->
            val clipboard =
                context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("BlueVault", text))
            Toast.makeText(context, "Copied to clipboard", Toast.LENGTH_SHORT).show()
            if (clearAfterSeconds > 0) {
                scope.launch {
                    delay(clearAfterSeconds * 1000L)
                    try {
                        val current = clipboard.primaryClip
                        val currentText = current?.getItemAt(0)?.coerceToText(context)?.toString()
                        if (currentText == text) {
                            clipboard.setPrimaryClip(ClipData.newPlainText("", ""))
                        }
                    } catch (_: Exception) {
                        // Clipboard unavailable — nothing to clear.
                    }
                }
            }
        }
    }
}

fun openUrl(context: Context, rawUrl: String) {
    var url = rawUrl.trim()
    if (url.isEmpty()) return
    if (!url.startsWith("http://", ignoreCase = true) &&
        !url.startsWith("https://", ignoreCase = true)
    ) {
        url = "https://$url"
    }
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (_: Exception) {
        Toast.makeText(context, "No app can open this link", Toast.LENGTH_SHORT).show()
    }
}

fun formatDate(timestamp: Long): String =
    SimpleDateFormat("d MMM yyyy · HH:mm", Locale.getDefault()).format(timestamp)

// ---------------------------------------------------------------------------
// First-time setup
// ---------------------------------------------------------------------------

@Composable
private fun SetupScreen(vm: VaultViewModel, biometricSupported: Boolean) {
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var enableBiometric by remember { mutableStateOf(biometricSupported) }
    var localError by remember { mutableStateOf<String?>(null) }

    val requirements = listOf(
        "At least 8 characters" to (password.length >= 8),
        "Lowercase and uppercase letters" to
            (password.any { it.isLowerCase() } && password.any { it.isUpperCase() }),
        "A number or symbol" to password.any { it.isDigit() || !it.isLetterOrDigit() },
    )
    val canCreate = password.length >= 8 && password == confirm

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 32.dp),
    ) {
        LogoMark(72.dp)
        Spacer(Modifier.height(24.dp))
        Text(
            "Your passwords,\nbeautifully organized.",
            style = MaterialTheme.typography.headlineMedium,
        )
        Spacer(Modifier.height(12.dp))
        Text(
            "One master password unlocks your vault. Everything is encrypted " +
                "on this device — no account, no cloud, no tracking.",
            style = MaterialTheme.typography.bodyLarge,
            color = BlueVaultColors.OnSurfaceVariant,
        )

        Spacer(Modifier.height(28.dp))
        PasswordField(
            value = password,
            onValueChange = { password = it; localError = null },
            label = "Create master password",
            imeAction = ImeAction.Next,
        )
        Spacer(Modifier.height(12.dp))
        StrengthMeter(password)
        Spacer(Modifier.height(16.dp))

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            requirements.forEach { (label, ok) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        if (ok) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
                        contentDescription = null,
                        tint = if (ok) BlueVaultColors.Primary else BlueVaultColors.OutlineStrong,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        label,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (ok) BlueVaultColors.OnBackground
                        else BlueVaultColors.OnSurfaceVariant,
                    )
                }
            }
        }

        Spacer(Modifier.height(20.dp))
        PasswordField(
            value = confirm,
            onValueChange = { confirm = it; localError = null },
            label = "Confirm master password",
        )

        if (biometricSupported) {
            Spacer(Modifier.height(20.dp))
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = BlueVaultColors.PrimaryContainer),
                elevation = CardDefaults.cardElevation(0.dp),
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Filled.Fingerprint,
                        contentDescription = null,
                        tint = BlueVaultColors.Primary,
                        modifier = Modifier.size(28.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Fingerprint unlock",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            "Skip typing your master password next time.",
                            style = MaterialTheme.typography.bodySmall,
                            color = BlueVaultColors.OnSurfaceVariant,
                        )
                    }
                    androidx.compose.material3.Switch(
                        checked = enableBiometric,
                        onCheckedChange = { enableBiometric = it },
                        colors = androidx.compose.material3.SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = BlueVaultColors.Primary,
                            uncheckedThumbColor = Color.White,
                            uncheckedTrackColor = BlueVaultColors.OutlineStrong,
                        ),
                    )
                }
            }
        }

        val error = localError ?: vm.errorMessage
        if (error != null) {
            Spacer(Modifier.height(16.dp))
            Text(error, color = DangerRed, style = MaterialTheme.typography.bodyMedium)
        }

        Spacer(Modifier.height(28.dp))
        PrimaryButton(
            text = "Create my vault",
            onClick = {
                when {
                    password.length < 8 ->
                        localError = "Use at least 8 characters for your master password."
                    password != confirm ->
                        localError = "Passwords do not match."
                    else -> vm.createVault(
                        password.toCharArray(),
                        enableBiometric && biometricSupported,
                    )
                }
            },
            enabled = canCreate,
            modifier = Modifier.fillMaxWidth(),
            icon = Icons.Filled.Lock,
        )
        Spacer(Modifier.height(16.dp))
        Text(
            "There is no password recovery by design. If you forget your " +
                "master password, the vault cannot be opened — even by us.",
            style = MaterialTheme.typography.bodySmall,
            color = BlueVaultColors.OnSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp),
        )
    }
}

// ---------------------------------------------------------------------------
// Unlock
// ---------------------------------------------------------------------------

@Composable
private fun UnlockScreen(
    vm: VaultViewModel,
    biometricSupported: Boolean,
    onBiometricUnlock: () -> Unit,
) {
    var password by remember { mutableStateOf("") }
    var attempts by remember { mutableStateOf(0) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 32.dp),
    ) {
        Spacer(Modifier.height(32.dp))
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            LogoMark(84.dp)
        }
        Spacer(Modifier.height(24.dp))
        Text(
            "Welcome back",
            style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "Enter your master password to unlock your vault.",
            style = MaterialTheme.typography.bodyLarge,
            color = BlueVaultColors.OnSurfaceVariant,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        )

        Spacer(Modifier.height(32.dp))
        PasswordField(
            value = password,
            onValueChange = { password = it; vm.setError(null) },
            label = "Master password",
        )

        vm.errorMessage?.let { error ->
            Spacer(Modifier.height(12.dp))
            Text(error, color = DangerRed, style = MaterialTheme.typography.bodyMedium)
        }
        if (attempts >= 3) {
            Spacer(Modifier.height(8.dp))
            Text(
                "Tip: your password is case-sensitive. " +
                    "Auto-fill from another device may add a trailing space.",
                style = MaterialTheme.typography.bodySmall,
                color = BlueVaultColors.OnSurfaceVariant,
            )
        }

        Spacer(Modifier.height(24.dp))
        PrimaryButton(
            text = "Unlock vault",
            onClick = {
                if (password.isEmpty()) {
                    vm.setError("Enter your master password.")
                } else if (vm.unlock(password.toCharArray())) {
                    password = ""
                    attempts = 0
                } else {
                    attempts++
                }
            },
            enabled = password.isNotEmpty(),
            modifier = Modifier.fillMaxWidth(),
            icon = Icons.Filled.LockOpen,
        )

        if (biometricSupported && vm.canOfferBiometric) {
            Spacer(Modifier.height(12.dp))
            OutlinedButton(
                onClick = onBiometricUnlock,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.5.dp, BlueVaultColors.Primary),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = BlueVaultColors.Primary,
                ),
            ) {
                Icon(
                    Icons.Filled.Fingerprint,
                    contentDescription = null,
                )
                Spacer(Modifier.width(8.dp))
                Text("Use fingerprint", style = MaterialTheme.typography.labelLarge)
            }
        }

        Spacer(Modifier.height(24.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Filled.Lock,
                contentDescription = null,
                tint = BlueVaultColors.Primary,
                modifier = Modifier.size(14.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                "AES-256-GCM encrypted · stored only on this device",
                style = MaterialTheme.typography.bodySmall,
                color = BlueVaultColors.OnSurfaceVariant,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Main scaffold with bottom navigation
// ---------------------------------------------------------------------------

@Composable
private fun MainScaffold(vm: VaultViewModel) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            NavigationBar(
                containerColor = Color.White,
                tonalElevation = 0.dp,
            ) {
                NavigationBarItem(
                    selected = vm.tab == MainTab.VAULT,
                    onClick = { vm.selectTab(MainTab.VAULT) },
                    icon = { Icon(Icons.Filled.Lock, contentDescription = "Vault") },
                    label = { Text("Vault") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = BlueVaultColors.PrimaryDark,
                        selectedTextColor = BlueVaultColors.PrimaryDark,
                        indicatorColor = BlueVaultColors.PrimaryContainer,
                        unselectedIconColor = BlueVaultColors.OnSurfaceVariant,
                        unselectedTextColor = BlueVaultColors.OnSurfaceVariant,
                    ),
                )
                NavigationBarItem(
                    selected = vm.tab == MainTab.GENERATOR,
                    onClick = { vm.selectTab(MainTab.GENERATOR) },
                    icon = { Icon(Icons.Filled.VpnKey, contentDescription = "Generator") },
                    label = { Text("Generator") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = BlueVaultColors.PrimaryDark,
                        selectedTextColor = BlueVaultColors.PrimaryDark,
                        indicatorColor = BlueVaultColors.PrimaryContainer,
                        unselectedIconColor = BlueVaultColors.OnSurfaceVariant,
                        unselectedTextColor = BlueVaultColors.OnSurfaceVariant,
                    ),
                )
                NavigationBarItem(
                    selected = vm.tab == MainTab.SETTINGS,
                    onClick = { vm.selectTab(MainTab.SETTINGS) },
                    icon = { Icon(Icons.Filled.Settings, contentDescription = "Settings") },
                    label = { Text("Settings") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = BlueVaultColors.PrimaryDark,
                        selectedTextColor = BlueVaultColors.PrimaryDark,
                        indicatorColor = BlueVaultColors.PrimaryContainer,
                        unselectedIconColor = BlueVaultColors.OnSurfaceVariant,
                        unselectedTextColor = BlueVaultColors.OnSurfaceVariant,
                    ),
                )
            }
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            when (vm.tab) {
                MainTab.VAULT -> VaultHomeTab(vm)
                MainTab.GENERATOR -> GeneratorTab(vm)
                MainTab.SETTINGS -> SettingsTab(vm)
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Vault home
// ---------------------------------------------------------------------------

@Composable
private fun VaultHomeTab(vm: VaultViewModel) {
    var query by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("All") }
    var weakOnly by remember { mutableStateOf(false) }

    val reusedPasswords = remember(vm.entries.toList()) {
        vm.entries
            .filter { it.password.isNotEmpty() }
            .groupBy { it.password }
            .filter { it.value.size > 1 }
            .keys
            .toSet()
    }
    val weakCount = vm.entries.count {
        it.password.isNotEmpty() && PasswordTools.strengthOf(it.password).score <= 1
    }
    val healthPercent = if (vm.entries.isEmpty()) {
        100
    } else {
        val problems = weakCount + reusedPasswords.size
        (100 - (problems * 100 / vm.entries.size)).coerceIn(0, 100)
    }

    val filtered = vm.entries.filter { entry ->
        val matchesQuery = query.isBlank() ||
            entry.title.contains(query, ignoreCase = true) ||
            entry.username.contains(query, ignoreCase = true) ||
            entry.url.contains(query, ignoreCase = true)
        val matchesCategory = selectedCategory == "All" ||
            selectedCategory == "Favorites" && entry.favorite ||
            entry.category == selectedCategory
        val matchesWeak = !weakOnly ||
            (entry.password.isNotEmpty() &&
                PasswordTools.strengthOf(entry.password).score <= 1)
        matchesQuery && matchesCategory && matchesWeak
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                start = 20.dp, end = 20.dp, top = 16.dp, bottom = 96.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Header
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LogoMark(44.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            "BlueVault",
                            style = MaterialTheme.typography.titleLarge,
                            fontSize = 20.sp,
                        )
                        Text(
                            "${vm.entries.size} " +
                                if (vm.entries.size == 1) "entry" else "entries",
                            style = MaterialTheme.typography.bodySmall,
                            color = BlueVaultColors.OnSurfaceVariant,
                        )
                    }
                    SoftIconButton(
                        icon = Icons.Filled.Lock,
                        contentDescription = "Lock vault",
                        onClick = { vm.lock() },
                    )
                }
            }

            // Search
            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = {
                        Text("Search titles, usernames, sites…", color = BlueVaultColors.OnSurfaceVariant)
                    },
                    leadingIcon = {
                        Icon(Icons.Filled.Search, contentDescription = null, tint = BlueVaultColors.Primary)
                    },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { query = "" }) {
                                Icon(
                                    Icons.Filled.Close,
                                    contentDescription = "Clear search",
                                    tint = BlueVaultColors.OnSurfaceVariant,
                                )
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(50),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = BlueVaultColors.Primary,
                        unfocusedBorderColor = BlueVaultColors.Outline,
                        focusedContainerColor = BlueVaultColors.SurfaceSoft,
                        unfocusedContainerColor = BlueVaultColors.SurfaceSoft,
                        cursorColor = BlueVaultColors.Primary,
                    ),
                )
            }

            // Health card
            if (vm.entries.isNotEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = BlueVaultColors.Primary,
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    Brush.horizontalGradient(
                                        listOf(
                                            BlueVaultColors.Primary,
                                            BlueVaultColors.PrimaryDark,
                                        )
                                    )
                                )
                                .then(
                                    if (weakCount > 0) {
                                        Modifier.clickable { weakOnly = !weakOnly }
                                    } else {
                                        Modifier
                                    }
                                )
                                .padding(20.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        "Vault health",
                                        color = Color.White.copy(alpha = 0.85f),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Row(verticalAlignment = Alignment.Bottom) {
                                        Text(
                                            "$healthPercent%",
                                            color = Color.White,
                                            style = MaterialTheme.typography.headlineMedium,
                                            fontSize = 34.sp,
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            when {
                                                weakCount > 0 && reusedPasswords.isNotEmpty() ->
                                                    "$weakCount weak · reused passwords found"
                                                weakCount > 0 ->
                                                    "$weakCount weak password" +
                                                        if (weakCount == 1) "" else "s"
                                                reusedPasswords.isNotEmpty() ->
                                                    "Some passwords are reused"
                                                else -> "Looking strong"
                                            },
                                            color = Color.White.copy(alpha = 0.85f),
                                            style = MaterialTheme.typography.bodySmall,
                                            modifier = Modifier.padding(bottom = 6.dp),
                                        )
                                    }
                                }
                                if (weakCount > 0) {
                                    Surface(
                                        shape = RoundedCornerShape(50),
                                        color = Color.White,
                                        modifier = Modifier.padding(start = 12.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                if (weakOnly) "Show all" else "Review",
                                                color = BlueVaultColors.PrimaryDark,
                                                style = MaterialTheme.typography.labelLarge,
                                                fontSize = 13.sp,
                                            )
                                            Spacer(Modifier.width(4.dp))
                                            Icon(
                                                Icons.Filled.ArrowForward,
                                                contentDescription = null,
                                                tint = BlueVaultColors.PrimaryDark,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Category chips
            item {
                val chips = buildList {
                    add("All")
                    add("Favorites")
                    addAll(CATEGORIES)
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(chips) { chip ->
                        val selected = chip == selectedCategory
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (selected) BlueVaultColors.Primary else Color.White,
                            border = BorderStroke(
                                1.dp,
                                if (selected) BlueVaultColors.Primary else BlueVaultColors.Outline,
                            ),
                            modifier = Modifier.clickable {
                                selectedCategory = chip
                                vm.bumpInteraction()
                            },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (chip == "Favorites") {
                                    Icon(
                                        Icons.Filled.Star,
                                        contentDescription = null,
                                        tint = if (selected) Color.White else BlueVaultColors.Primary,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(Modifier.width(6.dp))
                                }
                                Text(
                                    chip,
                                    color = if (selected) Color.White else BlueVaultColors.OnSurfaceVariant,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontSize = 13.sp,
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    when (chip) {
                                        "All" -> vm.entries.size.toString()
                                        "Favorites" -> vm.entries.count { it.favorite }.toString()
                                        else -> vm.entries.count { it.category == chip }.toString()
                                    },
                                    color = if (selected) Color.White.copy(alpha = 0.8f)
                                    else BlueVaultColors.OutlineStrong,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                }
            }

            if (weakOnly) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "Showing weak passwords only",
                            style = MaterialTheme.typography.bodyMedium,
                            color = BlueVaultColors.PrimaryDark,
                            fontWeight = FontWeight.Medium,
                        )
                        Spacer(Modifier.width(8.dp))
                        IconButton(onClick = { weakOnly = false }) {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = "Clear weak filter",
                                tint = BlueVaultColors.Primary,
                            )
                        }
                    }
                }
            }

            // Entries / empty states
            when {
                vm.entries.isEmpty() -> {
                    item {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 48.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Surface(shape = CircleShape, color = BlueVaultColors.PrimaryContainer) {
                                Box(
                                    Modifier
                                        .size(96.dp)
                                        .padding(24.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        Icons.Filled.Lock,
                                        contentDescription = null,
                                        tint = BlueVaultColors.Primary,
                                        modifier = Modifier.size(44.dp),
                                    )
                                }
                            }
                            Spacer(Modifier.height(20.dp))
                            Text(
                                "Your vault is empty",
                                style = MaterialTheme.typography.titleLarge,
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                "Add your first login — it stays encrypted\non this device only.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = BlueVaultColors.OnSurfaceVariant,
                            )
                            Spacer(Modifier.height(20.dp))
                            PrimaryButton(
                                text = "Add an entry",
                                onClick = { vm.openNewEntry() },
                                icon = Icons.Filled.Add,
                            )
                        }
                    }
                }
                filtered.isEmpty() -> {
                    item {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 48.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Icon(
                                Icons.Filled.Search,
                                contentDescription = null,
                                tint = BlueVaultColors.OutlineStrong,
                                modifier = Modifier.size(48.dp),
                            )
                            Spacer(Modifier.height(12.dp))
                            Text(
                                "No matches found",
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "Try a different search or category.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = BlueVaultColors.OnSurfaceVariant,
                            )
                        }
                    }
                }
                else -> {
                    items(filtered, key = { it.id }) { entry ->
                        EntryRow(
                            entry = entry,
                            isReused = entry.password.isNotEmpty() &&
                                reusedPasswords.contains(entry.password),
                            onClick = { vm.openEntry(entry.id) },
                            onToggleFavorite = { vm.toggleFavorite(entry.id) },
                        )
                    }
                }
            }
        }

        if (vm.entries.isNotEmpty()) {
            FloatingActionButton(
                onClick = { vm.openNewEntry() },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(20.dp),
                containerColor = BlueVaultColors.Primary,
                contentColor = Color.White,
                shape = RoundedCornerShape(18.dp),
            ) {
                Icon(Icons.Filled.Add, contentDescription = "New entry")
            }
        }
    }
}

@Composable
private fun EntryRow(
    entry: VaultEntry,
    isReused: Boolean,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
) {
    Card(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        border = BorderStroke(1.dp, BlueVaultColors.Outline),
        elevation = CardDefaults.cardElevation(0.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(shape = CircleShape, color = BlueVaultColors.PrimaryContainer) {
                Box(
                    Modifier
                        .size(48.dp)
                        .padding(12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        categoryIcon(entry.category),
                        contentDescription = null,
                        tint = BlueVaultColors.Primary,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        entry.title.ifBlank { "Untitled" },
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (isReused) {
                        Spacer(Modifier.width(8.dp))
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = BlueVaultColors.SecondaryContainer,
                        ) {
                            Text(
                                "REUSED",
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                style = MaterialTheme.typography.bodySmall,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.8.sp,
                                color = BlueVaultColors.PrimaryDark,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    listOf(entry.username, entry.category)
                        .filter { it.isNotBlank() }
                        .joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = BlueVaultColors.OnSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = onToggleFavorite) {
                Icon(
                    if (entry.favorite) Icons.Filled.Star else Icons.Filled.StarBorder,
                    contentDescription = if (entry.favorite) "Remove favorite" else "Favorite",
                    tint = if (entry.favorite) BlueVaultColors.Primary
                    else BlueVaultColors.OutlineStrong,
                )
            }
            Icon(
                Icons.Filled.ChevronRight,
                contentDescription = null,
                tint = BlueVaultColors.OutlineStrong,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Entry detail
// ---------------------------------------------------------------------------

@Composable
private fun DetailScreen(vm: VaultViewModel, entryId: String) {
    val entry = vm.entryById(entryId)
    if (entry == null) {
        LaunchedEffect(Unit) { vm.goHome() }
        return
    }

    val context = LocalContext.current
    val copy = rememberCopyAction(vm.clipboardClearSeconds)
    var revealed by remember(entryId) { mutableStateOf(false) }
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
                onClick = { vm.goHome() },
            )
            Spacer(Modifier.weight(1f))
            SoftIconButton(
                icon = Icons.Filled.Edit,
                contentDescription = "Edit entry",
                onClick = { vm.openEdit(entry.id) },
            )
            Spacer(Modifier.width(10.dp))
            Surface(shape = CircleShape, color = BlueVaultColors.PrimaryContainer) {
                IconButton(onClick = { showDelete = true }) {
                    Icon(Icons.Filled.Delete, contentDescription = "Delete entry", tint = DangerRed)
                }
            }
        }

        Spacer(Modifier.height(24.dp))
        Surface(shape = CircleShape, color = BlueVaultColors.PrimaryContainer) {
            Box(
                Modifier
                    .size(72.dp)
                    .padding(18.dp),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    categoryIcon(entry.category),
                    contentDescription = null,
                    tint = BlueVaultColors.Primary,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                entry.title.ifBlank { "Untitled" },
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.weight(1f, fill = false),
                maxLines = 2,
            )
            Spacer(Modifier.width(12.dp))
            IconButton(onClick = { vm.toggleFavorite(entry.id) }) {
                Icon(
                    if (entry.favorite) Icons.Filled.Star else Icons.Filled.StarBorder,
                    contentDescription = "Toggle favorite",
                    tint = if (entry.favorite) BlueVaultColors.Primary
                    else BlueVaultColors.OutlineStrong,
                    modifier = Modifier.size(28.dp),
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Surface(shape = RoundedCornerShape(50), color = BlueVaultColors.PrimaryContainer) {
                Text(
                    entry.category,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                    style = MaterialTheme.typography.labelLarge,
                    fontSize = 12.sp,
                    color = BlueVaultColors.PrimaryDark,
                )
            }
            if (entry.password.isNotEmpty() &&
                PasswordTools.strengthOf(entry.password).score <= 1
            ) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = BlueVaultColors.SecondaryContainer,
                ) {
                    Text(
                        "Weak password",
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                        style = MaterialTheme.typography.labelLarge,
                        fontSize = 12.sp,
                        color = BlueVaultColors.PrimaryDark,
                    )
                }
            }
        }
        Text(
            "Updated ${formatDate(entry.updatedAt)}",
            style = MaterialTheme.typography.bodySmall,
            color = BlueVaultColors.OnSurfaceVariant,
            modifier = Modifier.padding(top = 10.dp),
        )

        Spacer(Modifier.height(24.dp))
        SectionLabel("Login")
        Spacer(Modifier.height(10.dp))
        DetailField(
            label = "Username",
            value = entry.username,
            icon = Icons.Filled.Person,
            onCopy = if (entry.username.isNotEmpty()) ({ copy(entry.username) }) else null,
        )
        Spacer(Modifier.height(10.dp))
        DetailField(
            label = "Password",
            value = if (revealed) entry.password else "••••••••••••",
            icon = Icons.Filled.Lock,
            monospace = true,
            onCopy = if (entry.password.isNotEmpty()) ({ copy(entry.password) }) else null,
            trailing = {
                if (entry.password.isNotEmpty()) {
                    IconButton(onClick = { revealed = !revealed }) {
                        Icon(
                            if (revealed) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                            contentDescription = if (revealed) "Hide" else "Show",
                            tint = BlueVaultColors.Primary,
                        )
                    }
                }
            },
        )
        if (entry.password.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            StrengthMeter(entry.password)
        }

        if (entry.url.isNotBlank()) {
            Spacer(Modifier.height(20.dp))
            SectionLabel("Website")
            Spacer(Modifier.height(10.dp))
            DetailField(
                label = "Site / app",
                value = entry.url,
                icon = Icons.Filled.Language,
                trailing = {
                    IconButton(onClick = { openUrl(context, entry.url) }) {
                        Icon(
                            Icons.Filled.OpenInNew,
                            contentDescription = "Open website",
                            tint = BlueVaultColors.Primary,
                        )
                    }
                },
            )
        }

        if (entry.notes.isNotBlank()) {
            Spacer(Modifier.height(20.dp))
            SectionLabel("Notes")
            Spacer(Modifier.height(10.dp))
            DetailField(
                label = "Note",
                value = entry.notes,
                icon = Icons.Filled.Description,
                singleLineValue = false,
            )
        }

        Spacer(Modifier.height(28.dp))
        PrimaryButton(
            text = "Edit entry",
            onClick = { vm.openEdit(entry.id) },
            modifier = Modifier.fillMaxWidth(),
            icon = Icons.Filled.Edit,
        )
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

    if (showDelete) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showDelete = false },
            containerColor = Color.White,
            shape = RoundedCornerShape(24.dp),
            title = { Text("Delete this entry?") },
            text = {
                Text(
                    "“${entry.title}” will be permanently removed from your vault. " +
                        "This cannot be undone.",
                    color = BlueVaultColors.OnSurfaceVariant,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDelete = false
                        vm.deleteEntry(entry.id)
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

@Composable
private fun DetailField(
    label: String,
    value: String,
    icon: ImageVector,
    monospace: Boolean = false,
    singleLineValue: Boolean = true,
    onCopy: (() -> Unit)? = null,
    trailing: @Composable (RowScope.() -> Unit)? = null,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = BlueVaultColors.SurfaceSoft,
        border = BorderStroke(1.dp, BlueVaultColors.Outline),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, tint = BlueVaultColors.Primary, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    label.uppercase(Locale.ROOT),
                    style = MaterialTheme.typography.bodySmall,
                    fontSize = 10.sp,
                    letterSpacing = 1.sp,
                    fontWeight = FontWeight.Bold,
                    color = BlueVaultColors.OnSurfaceVariant,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    value.ifBlank { "—" },
                    style = if (monospace) MaterialTheme.typography.bodyLarge.copy(
                        fontFamily = FontFamily.Monospace,
                    ) else MaterialTheme.typography.bodyLarge,
                    color = if (value.isBlank()) BlueVaultColors.OnSurfaceVariant
                    else BlueVaultColors.OnBackground,
                    maxLines = if (singleLineValue) 1 else Int.MAX_VALUE,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (onCopy != null) {
                IconButton(onClick = onCopy) {
                    Icon(
                        Icons.Filled.ContentCopy,
                        contentDescription = "Copy $label",
                        tint = BlueVaultColors.Primary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            trailing?.invoke(this)
        }
    }
}
