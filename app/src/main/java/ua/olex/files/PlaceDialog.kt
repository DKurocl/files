package ua.olex.files

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import ua.olex.files.network.Place
import ua.olex.files.network.PlaceStore
import ua.olex.files.network.Protocol

/** Adding or changing a place: what kind of server, where it is, who to log in as. [onTest] says whether it connects. */
@Composable
fun PlaceDialog(initial: Place?, testResult: String?, onTest: (Place, String?) -> Unit, onSave: (Place, String?) -> Unit, onDelete: (() -> Unit)?, onDismiss: () -> Unit) {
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
    FamilyDialog(onDismiss) {
        Text(if (initial == null) "Add place" else "Edit place", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurface)
        ConnectedChoice(protocols.map { it.label }, protocols.indexOf(protocol), { protocol = protocols[it] }, Modifier.fillMaxWidth())
        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Name") }, placeholder = { Text("Home NAS") }, keyboardOptions = text)
        OutlinedTextField(host, { host = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Server") }, placeholder = { Text("192.168.1.10") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false))
        OutlinedTextField(port, { port = it.filter(Char::isDigit).take(5) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Port") }, placeholder = { Text(protocol.defaultPort.toString()) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        OutlinedTextField(path, { path = it }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text(if (protocol == Protocol.Smb) "Share" else "Folder (optional)") }, placeholder = { Text(if (protocol == Protocol.Smb) "media" else "/") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false))
        OutlinedTextField(user, { user = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Username") }, keyboardOptions = text)
        OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Password") },
            supportingText = { if (initial != null) Text("Leave empty to keep the saved one") }, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false))
        if (protocol == Protocol.WebDav) Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(tls, role = Role.Switch, onValueChange = { tls = it }), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Secure connection (HTTPS)", style = MaterialTheme.typography.bodyLarge)
            Switch(tls, null)
        }
        testResult?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = if (it.startsWith("Connected")) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            if (onDelete != null) TextButton(onClick = onDelete, modifier = Modifier.heightIn(min = 48.dp)) { Text("Remove", color = MaterialTheme.colorScheme.error) }
            TextButton(onClick = { onTest(build(), password.takeIf { it.isNotEmpty() }) }, modifier = Modifier.heightIn(min = 48.dp), enabled = valid) { Text("Test") }
            TextButton(onClick = { onSave(build(), password.takeIf { it.isNotEmpty() }) }, modifier = Modifier.heightIn(min = 48.dp), enabled = valid) { Text("Save") }
        }
    }
}
