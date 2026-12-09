package it.domss.finanzepersonali

import android.content.Context
import android.content.ContextWrapper
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

/** Stato del sensore biometrico sul dispositivo. */
enum class BiometricAvailability { AVAILABLE, NOT_ENROLLED, NO_HARDWARE, UNAVAILABLE }

/**
 * Sblocco dell'app con impronta o riconoscimento del volto.
 *
 * La sessione Supabase resta cifrata nel Keystore come prima; quando lo sblocco è attivo,
 * l'app non mostra i dati finché l'utente non supera la verifica biometrica.
 */
class BiometricLock(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("finance_security", Context.MODE_PRIVATE)

    var enabled: Boolean
        get() = prefs.getBoolean("biometric_enabled", false)
        set(value) { prefs.edit().putBoolean("biometric_enabled", value).apply() }

    companion object {
        /** Dopo quanto tempo in background l'app chiede di nuovo lo sblocco. */
        const val RELOCK_AFTER_MS = 60_000L

        fun availability(context: Context): BiometricAvailability =
            when (BiometricManager.from(context).canAuthenticate(BIOMETRIC_WEAK)) {
                BiometricManager.BIOMETRIC_SUCCESS -> BiometricAvailability.AVAILABLE
                BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> BiometricAvailability.NOT_ENROLLED
                BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE -> BiometricAvailability.NO_HARDWARE
                else -> BiometricAvailability.UNAVAILABLE
            }

        fun availabilityMessage(availability: BiometricAvailability): String = when (availability) {
            BiometricAvailability.AVAILABLE -> "Impronta o volto disponibili su questo telefono."
            BiometricAvailability.NOT_ENROLLED -> "Nessuna impronta o volto registrati. Aggiungili nelle impostazioni di sicurezza del telefono."
            BiometricAvailability.NO_HARDWARE -> "Questo telefono non ha un sensore biometrico compatibile."
            BiometricAvailability.UNAVAILABLE -> "Il sensore biometrico non è disponibile in questo momento."
        }

        /**
         * Mostra la richiesta di sblocco di sistema.
         * [onUsePassword] viene chiamato quando l'utente sceglie "Usa email e password";
         * [onError] riceve null se l'utente ha solo chiuso la richiesta.
         */
        fun authenticate(
            activity: FragmentActivity,
            title: String,
            subtitle: String,
            negativeText: String,
            onSuccess: () -> Unit,
            onUsePassword: () -> Unit,
            onError: (String?) -> Unit,
        ) {
            val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onSuccess()
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    when (errorCode) {
                        BiometricPrompt.ERROR_NEGATIVE_BUTTON -> onUsePassword()
                        BiometricPrompt.ERROR_USER_CANCELED, BiometricPrompt.ERROR_CANCELED -> onError(null)
                        else -> onError(errString.toString())
                    }
                }
                // Un tentativo non riconosciuto non chiude la richiesta: il sistema permette di riprovare.
                override fun onAuthenticationFailed() = Unit
            })
            val info = BiometricPrompt.PromptInfo.Builder()
                .setTitle(title)
                .setSubtitle(subtitle)
                .setAllowedAuthenticators(BIOMETRIC_WEAK)
                .setNegativeButtonText(negativeText)
                .setConfirmationRequired(false)
                .build()
            prompt.authenticate(info)
        }
    }
}

/** Recupera la FragmentActivity che ospita la UI Compose. */
tailrec fun Context.findFragmentActivity(): FragmentActivity? = when (this) {
    is FragmentActivity -> this
    is ContextWrapper -> baseContext.findFragmentActivity()
    else -> null
}
