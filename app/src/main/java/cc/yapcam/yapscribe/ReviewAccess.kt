package cc.yapcam.yapscribe

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.util.Locale
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** Reviewer access check: unlocks Pro on-device when a valid access code is entered, without a store purchase. */
object ReviewAccess {
    private const val PREFS = "review_access"
    private const val KEY_UNLOCKED = "unlocked"
    private const val ITERATIONS = 65536
    private const val SALT_HEX = "6dcf55b7094a19c559aff248542e899b"
    private const val HASH_HEX = "7e796b4bef391eacccf18c0a64bd6b673d40802abc9f712903e596267dd40ef9"

    fun isUnlocked(context: Context): Boolean =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_UNLOCKED, false)

    fun setUnlocked(context: Context, unlocked: Boolean) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_UNLOCKED, unlocked).apply()
    }

    internal fun normalize(raw: String): String =
        raw.trim().uppercase(Locale.US).replace(Regex("[\\s-]+"), "")

    internal fun verify(raw: String, saltHex: String = SALT_HEX, expectedHex: String = HASH_HEX): Boolean {
        val code = normalize(raw)
        if (code.isEmpty()) return false
        val derived = derive(code, fromHex(saltHex))
        return MessageDigest.isEqual(derived, fromHex(expectedHex))
    }

    internal fun derive(code: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(code.toCharArray(), salt, ITERATIONS, 256)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun fromHex(hex: String): ByteArray {
        val out = ByteArray(hex.length / 2)
        for (i in out.indices) out[i] = hex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        return out
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun ReviewCodeDialog(onUnlocked: () -> Unit, onDismiss: () -> Unit) {
    var code by remember { mutableStateOf("") }
    var failed by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun submit() {
        if (checking || code.isBlank()) return
        checking = true
        failed = false
        scope.launch {
            val ok = withContext(Dispatchers.Default) { ReviewAccess.verify(code) }
            checking = false
            if (ok) {
                onUnlocked()
                onDismiss()
            } else {
                failed = true
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!checking) onDismiss() },
        modifier = Modifier.semantics { testTagsAsResourceId = true },
        containerColor = Card,
        titleContentColor = Color.White,
        textContentColor = Color.White,
        title = { Text("Review access") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it; failed = false },
                    modifier = Modifier.fillMaxWidth().testTag("review-code-input"),
                    singleLine = true,
                    enabled = !checking,
                    placeholder = { Text("Access code", color = Quiet) },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                )
                if (failed) Text("Invalid code", color = Color(0xFFFF453A), fontSize = 13.sp, modifier = Modifier.testTag("review-code-error"))
            }
        },
        confirmButton = {
            TextButton(onClick = ::submit, enabled = !checking && code.isNotBlank(), modifier = Modifier.testTag("review-code-submit")) {
                Text("Unlock", color = MaterialTheme.colorScheme.primary)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !checking) {
                Text("Cancel", color = Quiet)
            }
        },
    )
}
