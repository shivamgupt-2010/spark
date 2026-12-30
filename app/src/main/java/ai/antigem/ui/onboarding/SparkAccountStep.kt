package ai.antigem.ui.onboarding

import ai.antigem.data.spark.SparkAccountStore
import ai.antigem.data.spark.SparkCatalogClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Phone
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * First-launch Sign Up / Sign In page for Spark.
 * Lets users create their free Spark account + Spark ID (mobile number) right at startup,
 * or sign in, or continue without an account.
 */
@Composable
internal fun SparkAccountStep(onDone: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val catalog = remember { SparkCatalogClient() }
    val store = remember { SparkAccountStore(context) }

    val existing = remember { store.load() }
    var signUpMode by remember { mutableStateOf(true) }
    var displayName by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun submit() {
        val cleanEmail = email.trim()
        val cleanName = displayName.trim()
        val digits = phone.filter { it.isDigit() }
        if (cleanEmail.isBlank() || !cleanEmail.contains("@")) {
            error = "Enter a valid email address."
            return
        }
        if (password.length < 8) {
            error = "Password must be at least 8 characters."
            return
        }
        if (signUpMode && phone.isNotBlank() && digits.length !in 7..15) {
            error = "Enter a valid mobile number (7–15 digits) with country code."
            return
        }
        busy = true
        error = null
        scope.launch {
            val auth = withContext(Dispatchers.IO) {
                if (signUpMode) catalog.signUp(cleanEmail, password, cleanName)
                else catalog.signIn(cleanEmail, password)
            }
            auth.onSuccess { session ->
                var finalSession = session
                if (signUpMode && (cleanName.isNotBlank() || digits.isNotBlank())) {
                    val prof = withContext(Dispatchers.IO) {
                        catalog.updateProfile(session, cleanName, digits.ifBlank { null })
                    }
                    prof.onSuccess { updated -> finalSession = session.copy(user = updated) }
                }
                store.save(finalSession)
                busy = false
                onDone()
            }.onFailure { ex ->
                error = ex.message ?: "Could not authenticate right now."
                busy = false
            }
        }
    }

    SetupBody(
        centerContent = false,
        bottom = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                if (existing != null) {
                    SetupPrimaryButton("Continue as ${existing.user.displayName.ifBlank { existing.user.email }}", onDone, icon = Icons.AutoMirrored.Filled.ArrowForward)
                } else {
                    SetupPrimaryButton(
                        text = if (busy) "Please wait…" else if (signUpMode) "Create Free Spark Account" else "Sign In",
                        onClick = { if (!busy) submit() },
                        icon = if (busy) null else Icons.AutoMirrored.Filled.ArrowForward,
                        enabled = !busy
                    )
                    TextButton(enabled = !busy, onClick = onDone) {
                        Text("Skip for now")
                    }
                }
            }
        }
    ) {
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Outlined.Bolt, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
            Text(
                if (existing != null) "Signed in" else if (signUpMode) "Create your Spark account" else "Welcome back to Spark",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "One free account unlocks Spark App Store, device sync, and assistant chat with your Spark ID.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(16.dp))

        if (existing != null) {
            ElevatedCard(shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(existing.user.displayName.ifBlank { "Spark User" }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(existing.user.email, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    existing.user.phone?.takeIf { it.isNotBlank() }?.let {
                        Text("Spark ID: $it", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        } else {
            ElevatedCard(shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (signUpMode) {
                        OutlinedTextField(
                            value = displayName,
                            onValueChange = { displayName = it },
                            label = { Text("Display name") },
                            leadingIcon = { Icon(Icons.Outlined.Person, null) },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = phone,
                            onValueChange = { phone = it },
                            label = { Text("Mobile number (your Spark ID)") },
                            supportingText = { Text("Like WhatsApp — friends can reach your assistant using this number.") },
                            leadingIcon = { Icon(Icons.Outlined.Phone, null) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    OutlinedTextField(
                        value = email,
                        onValueChange = { email = it },
                        label = { Text("Email address") },
                        leadingIcon = { Icon(Icons.Outlined.Email, null) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("Password (8+ characters)") },
                        leadingIcon = { Icon(Icons.Outlined.Lock, null) },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    error?.let { msg ->
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                msg,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }
                    if (busy) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center, modifier = Modifier.fillMaxWidth()) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text(if (signUpMode) "Creating account…" else "Signing in…", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    TextButton(
                        enabled = !busy,
                        onClick = { signUpMode = !signUpMode; error = null },
                        modifier = Modifier.align(Alignment.CenterHorizontally)
                    ) {
                        Text(if (signUpMode) "Already have an account? Sign in" else "New to Spark? Create free account")
                    }
                }
            }
        }
    }
}
