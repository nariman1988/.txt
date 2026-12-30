package com.bluevault.app

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.viewmodel.compose.viewModel
import com.bluevault.app.ui.BlueVaultApp
import com.bluevault.app.ui.BlueVaultColors
import com.bluevault.app.ui.BlueVaultTheme

/**
 * BlueVault — a minimal, white-and-blue password organizer.
 *
 * Everything is stored encrypted on-device (see VaultStore / Crypto).
 * No account, no network permission, no tracking.
 */
class MainActivity : FragmentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val biometricSupported = isBiometricSupported()

        setContent {
            val vm: VaultViewModel = viewModel()
            BlueVaultTheme {
                Surface(
                    modifier = Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(WindowInsets.systemBars),
                    color = BlueVaultColors.Background,
                ) {
                    BlueVaultApp(
                        vm = vm,
                        biometricSupported = biometricSupported,
                        onBiometricUnlock = { showBiometricPrompt(vm) },
                    )
                }
            }
        }
    }

    private fun isBiometricSupported(): Boolean {
        return try {
            val manager = BiometricManager.from(this)
            manager.canAuthenticate(
                BiometricManager.Authenticators.BIOMETRIC_WEAK
            ) == BiometricManager.BIOMETRIC_SUCCESS
        } catch (_: Exception) {
            false
        }
    }

    private fun showBiometricPrompt(vm: VaultViewModel) {
        val executor = ContextCompat.getMainExecutor(this)
        val prompt = BiometricPrompt(
            this,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(
                    result: BiometricPrompt.AuthenticationResult,
                ) {
                    super.onAuthenticationSucceeded(result)
                    // Biometric OK -> decrypt the stored master password
                    // in memory and run the normal unlock path.
                    vm.unlockWithBiometric()
                }

                override fun onAuthenticationError(
                    errorCode: Int,
                    errString: CharSequence,
                ) {
                    super.onAuthenticationError(errorCode, errString)
                    if (errorCode != BiometricPrompt.ERROR_NEGATIVE_BUTTON) {
                        vm.setError(errString.toString())
                    }
                }
            },
        )
        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock BlueVault")
            .setSubtitle("Use your fingerprint or face to open your vault")
            .setNegativeButtonText("Use master password")
            .setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_WEAK
            )
            .build()
        prompt.authenticate(promptInfo)
    }
}
