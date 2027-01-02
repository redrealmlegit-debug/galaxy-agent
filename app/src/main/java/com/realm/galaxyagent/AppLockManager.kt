package com.realm.galaxyagent

import android.content.Context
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import java.security.MessageDigest
import java.security.SecureRandom
import kotlin.math.hypot

/** All requested app lock modes. */
enum class AppLockMode(val displayName: String, val subtitle: String) {
    OFF("Off", "No app lock"),
    FINGERPRINT_ONLY("Fingerprint Only", "Class-3 strong biometric (no Face unlock)"),
    FACE_AND_FINGERPRINT("Face & Fingerprint", "Strong or weak biometrics (both accepted)"),
    PIN("PIN Only", "Custom 4–8 digit numeric keypad"),
    PASSWORD("Password Only", "Custom alphanumeric password"),
    PATTERN("Pattern Only", "Custom 3×3 touch pattern")
}

object AppLockManager {
    private const val PREF_LOCK_MODE = "app_lock_mode"
    private const val PREF_LOCK_ON_BG = "app_lock_on_background"
    private const val PREF_SECRET_SALT = "app_lock_salt"
    private const val PREF_SECRET_HASH = "app_lock_hash"

    fun getMode(context: Context): AppLockMode {
        val raw = context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .getString(PREF_LOCK_MODE, AppLockMode.OFF.name)
        return runCatching { AppLockMode.valueOf(raw ?: "") }.getOrDefault(AppLockMode.OFF)
    }

    fun setMode(context: Context, mode: AppLockMode) {
        context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(PREF_LOCK_MODE, mode.name).apply()
    }

    fun getLockOnBackground(context: Context): Boolean =
        context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(PREF_LOCK_ON_BG, true)

    fun setLockOnBackground(context: Context, enabled: Boolean) {
        context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(PREF_LOCK_ON_BG, enabled).apply()
    }

    fun hasSecret(context: Context): Boolean =
        !context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .getString(PREF_SECRET_HASH, "").isNullOrBlank()

    fun saveSecret(context: Context, secret: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val hash = sha256(salt, secret)
        context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putString(PREF_SECRET_SALT, Base64.encodeToString(salt, Base64.NO_WRAP))
            .putString(PREF_SECRET_HASH, Base64.encodeToString(hash, Base64.NO_WRAP))
            .apply()
    }

    fun verifySecret(context: Context, attempt: String): Boolean {
        val prefs = context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
        val saltB64 = prefs.getString(PREF_SECRET_SALT, null) ?: return false
        val hashB64 = prefs.getString(PREF_SECRET_HASH, null) ?: return false
        val salt = runCatching { Base64.decode(saltB64, Base64.NO_WRAP) }.getOrNull() ?: return false
        val expected = runCatching { Base64.decode(hashB64, Base64.NO_WRAP) }.getOrNull() ?: return false
        val actual = sha256(salt, attempt)
        return MessageDigest.isEqual(expected, actual)
    }

    private fun sha256(salt: ByteArray, input: String): ByteArray {
        val md = MessageDigest.getInstance("SHA-256")
        md.update(salt)
        return md.digest(input.toByteArray(Charsets.UTF_8))
    }

    /** Class-3 BIOMETRIC_STRONG enforces Fingerprint only (excludes Class-2 Face on Galaxy devices). */
    fun canUseFingerprintOnly(context: Context): Boolean {
        val bm = BiometricManager.from(context)
        return bm.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS
    }

    /** Strong or Weak accepts both Fingerprint and Face unlock. */
    fun canUseFaceAndFingerprint(context: Context): Boolean {
        val bm = BiometricManager.from(context)
        val res = bm.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK)
        return res == BiometricManager.BIOMETRIC_SUCCESS
    }

    fun showBiometricPrompt(
        activity: FragmentActivity,
        fingerprintOnly: Boolean,
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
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

                override fun onAuthenticationFailed() {
                    // User can retry cleanly.
                }
            }
        )
        val authenticators = if (fingerprintOnly) {
            BiometricManager.Authenticators.BIOMETRIC_STRONG
        } else {
            BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK
        }
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(if (fingerprintOnly) "Unlock with Fingerprint" else "Unlock Galaxy Agent")
            .setSubtitle(if (fingerprintOnly) "Fingerprint only (Face unlock disabled)" else "Use Face or Fingerprint to continue")
            .setAllowedAuthenticators(authenticators)
            .setNegativeButtonText("Cancel")
            .build()
        runCatching { prompt.authenticate(info) }.onFailure {
            onError(it.message ?: "Biometric prompt unavailable")
        }
    }
}

/** Dramatic warning dialog shown before unlocking power-user Developer Options & Wireless Debugging. */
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
                        "Only enable Wireless Debugging on trusted private networks — leaving it open lets devices on the same network access shell controls.",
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

/** Confirm-twice setup dialog for PIN, Password, or 3x3 Pattern lock. */
@Composable
fun CredentialSetupDialog(
    mode: AppLockMode,
    onCancel: () -> Unit,
    onSaved: (String) -> Unit
) {
    var stage by remember { mutableStateOf(0) } // 0 = enter, 1 = confirm
    var firstSecret by remember { mutableStateOf("") }
    var draft by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onCancel,
        containerColor = Color(0xFF0E1422),
        title = {
            Text(
                text = when (mode) {
                    AppLockMode.PIN -> if (stage == 0) "Set 4–8 Digit PIN" else "Confirm PIN"
                    AppLockMode.PASSWORD -> if (stage == 0) "Set Password" else "Confirm Password"
                    AppLockMode.PATTERN -> if (stage == 0) "Draw Unlock Pattern" else "Confirm Pattern"
                    else -> "Setup Lock"
                },
                color = FrostedTokens.TextHigh,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                if (mode == AppLockMode.PATTERN) {
                    Text(
                        if (stage == 0) "Connect at least 4 dots" else "Draw the same pattern again",
                        color = FrostedTokens.TextMuted,
                        fontSize = 12.sp
                    )
                    PatternLockPad(
                        onPatternComplete = { seq ->
                            if (seq.length < 4) {
                                errorMsg = "Connect at least 4 dots"
                            } else if (stage == 0) {
                                firstSecret = seq
                                stage = 1
                                errorMsg = ""
                            } else if (seq == firstSecret) {
                                onSaved(seq)
                            } else {
                                errorMsg = "Patterns didn't match — try again"
                                stage = 0
                                firstSecret = ""
                            }
                        }
                    )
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
                if (errorMsg.isNotEmpty()) {
                    Text(errorMsg, color = FrostedTokens.RedAccent, fontSize = 12.sp)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onCancel) { Text("Cancel", color = FrostedTokens.TextMuted) }
        },
        confirmButton = {
            if (mode != AppLockMode.PATTERN) {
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
                            onSaved(draft)
                        } else {
                            errorMsg = "Values didn't match — try again"
                            draft = ""
                            stage = 0
                            firstSecret = ""
                        }
                    }
                ) { Text(if (stage == 0) "Next" else "Save") }
            }
        }
    )
}

/** Interactive 3x3 touch-drag Pattern lock pad. */
@Composable
fun PatternLockPad(
    accentColor: Color = LocalExpressiveColors.current.primary,
    onPatternComplete: (String) -> Unit
) {
    val selected = remember { mutableStateListOf<Int>() }
    var currentFinger by remember { mutableStateOf<Offset?>(null) }

    Box(
        modifier = Modifier
            .size(240.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(Color(0x22FFFFFF))
            .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(24.dp))
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { start ->
                        selected.clear()
                        currentFinger = start
                        val idx = hitTestDot(start, size.width.toFloat(), size.height.toFloat())
                        if (idx != null) selected.add(idx)
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        currentFinger = change.position
                        val idx = hitTestDot(change.position, size.width.toFloat(), size.height.toFloat())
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
            val centers = dotCenters(size.width, size.height)
            // Lines between selected dots
            for (i in 0 until selected.size - 1) {
                drawLine(accentColor, centers[selected[i]], centers[selected[i + 1]], strokeWidth = 8f, cap = StrokeCap.Round)
            }
            val finger = currentFinger
            if (finger != null && selected.isNotEmpty()) {
                drawLine(accentColor.copy(alpha = 0.65f), centers[selected.last()], finger, strokeWidth = 6f, cap = StrokeCap.Round)
            }
            // Dots
            centers.forEachIndexed { idx, c ->
                val active = idx in selected
                drawCircle(
                    color = if (active) accentColor.copy(alpha = 0.25f) else Color.Transparent,
                    radius = if (active) 28f else 20f,
                    center = c
                )
                drawCircle(
                    color = if (active) accentColor else Color(0x88FFFFFF),
                    radius = if (active) 12f else 9f,
                    center = c
                )
            }
        }
    }
}

private fun dotCenters(w: Float, h: Float): List<Offset> {
    val xs = listOf(w * 0.2f, w * 0.5f, w * 0.8f)
    val ys = listOf(h * 0.2f, h * 0.5f, h * 0.8f)
    return buildList {
        for (y in ys) for (x in xs) add(Offset(x, y))
    }
}

private fun hitTestDot(pos: Offset, w: Float, h: Float): Int? {
    val centers = dotCenters(w, h)
    val radius = minOf(w, h) * 0.12f
    centers.forEachIndexed { i, c ->
        if (hypot(pos.x - c.x, pos.y - c.y) <= radius) return i
    }
    return null
}

/** Full-screen AMOLED frosted lock screen supporting Fingerprint-only, Face+Fingerprint, PIN, Password, and Pattern. */
@Composable
fun AppLockOverlay(
    mode: AppLockMode,
    activity: FragmentActivity,
    onUnlocked: () -> Unit
) {
    val palette = LocalExpressiveColors.current
    var errorMsg by remember { mutableStateOf("") }
    var pinInput by remember { mutableStateOf("") }
    var passwordInput by remember { mutableStateOf("") }

    val triggerBio = {
        val fpOnly = mode == AppLockMode.FINGERPRINT_ONLY
        AppLockManager.showBiometricPrompt(
            activity = activity,
            fingerprintOnly = fpOnly,
            onSuccess = onUnlocked,
            onError = { msg -> errorMsg = msg }
        )
    }

    LaunchedEffect(mode) {
        if (mode == AppLockMode.FINGERPRINT_ONLY || mode == AppLockMode.FACE_AND_FINGERPRINT) {
            triggerBio()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xF6020409))
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            MaterialExpressiveLogo(size = 76.dp, accent = palette.primary)
            Text("Galaxy Agent Locked", color = FrostedTokens.TextHigh, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(mode.subtitle, color = FrostedTokens.TextMuted, fontSize = 12.sp)

            when (mode) {
                AppLockMode.FINGERPRINT_ONLY, AppLockMode.FACE_AND_FINGERPRINT -> {
                    Button(
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.buttonColors(containerColor = palette.primary, contentColor = Color.Black),
                        onClick = { errorMsg = ""; triggerBio() }
                    ) {
                        Text(
                            if (mode == AppLockMode.FINGERPRINT_ONLY) "Verify Fingerprint" else "Verify Face / Fingerprint",
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                AppLockMode.PIN -> {
                    Text("• ".repeat(pinInput.length).ifEmpty { "Enter PIN" }, color = palette.primary, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    val rows = listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("⌫", "0", "✓"))
                    rows.forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            row.forEach { key ->
                                Surface(
                                    color = if (key == "✓") palette.primary.copy(alpha = 0.28f) else Color(0x22FFFFFF),
                                    shape = CircleShape,
                                    modifier = Modifier
                                        .size(66.dp)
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
                                                    }
                                                }
                                                else -> if (pinInput.length < 8) pinInput += key
                                            }
                                        }
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(key, color = if (key == "✓") palette.primary else Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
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
                    PatternLockPad(accentColor = palette.primary) { seq ->
                        if (AppLockManager.verifySecret(activity, seq)) onUnlocked()
                        else errorMsg = "Wrong pattern — try again"
                    }
                }
                AppLockMode.OFF -> onUnlocked()
            }

            if (errorMsg.isNotEmpty()) {
                Text(errorMsg, color = FrostedTokens.RedAccent, fontSize = 12.sp)
            }
            Spacer(Modifier.height(4.dp))
            if (mode != AppLockMode.OFF) {
                OutlinedButton(
                    shape = RoundedCornerShape(50),
                    onClick = {
                        // Safe note: biometric cancel shows retry; secret modes need valid credential.
                        if (mode == AppLockMode.FINGERPRINT_ONLY || mode == AppLockMode.FACE_AND_FINGERPRINT) {
                            triggerBio()
                        } else {
                            errorMsg = "Enter your ${mode.displayName.lowercase()} to unlock"
                        }
                    }
                ) { Text("Retry", color = FrostedTokens.TextMuted, fontSize = 12.sp) }
            }
        }
    }
}
