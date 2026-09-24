package app.taigaclient.android.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import app.taigaclient.android.ui.collect
import app.taigaclient.android.ui.rememberStore
import app.taigaclient.feature.ServerChoice
import app.taigaclient.feature.TaigaApp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoginScreen(taiga: TaigaApp, onSignedIn: () -> Unit, onCancel: (() -> Unit)?) {
    val store = rememberStore("login") { taiga.loginStore() }
    val state by store.collect()
    var showPassword by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(state.signedIn) { if (state.signedIn) onSignedIn() }

    Scaffold(
        topBar = {
            if (onCancel != null) {
                TopAppBar(
                    title = { Text("Add account") },
                    navigationIcon = { IconButton(onClick = onCancel) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                )
            }
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = 480.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if (onCancel == null) {
                    Text("Larch", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 32.dp))
                    Text(
                        "A client for Taiga. Sign in to taiga.io or to your own Taiga server.",
                        style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    ServerChoice.entries.forEachIndexed { index, choice ->
                        SegmentedButton(
                            selected = state.server == choice,
                            onClick = { store.setServer(choice) },
                            shape = SegmentedButtonDefaults.itemShape(index, ServerChoice.entries.size),
                        ) { Text(if (choice == ServerChoice.Cloud) "taiga.io" else "Self-hosted") }
                    }
                }

                AnimatedVisibility(state.server == ServerChoice.SelfHosted) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(
                            value = state.serverAddress,
                            onValueChange = store::setServerAddress,
                            label = { Text("Server address") },
                            placeholder = { Text("taiga.example.com") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = { store.checkServer() }),
                            trailingIcon = {
                                when {
                                    state.resolvedInstance != null -> Icon(Icons.Filled.CheckCircle, "Server found", tint = MaterialTheme.colorScheme.primary)
                                    state.serverAddress.isNotBlank() && !state.isWorking -> TextButton(onClick = store::checkServer) { Text("Check") }
                                }
                            },
                            modifier = Modifier.fillMaxWidth().onFocusChanged { if (!it.isFocused) store.checkServer() },
                        )
                        val resolved = state.resolvedInstance
                        if (resolved != null) {
                            Text("API: ${resolved.apiUrl}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        } else {
                            Text(
                                "The address you open Taiga at in your browser. Its API is discovered automatically.",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (state.serverAddress.trim().startsWith("http://", ignoreCase = true)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Outlined.Warning, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.error)
                                Text(
                                    " Unencrypted connection — only use on a network you trust.",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    }
                }

                if (state.ssoProviders.isNotEmpty()) {
                    state.ssoProviders.forEach { provider ->
                        OutlinedButton(
                            onClick = { store.startWebLogin(provider) },
                            enabled = state.canUseWebLogin,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Login, null, Modifier.size(18.dp))
                            Text("  Continue with ${provider.name}")
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        HorizontalDivider(Modifier.weight(1f))
                        Text(if (state.instance?.isLdap == true) "  or with LDAP  " else "  or with a password  ", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        HorizontalDivider(Modifier.weight(1f))
                    }
                }

                OutlinedTextField(
                    value = state.username,
                    onValueChange = store::setUsername,
                    label = { Text(state.usernameLabel) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = state.password,
                    onValueChange = store::setPassword,
                    label = { Text("Password") },
                    singleLine = true,
                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { store.signIn() }),
                    trailingIcon = {
                        IconButton(onClick = { showPassword = !showPassword }) {
                            Icon(if (showPassword) Icons.Filled.VisibilityOff else Icons.Filled.Visibility, if (showPassword) "Hide password" else "Show password")
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )

                state.error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                }

                Button(onClick = store::signIn, enabled = state.canSubmit, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    if (state.isWorking) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    else Text("Sign in")
                }

                if (state.instance != null) {
                    TextButton(onClick = { store.startWebLogin(null) }, enabled = state.canUseWebLogin, modifier = Modifier.fillMaxWidth()) {
                        Text("Other sign-in options (single sign-on, SAML …)")
                    }
                    Text(
                        "Opens ${state.instance!!.displayHost}'s own sign-in page. Any method it offers works here.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else if (state.server == ServerChoice.SelfHosted) {
                    Text(
                        "Check the server address to see its single sign-on options.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    AFFILIATION_NOTE,
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 16.dp),
                )
            }
        }
    }

    state.webLogin?.let { WebLoginDialog(it, store) }
}


/** Larch uses the Taiga name only to say what it works with. */
const val AFFILIATION_NOTE = "Larch is an independent, open-source client. It is not affiliated with or endorsed by Taiga Agile, LLC."
