package ua.olex.files

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import ua.olex.family.ConnectedChoice
import ua.olex.family.FamilyFab
import ua.olex.family.FamilyRow
import ua.olex.family.Glyph
import ua.olex.family.PageScaffold
import ua.olex.family.RowPlace
import ua.olex.family.SwitchRow
import ua.olex.family.rememberFabState
import ua.olex.files.network.Place
import ua.olex.files.network.PlaceStore
import ua.olex.files.network.Protocol

/**
 * Adding or changing a place on its own page (FAMILY-STYLE: a dialog holds one input at most): what kind of
 * server, where it is, who to log in as. Save is the page's one main action; [onTest] says whether it connects.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PlacePage(initial: Place?, testResult: String?, onTest: (Place, String?) -> Unit, onSave: (Place, String?) -> Unit, onDelete: (() -> Unit)?, onDismiss: () -> Unit) {
    var protocol by remember { mutableStateOf(initial?.protocol ?: Protocol.Smb) }
    var name by remember { mutableStateOf(initial?.name.orEmpty()) }
    var host by remember { mutableStateOf(initial?.host.orEmpty()) }
    var port by remember { mutableStateOf(initial?.port?.toString().orEmpty()) }
    var path by remember { mutableStateOf(initial?.path.orEmpty()) }
    var user by remember { mutableStateOf(initial?.username.orEmpty()) }
    var password by remember { mutableStateOf("") }
    var tls by remember { mutableStateOf(initial?.useTls ?: true) }
    val protocols = Protocol.entries
    fun build() = Place(initial?.id ?: PlaceStore.newId(), name.trim().ifEmpty { host.trim() }, protocol, host.trim(), port.toIntOrNull() ?: protocol.defaultPort, path.trim(), user.trim(), tls, initial?.hostKey?.takeIf { initial.host == host.trim() && initial.protocol == protocol })
    val valid = host.isNotBlank() && (protocol != Protocol.Smb || path.isNotBlank())
    val text = KeyboardOptions(autoCorrectEnabled = false)
    val fab = rememberFabState()
    PageScaffold(if (initial == null) "Add place" else "Edit place", onDismiss, fab = fab, floatingActionButton = {
        if (valid) FamilyFab("Save", Glyph.CHECK, fab, { onSave(build(), password.takeIf { it.isNotEmpty() }) })
    }) {
        ConnectedChoice(protocols.map { it.label }, protocols.indexOf(protocol), { protocol = protocols[it] }, Modifier.fillMaxWidth())
        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Name") }, placeholder = { Text("Home NAS") }, keyboardOptions = text)
        OutlinedTextField(host, { host = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Server") }, placeholder = { Text("192.168.1.10") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false))
        OutlinedTextField(port, { port = it.filter(Char::isDigit).take(5) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Port") }, placeholder = { Text(protocol.defaultPort.toString()) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        OutlinedTextField(path, { path = it }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text(if (protocol == Protocol.Smb) "Share" else "Folder (optional)") }, placeholder = { Text(if (protocol == Protocol.Smb) "media" else "/") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false))
        OutlinedTextField(user, { user = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Username") }, keyboardOptions = text)
        OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Password") },
            supportingText = { if (initial != null) Text("Leave empty to keep the saved one") }, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false))
        if (protocol == Protocol.WebDav) SwitchRow(RowPlace.Alone, "Secure connection", "HTTPS", tls) { tls = it }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            FilledTonalButton(onClick = { onTest(build(), password.takeIf { it.isNotEmpty() }) }, enabled = valid, shapes = ButtonDefaults.shapes()) { Text("Test connection") }
            testResult?.let { Text(it, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = if (it.startsWith("Connected")) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error) }
        }
        if (onDelete != null) FamilyRow(RowPlace.Alone, "Remove place", "Its saved password goes too", danger = true, modifier = Modifier.padding(top = 16.dp), onClick = onDelete)
    }
}
