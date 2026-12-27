package io.github.novicek000.recoveryswaper

import android.app.KeyguardManager
import android.graphics.Color
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.novicek000.recoveryswaper.ui.AppTheme
import io.github.novicek000.recoveryswaper.ui.AppUi

class MainActivity : AppCompatActivity() {
    private val model: MainViewModel by viewModels()
    private var leftAt = 0L
    private var prompting = false
    private var promptedForThisLock = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val state by model.state.collectAsStateWithLifecycle()
            val dark = when (state.settings.theme) {
                ThemeChoice.SYSTEM -> isSystemInDarkTheme()
                ThemeChoice.LIGHT -> false
                ThemeChoice.DARK -> true
            }
            DisposableEffect(dark) {
                val bars = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
                enableEdgeToEdge(bars, bars)
                onDispose {}
            }
            AppTheme(dark) {
                AppUi(state, model, onUnlock = ::unlock, onLockChange = ::changeLock)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        AppUse.shown()
        if (model.state.value.settings.lock && leftAt != 0L && SystemClock.elapsedRealtime() - leftAt > RELOCK_AFTER_MS) {
            model.lock()
        }
    }

    override fun onResume() {
        super.onResume()
        // Ask once by itself; after a cancel the button on the lock screen asks again.
        if (model.state.value.locked && !promptedForThisLock) {
            promptedForThisLock = true
            unlock()
        }
    }

    override fun onStop() {
        super.onStop()
        AppUse.hidden()
        if (isChangingConfigurations || prompting) return
        leftAt = SystemClock.elapsedRealtime()
        promptedForThisLock = false
    }

    private fun unlock() {
        // Someone who removed the screen lock must not be shut out of their backup.
        if (!phoneHasScreenLock()) return model.unlock()
        authenticate(model::unlock)
    }

    private fun changeLock(enabled: Boolean) {
        if (enabled && !phoneHasScreenLock()) return model.tellNoScreenLock()
        authenticate { model.changeSettings { it.copy(lock = enabled) } }
    }

    private fun phoneHasScreenLock() = getSystemService<KeyguardManager>()?.isDeviceSecure == true

    private fun authenticate(onSuccess: () -> Unit) {
        if (prompting) return
        prompting = true
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                prompting = false
                onSuccess()
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                prompting = false
            }
        }
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(getString(R.string.app_name))
            .setSubtitle(getString(R.string.lock_prompt))
            .setAllowedAuthenticators(BIOMETRIC_WEAK or DEVICE_CREDENTIAL)
            .build()
        BiometricPrompt(this, ContextCompat.getMainExecutor(this), callback).authenticate(info)
    }

    private companion object {
        const val RELOCK_AFTER_MS = 60_000L
    }
}
