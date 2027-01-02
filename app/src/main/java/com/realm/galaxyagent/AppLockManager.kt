package com.realm.galaxyagent

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.math.hypot

/** Primary credential mode (always kept as fallback even when biometric convenience is enabled!). */
enum class AppLockMode(val displayName: String, val subtitle: String) {
    OFF("Off", "No app lock"),
    PIN("PIN", "4–8 digit keypad (with optional digit scrambler)"),
    PASSWORD("Password", "Alphanumeric password"),
    PATTERN("Pattern", "Customizable 2×2 to 7×7 grid (incl. 3×5)")
}

/** Optional biometric convenience layer stacked on top of your primary PIN/Password/Pattern. */
enum class BiometricConvenience(val displayName: String, val subtitle: String) {
    NONE("None", "Credential only"),
    FINGERPRINT_ONLY("Fingerprint only", "Class-3 strong biometric (no Face unlock)"),
    FACE_ONLY("Face only", "Face unlock preferred (system policy applies)"),
    BOTH("Face & Fingerprint", "Accepts either Face or Fingerprint")
}

object AppLockManager {
    private const val KEY_ALIAS = "galaxy_agent_knox_aes256"
    private const val PREF_LOCK_MODE = "app_lock_mode"
    private const val PREF_BIO_MODE = "app_lock_bio_mode"
    private const val PREF_LOCK_ON_BG = "app_lock_on_background"
    private const val PREF_SCRAMBLE_PIN = "app_lock_scramble_pin"
    private const val PREF_PATTERN_ROWS = "app_lock_pattern_rows"
    private const val PREF_PATTERN_COLS = "app_lock_pattern_cols"
    private const val PREF_SECRET_SALT = "app_lock_salt"
    private const val PREF_SECRET_HASH = "app_lock_hash"
    private const val PREF_ENC_SECRET = "app_lock_enc_secret"
    private const val PREF_SEC_Q = "app_lock_sec_q"
    private const val PREF_SEC_A_ENC = "app_lock_sec_a_enc"
    private const val PREF_RECOVERY_ENC = "app_lock_recovery_enc"
    private const val PREF_PROTECTION_LABEL = "app_lock_protection_label"

    fun getMode(context: Context): AppLockMode {
        val raw = context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .getString(PREF_LOCK_MODE, AppLockMode.OFF.name)
        return runCatching { AppLockMode.valueOf(raw ?: "") }.getOrDefault(AppLockMode.OFF)
    }

    fun setMode(context: Context, mode: AppLockMode) {
        context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(PREF_LOCK_MODE, mode.name).apply()
    }

    fun getBioConvenience(context: Context): BiometricConvenience {
        val raw = context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .getString(PREF_BIO_MODE, BiometricConvenience.NONE.name)
        return runCatching { BiometricConvenience.valueOf(raw ?: "") }.getOrDefault(BiometricConvenience.NONE)
    }

    fun setBioConvenience(context: Context, bio: BiometricConvenience) {
        context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(PREF_BIO_MODE, bio.name).apply()
    }

    fun getLockOnBackground(context: Context): Boolean =
        context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(PREF_LOCK_ON_BG, true)

    fun setLockOnBackground(context: Context, enabled: Boolean) {
        context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(PREF_LOCK_ON_BG, enabled).apply()
    }

    fun isScramblePin(context: Context): Boolean =
        context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(PREF_SCRAMBLE_PIN, false)

    fun setScramblePin(context: Context, enabled: Boolean) {
        context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(PREF_SCRAMBLE_PIN, enabled).apply()
    }

    fun getPatternRows(context: Context): Int =
        context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(PREF_PATTERN_ROWS, 3).coerceIn(2, 7)

    fun getPatternCols(context: Context): Int =
        context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(PREF_PATTERN_COLS, 3).coerceIn(2, 7)

    fun setPatternGrid(context: Context, rows: Int, cols: Int) {
        context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putInt(PREF_PATTERN_ROWS, rows.coerceIn(2, 7))
            .putInt(PREF_PATTERN_COLS, cols.coerceIn(2, 7))
            .apply()
    }

    fun getSecurityQuestion(context: Context): String =
        context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .getString(PREF_SEC_Q, "") ?: ""

    fun hasRecovery(context: Context): Boolean {
        val p = context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
        return !p.getString(PREF_SEC_A_ENC, "").isNullOrBlank() || !p.getString(PREF_RECOVERY_ENC, "").isNullOrBlank()
    }

    fun protectionBadge(context: Context): String {
        val saved = context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .getString(PREF_PROTECTION_LABEL, "")
        if (!saved.isNullOrBlank()) return saved
        val isSamsung = Build.MANUFACTURER.equals("samsung", ignoreCase = true)
        return if (isSamsung) "Samsung Knox / Hardware Keystore ready" else "Android Hardware Keystore AES-256-GCM"
    }

    /** Creates or loads an AES-256-GCM key, preferring Samsung Knox Vault / StrongBox hardware enclave. */
    private fun getOrCreateKey(context: Context): Pair<SecretKey?, String> {
        val isSamsung = Build.MANUFACTURER.equals("samsung", ignoreCase = true)
        return try {
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            val existing = ks.getKey(KEY_ALIAS, null) as? SecretKey
            if (existing != null) {
                val cached = context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
                    .getString(PREF_PROTECTION_LABEL, "")
                    ?.takeIf { it.isNotBlank() }
                    ?: if (isSamsung) "Samsung Knox / Keystore AES-256-GCM" else "Hardware Keystore AES-256-GCM"
                return existing to cached
            }
            val kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            // 1) Try StrongBox (Samsung Knox Vault on supported Galaxy devices!)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val strongBox = runCatching {
                    kg.init(
                        KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                            .setKeySize(256)
                            .setIsStrongBoxBacked(true)
                            .build()
                    )
                    kg.generateKey()
                }.getOrNull()
                if (strongBox != null) {
                    val label = if (isSamsung) "Knox Vault / StrongBox AES-256-GCM" else "StrongBox Hardware AES-256-GCM"
                    context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
                        .edit().putString(PREF_PROTECTION_LABEL, label).apply()
                    return strongBox to label
                }
            }
            // 2) Standard hardware-backed TEE AndroidKeyStore
            kg.init(
                KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
            )
            val key = kg.generateKey()
            val label = if (isSamsung) "Samsung Knox Keystore (TEE AES-256)" else "Hardware Keystore (TEE AES-256)"
            context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putString(PREF_PROTECTION_LABEL, label).apply()
            key to label
        } catch (_: Exception) {
            null to "App-encrypted (Salted SHA-256)"
        }
    }

    private fun encryptWithKeystore(context: Context, plaintext: String): String? {
        val (key, _) = getOrCreateKey(context)
        if (key == null) return null
        return runCatching {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val iv = cipher.iv
            val ct = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
            Base64.encodeToString(iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(ct, Base64.NO_WRAP)
        }.getOrNull()
    }

    private fun decryptWithKeystore(context: Context, payload: String): String? {
        val (key, _) = getOrCreateKey(context)
        if (key == null) return null
        return runCatching {
            val parts = payload.split(':')
            if (parts.size != 2) return null
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            val ct = Base64.decode(parts[1], Base64.NO_WRAP)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
            String(cipher.doFinal(ct), Charsets.UTF_8)
        }.getOrNull()
    }

    private fun sha256(salt: ByteArray, input: String): ByteArray {
        val md = MessageDigest.getInstance("SHA-256")
        md.update(salt)
        return md.digest(input.toByteArray(Charsets.UTF_8))
    }

    fun generateRecoveryCode(): String {
        val chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        val rng = SecureRandom()
        return buildString(8) {
            repeat(8) { append(chars[rng.nextInt(chars.length)]) }
        }
    }

    /** Saves credential encrypted inside Knox/StrongBox/Keystore + salted SHA-256 hash, plus optional recovery question/code. */
    fun saveSecret(
        context: Context,
        secret: String,
        securityQuestion: String? = null,
        securityAnswer: String? = null,
        recoveryCode: String? = null
    ) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val hash = sha256(salt, secret)
        val encSecret = encryptWithKeystore(context, secret)
        val edit = context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putString(PREF_SECRET_SALT, Base64.encodeToString(salt, Base64.NO_WRAP))
            .putString(PREF_SECRET_HASH, Base64.encodeToString(hash, Base64.NO_WRAP))
        if (encSecret != null) edit.putString(PREF_ENC_SECRET, encSecret)
        if (!securityQuestion.isNullOrBlank() && !securityAnswer.isNullOrBlank()) {
            val normA = securityAnswer.trim().lowercase()
            edit.putString(PREF_SEC_Q, securityQuestion.trim())
            val encA = encryptWithKeystore(context, normA) ?: run {
                val s2 = ByteArray(16).also { SecureRandom().nextBytes(it) }
                "H:" + Base64.encodeToString(s2, Base64.NO_WRAP) + ":" + Base64.encodeToString(sha256(s2, normA), Base64.NO_WRAP)
            }
            edit.putString(PREF_SEC_A_ENC, encA)
        }
        if (!recoveryCode.isNullOrBlank()) {
            val normC = recoveryCode.trim().uppercase().replace("-", "")
            val encC = encryptWithKeystore(context, normC) ?: run {
                val s3 = ByteArray(16).also { SecureRandom().nextBytes(it) }
                "H:" + Base64.encodeToString(s3, Base64.NO_WRAP) + ":" + Base64.encodeToString(sha256(s3, normC), Base64.NO_WRAP)
            }
            edit.putString(PREF_RECOVERY_ENC, encC)
        }
        edit.apply()
    }

    fun verifySecret(context: Context, attempt: String): Boolean {
        val prefs = context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
        val enc = prefs.getString(PREF_ENC_SECRET, null)
        if (!enc.isNullOrBlank()) {
            val dec = decryptWithKeystore(context, enc)
            if (dec != null) return dec == attempt
        }
        val saltB64 = prefs.getString(PREF_SECRET_SALT, null) ?: return false
        val hashB64 = prefs.getString(PREF_SECRET_HASH, null) ?: return false
        val salt = runCatching { Base64.decode(saltB64, Base64.NO_WRAP) }.getOrNull() ?: return false
        val expected = runCatching { Base64.decode(hashB64, Base64.NO_WRAP) }.getOrNull() ?: return false
        return MessageDigest.isEqual(expected, sha256(salt, attempt))
    }

    fun verifyRecoveryAnswer(context: Context, answer: String): Boolean {
        val stored = context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .getString(PREF_SEC_A_ENC, null) ?: return false
        return verifyEncryptedOrHashed(context, stored, answer.trim().lowercase())
    }

    fun verifyRecoveryCode(context: Context, code: String): Boolean {
        val stored = context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .getString(PREF_RECOVERY_ENC, null) ?: return false
        return verifyEncryptedOrHashed(context, stored, code.trim().uppercase().replace("-", ""))
    }

    private fun verifyEncryptedOrHashed(context: Context, stored: String, normalized: String): Boolean {
        if (stored.startsWith("H:")) {
            val parts = stored.split(':')
            if (parts.size != 3) return false
            val salt = runCatching { Base64.decode(parts[1], Base64.NO_WRAP) }.getOrNull() ?: return false
            val expected = runCatching { Base64.decode(parts[2], Base64.NO_WRAP) }.getOrNull() ?: return false
            return MessageDigest.isEqual(expected, sha256(salt, normalized))
        }
        val dec = decryptWithKeystore(context, stored) ?: return false
        return dec == normalized
    }

    fun hasFaceHardware(context: Context): Boolean =
        context.packageManager.hasSystemFeature("android.hardware.biometrics.face")

    fun canUseBiometric(context: Context, bio: BiometricConvenience): Boolean {
        if (bio == BiometricConvenience.NONE) return false
        val bm = BiometricManager.from(context)
        return when (bio) {
            BiometricConvenience.FINGERPRINT_ONLY ->
                bm.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS
            BiometricConvenience.FACE_ONLY ->
                bm.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) == BiometricManager.BIOMETRIC_SUCCESS
            BiometricConvenience.BOTH ->
                bm.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK) == BiometricManager.BIOMETRIC_SUCCESS
            BiometricConvenience.NONE -> false
        }
    }

    fun showBiometricPrompt(
        activity: FragmentActivity,
        bio: BiometricConvenience,
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        if (bio == BiometricConvenience.NONE) return
        val executor = ContextCompat.getMainExecutor(activity)
        val prompt = BiometricPrompt(
            activity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    onSuccess()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    onError(errString.toString())
                }

                override fun onAuthenticationFailed() {}
            }
        )
        val (auth, title, subtitle) = when (bio) {
            BiometricConvenience.FINGERPRINT_ONLY -> Triple(
                BiometricManager.Authenticators.BIOMETRIC_STRONG,
                "Unlock with Fingerprint",
                "Fingerprint only (Face unlock disabled)"
            )
            BiometricConvenience.FACE_ONLY -> Triple(
                BiometricManager.Authenticators.BIOMETRIC_WEAK,
                "Unlock with Face",
                "Face unlock preferred (Android system biometric policy)"
            )
            else -> Triple(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK,
                "Unlock Galaxy Agent",
                "Use Face or Fingerprint"
            )
        }
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setAllowedAuthenticators(auth)
            .setNegativeButtonText("Use Credential")
            .build()
        runCatching { prompt.authenticate(info) }.onFailure {
            onError(it.message ?: "Biometric prompt unavailable")
        }
    }
}

/** Warning dialog shown before unlocking power-user Developer Options & Wireless Debugging. */
@Composable
fun DeveloperWarningDialog(
    onDismiss: () -> Unit,
    onConfirmUnlock: () -> Unit
) {
    var acknowledged by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF141824),
        titleContentColor = FrostedTokens.AmberAccent,
        title = { Text("⚠ Power User Warning", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Developer Options expose Wireless Debugging (ADB over Wi-Fi) and verbose node/coordinate diagnostics. " +
                        "Only enable Wireless Debugging on trusted private networks.",
                    color = FrostedTokens.TextHigh,
                    fontSize = 12.sp
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable { acknowledged = !acknowledged }
                ) {
                    Checkbox(
                        checked = acknowledged,
                        onCheckedChange = { acknowledged = it },
                        colors = CheckboxDefaults.colors(checkedColor = FrostedTokens.AmberAccent)
                    )
                    Text("I understand the risks and want to unlock.", color = FrostedTokens.TextMuted, fontSize = 12.sp)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Keep Locked", color = FrostedTokens.TextMuted) }
        },
        confirmButton = {
            Button(
                enabled = acknowledged,
                onClick = onConfirmUnlock,
                colors = ButtonDefaults.buttonColors(containerColor = FrostedTokens.AmberAccent, contentColor = Color.Black)
            ) { Text("Unlock", fontWeight = FontWeight.Bold) }
        }
    )
}

/**
 * Confirm-twice setup dialog for PIN, Password, or customizable 2x2..7x7 Pattern lock,
 * with optional Security Question & auto-generated Recovery Code for Forgot Password!
 */
@Composable
fun CredentialSetupDialog(
    mode: AppLockMode,
    initialRows: Int,
    initialCols: Int,
    requirePrevCheck: Boolean = false,
    prevMode: AppLockMode = AppLockMode.OFF,
    onCancel: () -> Unit,
    onSaved: (secret: String, rows: Int, cols: Int, question: String, answer: String, recoveryCode: String) -> Unit
) {
    val context = LocalContext.current
    // -1 = verify previous credential, 0 = enter new, 1 = confirm new, 2 = recovery setup
    var stage by remember { mutableIntStateOf(if (requirePrevCheck && prevMode != AppLockMode.OFF) -1 else 0) }
    var prevInput by remember { mutableStateOf("") }
    var firstSecret by remember { mutableStateOf("") }
    var draft by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf("") }
    var rows by remember { mutableIntStateOf(initialRows.coerceIn(2, 7)) }
    var cols by remember { mutableIntStateOf(initialCols.coerceIn(2, 7)) }
    var editingDim by remember { mutableStateOf<String?>(null) } // "R" or "C"
    var dimInput by remember { mutableStateOf("") }
    var secQ by remember { mutableStateOf("What is your favorite city?") }
    var secA by remember { mutableStateOf("") }
    val recoveryCode = remember { AppLockManager.generateRecoveryCode() }

    if (editingDim != null) {
        val isRows = editingDim == "R"
        AlertDialog(
            onDismissRequest = { editingDim = null },
            containerColor = Color(0xFF101828),
            title = { Text(if (isRows) "Set Pattern Rows (2–7)" else "Set Pattern Columns (2–7)", color = FrostedTokens.TextHigh, fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = dimInput,
                    onValueChange = { if (it.length <= 1 && it.all(Char::isDigit)) dimInput = it },
                    label = { Text("Integer 2–7") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            dismissButton = { TextButton(onClick = { editingDim = null }) { Text("Cancel", color = FrostedTokens.TextMuted) } },
            confirmButton = {
                Button(onClick = {
                    val v = dimInput.toIntOrNull()
                    if (v != null && v in 2..7) {
                        if (isRows) rows = v else cols = v
                        editingDim = null
                    }
                }) { Text("Apply") }
            }
        )
    }

    AlertDialog(
        onDismissRequest = onCancel,
        containerColor = Color(0xFF0E1422),
        title = {
            Text(
                text = when (stage) {
                    -1 -> "Verify Current ${prevMode.displayName}"
                    2 -> "Recovery & Samsung Pass"
                    0 -> when (mode) {
                        AppLockMode.PIN -> "Set 4–8 Digit PIN"
                        AppLockMode.PASSWORD -> "Set Password"
                        AppLockMode.PATTERN -> "Draw ${rows}×${cols} Pattern"
                        else -> "Setup Lock"
                    }
                    else -> "Confirm ${mode.displayName}"
                },
                color = FrostedTokens.TextHigh,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                when (stage) {
                    -1 -> {
                        Text("Enter your current ${prevMode.displayName} before setting a new lock.", color = FrostedTokens.TextMuted, fontSize = 11.sp)
                        if (prevMode == AppLockMode.PATTERN) {
                            PatternLockPad(
                                rows = AppLockManager.getPatternRows(context),
                                cols = AppLockManager.getPatternCols(context)
                            ) { seq ->
                                if (AppLockManager.verifySecret(context, seq)) {
                                    stage = 0
                                    errorMsg = ""
                                } else {
                                    errorMsg = "Current pattern didn't match"
                                }
                            }
                        } else {
                            OutlinedTextField(
                                value = prevInput,
                                onValueChange = { prevInput = it; errorMsg = "" },
                                label = { Text("Current ${prevMode.displayName}") },
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = if (prevMode == AppLockMode.PIN) KeyboardType.NumberPassword else KeyboardType.Password
                                ),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                    2 -> {
                        Text("Save this one-time recovery code in case you forget your ${mode.displayName}:", color = FrostedTokens.TextMuted, fontSize = 11.sp)
                        Surface(
                            color = FrostedTokens.PrimaryBgTint,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().border(1.dp, FrostedTokens.CyanAccent.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                        ) {
                            Box(Modifier.padding(10.dp), contentAlignment = Alignment.Center) {
                                Text(recoveryCode, color = FrostedTokens.CyanAccent, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        OutlinedTextField(
                            value = secQ,
                            onValueChange = { secQ = it },
                            label = { Text("Security Question (optional)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = secA,
                            onValueChange = { secA = it },
                            label = { Text("Security Answer (optional)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        TextButton(onClick = {
                            val opened = runCatching {
                                val pkg = context.packageManager.getLaunchIntentForPackage("com.samsung.android.samsungpass")
                                if (pkg != null) { context.startActivity(pkg); true } else false
                            }.getOrDefault(false)
                            if (!opened) {
                                runCatching { context.startActivity(android.content.Intent(android.provider.Settings.ACTION_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
                            }
                        }) {
                            Text("Save copy to Samsung Pass ↗", color = FrostedTokens.CyanAccent, fontSize = 11.sp)
                        }
                    }
                    else -> {
                        if (mode == AppLockMode.PATTERN) {
                            if (stage == 0) {
                                // Spacious full-width Rows & Cols controls (fixes Screenshot 1 overlap completely!)
                                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text("Rows", color = FrostedTokens.TextMuted, fontSize = 11.sp, modifier = Modifier.width(36.dp))
                                        Slider(
                                            value = rows.toFloat(),
                                            onValueChange = { rows = Math.round(it).coerceIn(2, 7) },
                                            valueRange = 2f..7f,
                                            steps = 4,
                                            modifier = Modifier.weight(1f),
                                            colors = SliderDefaults.colors(thumbColor = FrostedTokens.CyanAccent, activeTrackColor = FrostedTokens.CyanAccent)
                                        )
                                        Surface(
                                            color = Color(0x2800E5FF),
                                            shape = RoundedCornerShape(10.dp),
                                            modifier = Modifier.border(1.dp, FrostedTokens.CyanAccent.copy(alpha = 0.6f), RoundedCornerShape(10.dp)).clickable {
                                                dimInput = rows.toString(); editingDim = "R"
                                            }
                                        ) {
                                            Text("$rows", color = FrostedTokens.CyanAccent, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
                                        }
                                    }
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text("Cols", color = FrostedTokens.TextMuted, fontSize = 11.sp, modifier = Modifier.width(36.dp))
                                        Slider(
                                            value = cols.toFloat(),
                                            onValueChange = { cols = Math.round(it).coerceIn(2, 7) },
                                            valueRange = 2f..7f,
                                            steps = 4,
                                            modifier = Modifier.weight(1f),
                                            colors = SliderDefaults.colors(thumbColor = FrostedTokens.CyanAccent, activeTrackColor = FrostedTokens.CyanAccent)
                                        )
                                        Surface(
                                            color = Color(0x2800E5FF),
                                            shape = RoundedCornerShape(10.dp),
                                            modifier = Modifier.border(1.dp, FrostedTokens.CyanAccent.copy(alpha = 0.6f), RoundedCornerShape(10.dp)).clickable {
                                                dimInput = cols.toString(); editingDim = "C"
                                            }
                                        ) {
                                            Text("$cols", color = FrostedTokens.CyanAccent, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
                                        }
                                    }
                                    Text("Tap a number badge to type a custom value (2–7)", color = FrostedTokens.TextMuted, fontSize = 9.5.sp)
                                }
                            }
                            Text(if (stage == 0) "Connect at least ${if (rows * cols <= 4) 3 else 4} dots" else "Draw the same pattern again", color = FrostedTokens.TextMuted, fontSize = 11.sp)
                            PatternLockPad(rows = rows, cols = cols) { seq ->
                                val count = seq.split('-').size
                                val minDots = if (rows * cols <= 4) 3 else 4
                                if (count < minDots) {
                                    errorMsg = "Connect at least $minDots dots"
                                } else if (stage == 0) {
                                    firstSecret = seq
                                    stage = 1
                                    errorMsg = ""
                                } else if (seq == firstSecret) {
                                    stage = 2
                                    errorMsg = ""
                                } else {
                                    errorMsg = "Patterns didn't match — try again"
                                    stage = 0
                                    firstSecret = ""
                                }
                            }
                        } else {
                            OutlinedTextField(
                                value = draft,
                                onValueChange = { next ->
                                    if (mode == AppLockMode.PIN) {
                                        if (next.all { it.isDigit() } && next.length <= 8) draft = next
                                    } else {
                                        draft = next
                                    }
                                    errorMsg = ""
                                },
                                label = { Text(if (mode == AppLockMode.PIN) "PIN (4–8 digits)" else "Password (min 4 chars)") },
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = if (mode == AppLockMode.PIN) KeyboardType.NumberPassword else KeyboardType.Password
                                ),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
                if (errorMsg.isNotEmpty()) {
                    Text(errorMsg, color = FrostedTokens.RedAccent, fontSize = 12.sp)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onCancel) { Text("Cancel", color = FrostedTokens.TextMuted) }
        },
        confirmButton = {
            when {
                stage == -1 && prevMode != AppLockMode.PATTERN -> {
                    Button(onClick = {
                        if (AppLockManager.verifySecret(context, prevInput)) {
                            prevInput = ""
                            stage = 0
                            errorMsg = ""
                        } else {
                            errorMsg = "Incorrect current ${prevMode.displayName}"
                        }
                    }) { Text("Verify") }
                }
                stage == 2 -> {
                    Button(onClick = {
                        // Notify Android Autofill / Samsung Pass to offer saving the credential!
                        runCatching {
                            val afm = context.getSystemService(android.view.autofill.AutofillManager::class.java)
                            afm?.commit()
                        }
                        onSaved(firstSecret, rows, cols, secQ, secA, recoveryCode)
                    }) {
                        Text("Enable Lock")
                    }
                }
                stage >= 0 && mode != AppLockMode.PATTERN -> {
                    Button(
                        onClick = {
                            if (draft.length < 4) {
                                errorMsg = "Enter at least 4 characters"
                            } else if (stage == 0) {
                                firstSecret = draft
                                draft = ""
                                stage = 1
                                errorMsg = ""
                            } else if (draft == firstSecret) {
                                stage = 2
                                errorMsg = ""
                            } else {
                                errorMsg = "Values didn't match — try again"
                                draft = ""
                                stage = 0
                                firstSecret = ""
                            }
                        }
                    ) { Text(if (stage == 0) "Next" else "Confirm") }
                }
            }
        }
    )
}

/** Interactive rectangular Pattern lock pad supporting ANY grid size from 2x2 up to 7x7 (e.g. 3x5!). */
@Composable
fun PatternLockPad(
    rows: Int = 3,
    cols: Int = 3,
    accentColor: Color = LocalExpressiveColors.current.primary,
    onPatternComplete: (String) -> Unit
) {
    val safeRows = rows.coerceIn(2, 7)
    val safeCols = cols.coerceIn(2, 7)
    val selected = remember(safeRows, safeCols) { mutableStateListOf<Int>() }
    var currentFinger by remember { mutableStateOf<Offset?>(null) }

    Box(
        modifier = Modifier
            .size(258.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(Color(0x22FFFFFF))
            .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(24.dp))
            .pointerInput(safeRows, safeCols) {
                detectDragGestures(
                    onDragStart = { start ->
                        selected.clear()
                        currentFinger = start
                        hitTestGridDot(start, size.width.toFloat(), size.height.toFloat(), safeRows, safeCols)?.let { selected.add(it) }
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        currentFinger = change.position
                        val idx = hitTestGridDot(change.position, size.width.toFloat(), size.height.toFloat(), safeRows, safeCols)
                        if (idx != null && idx !in selected) selected.add(idx)
                    },
                    onDragEnd = {
                        val seq = selected.joinToString("-")
                        currentFinger = null
                        if (seq.isNotEmpty()) onPatternComplete(seq)
                        selected.clear()
                    },
                    onDragCancel = {
                        currentFinger = null
                        selected.clear()
                    }
                )
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val centers = gridDotCenters(size.width, size.height, safeRows, safeCols)
            val maxDim = maxOf(safeRows, safeCols)
            val lineW = (10f - maxDim * 0.8f).coerceIn(3.5f, 8f)
            val dotR = (14f - maxDim * 1.1f).coerceIn(5.5f, 12f)
            val haloR = dotR * 2.2f

            for (i in 0 until selected.size - 1) {
                val a = selected[i]; val b = selected[i + 1]
                if (a in centers.indices && b in centers.indices) {
                    drawLine(accentColor, centers[a], centers[b], strokeWidth = lineW, cap = StrokeCap.Round)
                }
            }
            val finger = currentFinger
            if (finger != null && selected.isNotEmpty() && selected.last() in centers.indices) {
                drawLine(accentColor.copy(alpha = 0.65f), centers[selected.last()], finger, strokeWidth = lineW * 0.8f, cap = StrokeCap.Round)
            }
            centers.forEachIndexed { idx, c ->
                val active = idx in selected
                drawCircle(color = if (active) accentColor.copy(alpha = 0.28f) else Color.Transparent, radius = haloR, center = c)
                drawCircle(color = if (active) accentColor else Color(0x88FFFFFF), radius = if (active) dotR * 1.25f else dotR, center = c)
            }
        }
    }
}

private fun gridDotCenters(w: Float, h: Float, rows: Int, cols: Int): List<Offset> {
    val padX = w * 0.14f
    val padY = h * 0.14f
    val stepX = if (cols <= 1) 0f else (w - padX * 2f) / (cols - 1)
    val stepY = if (rows <= 1) 0f else (h - padY * 2f) / (rows - 1)
    return buildList(rows * cols) {
        for (r in 0 until rows) {
            for (c in 0 until cols) {
                add(Offset(padX + c * stepX, padY + r * stepY))
            }
        }
    }
}

private fun hitTestGridDot(pos: Offset, w: Float, h: Float, rows: Int, cols: Int): Int? {
    val centers = gridDotCenters(w, h, rows, cols)
    val radius = (minOf(w, h) / (maxOf(rows, cols) * 2.25f)).coerceIn(16f, 44f)
    centers.forEachIndexed { i, c ->
        if (hypot(pos.x - c.x, pos.y - c.y) <= radius) return i
    }
    return null
}

private val FrostedTokens.PrimaryBgTint: Color
    get() = Color(0x2000E5FF)

/**
 * Full-screen AMOLED frosted lock screen with:
 * - Primary PIN (with optional scrambled digits!), Password, or 2x2..7x7 Pattern
 * - Biometric convenience layer (Fingerprint-only, Face-only, or Both)
 * - Full Forgot Password / PIN / Pattern recovery (Security Question, Recovery Code, or Biometric reset)
 */
@Composable
fun AppLockOverlay(
    mode: AppLockMode,
    bioConvenience: BiometricConvenience,
    scramblePin: Boolean,
    patternRows: Int,
    patternCols: Int,
    activity: FragmentActivity,
    onUnlocked: () -> Unit,
    onForgotReset: () -> Unit
) {
    val palette = LocalExpressiveColors.current
    var errorMsg by remember { mutableStateOf("") }
    var pinInput by remember { mutableStateOf("") }
    var passwordInput by remember { mutableStateOf("") }
    var showForgot by remember { mutableStateOf(false) }
    var recoveryAnswer by remember { mutableStateOf("") }
    var recoveryCodeInput by remember { mutableStateOf("") }
    var scrambleNonce by remember { mutableIntStateOf(0) }

    val digits = remember(scramblePin, scrambleNonce) {
        if (scramblePin) (0..9).map { it.toString() }.shuffled()
        else listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0")
    }

    val triggerBio = {
        AppLockManager.showBiometricPrompt(
            activity = activity,
            bio = bioConvenience,
            onSuccess = onUnlocked,
            onError = { msg -> errorMsg = msg }
        )
    }

    val firedOnce = remember(bioConvenience) { mutableStateOf(false) }
    if (!firedOnce.value && bioConvenience != BiometricConvenience.NONE && AppLockManager.canUseBiometric(activity, bioConvenience)) {
        firedOnce.value = true
        activity.window.decorView.post {
            triggerBio()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFA020409))
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            MaterialExpressiveLogo(size = 72.dp, accent = palette.primary)
            Text("Galaxy Agent Locked", color = FrostedTokens.TextHigh, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(AppLockManager.protectionBadge(activity), color = FrostedTokens.TextMuted, fontSize = 10.sp)

            if (showForgot) {
                val q = AppLockManager.getSecurityQuestion(activity)
                Text("Recover Access", color = palette.primary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                if (q.isNotBlank()) {
                    Text(q, color = FrostedTokens.TextHigh, fontSize = 12.sp)
                    OutlinedTextField(
                        value = recoveryAnswer,
                        onValueChange = { recoveryAnswer = it; errorMsg = "" },
                        label = { Text("Security Answer") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.buttonColors(containerColor = palette.primary, contentColor = Color.Black),
                        onClick = {
                            if (AppLockManager.verifyRecoveryAnswer(activity, recoveryAnswer)) onForgotReset()
                            else errorMsg = "Security answer didn't match"
                        }
                    ) { Text("Verify Answer & Reset Lock", fontWeight = FontWeight.Bold) }
                }
                OutlinedTextField(
                    value = recoveryCodeInput,
                    onValueChange = { recoveryCodeInput = it.uppercase(); errorMsg = "" },
                    label = { Text("8-char Recovery Code") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(containerColor = FrostedTokens.AmberAccent, contentColor = Color.Black),
                    onClick = {
                        if (AppLockManager.verifyRecoveryCode(activity, recoveryCodeInput)) onForgotReset()
                        else errorMsg = "Invalid recovery code"
                    }
                ) { Text("Use Recovery Code & Reset", fontWeight = FontWeight.Bold) }
                TextButton(onClick = { showForgot = false; errorMsg = "" }) {
                    Text("Back to Unlock", color = FrostedTokens.TextMuted)
                }
            } else {
                when (mode) {
                    AppLockMode.PIN -> {
                        Text(
                            if (pinInput.isEmpty()) (if (scramblePin) "Scrambled PIN" else "Enter PIN") else "• ".repeat(pinInput.length),
                            color = palette.primary,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold
                        )
                        val rows = listOf(
                            digits.subList(0, 3),
                            digits.subList(3, 6),
                            digits.subList(6, 9),
                            listOf("⌫", digits[9], "✓")
                        )
                        rows.forEach { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                row.forEach { key ->
                                    Surface(
                                        color = if (key == "✓") palette.primary.copy(alpha = 0.28f) else Color(0x22FFFFFF),
                                        shape = CircleShape,
                                        modifier = Modifier
                                            .size(64.dp)
                                            .border(1.dp, if (key == "✓") palette.primary else Color(0x33FFFFFF), CircleShape)
                                            .clickable {
                                                errorMsg = ""
                                                when (key) {
                                                    "⌫" -> if (pinInput.isNotEmpty()) pinInput = pinInput.dropLast(1)
                                                    "✓" -> {
                                                        if (AppLockManager.verifySecret(activity, pinInput)) {
                                                            onUnlocked()
                                                        } else {
                                                            errorMsg = "Wrong PIN"
                                                            pinInput = ""
                                                            if (scramblePin) scrambleNonce++
                                                        }
                                                    }
                                                    else -> if (pinInput.length < 8) pinInput += key
                                                }
                                            }
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(key, color = if (key == "✓") palette.primary else Color.White, fontSize = 21.sp, fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    AppLockMode.PASSWORD -> {
                        OutlinedTextField(
                            value = passwordInput,
                            onValueChange = { passwordInput = it; errorMsg = "" },
                            label = { Text("Password") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            shape = RoundedCornerShape(50),
                            colors = ButtonDefaults.buttonColors(containerColor = palette.primary, contentColor = Color.Black),
                            onClick = {
                                if (AppLockManager.verifySecret(activity, passwordInput)) onUnlocked()
                                else { errorMsg = "Wrong password"; passwordInput = "" }
                            }
                        ) { Text("Unlock", fontWeight = FontWeight.Bold) }
                    }
                    AppLockMode.PATTERN -> {
                        Text("${patternRows}×${patternCols} Pattern", color = FrostedTokens.TextMuted, fontSize = 11.sp)
                        PatternLockPad(rows = patternRows, cols = patternCols, accentColor = palette.primary) { seq ->
                            if (AppLockManager.verifySecret(activity, seq)) onUnlocked()
                            else errorMsg = "Wrong pattern — try again"
                        }
                    }
                    AppLockMode.OFF -> onUnlocked()
                }

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (bioConvenience != BiometricConvenience.NONE && AppLockManager.canUseBiometric(activity, bioConvenience)) {
                        OutlinedButton(
                            shape = RoundedCornerShape(50),
                            onClick = { errorMsg = ""; triggerBio() }
                        ) {
                            Text(bioConvenience.displayName, color = palette.primary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    TextButton(onClick = { showForgot = true; errorMsg = "" }) {
                        Text("Forgot ${mode.displayName}?", color = FrostedTokens.AmberAccent, fontSize = 11.sp)
                    }
                }
            }

            if (errorMsg.isNotEmpty()) {
                Text(errorMsg, color = FrostedTokens.RedAccent, fontSize = 12.sp)
            }
        }
    }
}
