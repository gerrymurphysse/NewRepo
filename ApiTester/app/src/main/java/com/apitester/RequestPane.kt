package com.apitester

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp

private val PLAIN_TEXT = KeyboardOptions(autoCorrectEnabled = false)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RequestPane(viewModel: MainViewModel, modifier: Modifier = Modifier) {
    val request = viewModel.request
    val edit = viewModel::edit
    val tab = viewModel.requestTab
    Column(modifier) {
        PrimaryScrollableTabRow(tab, edgePadding = 0.dp, minTabWidth = 64.dp) {
            listOf(
                tabTitle("Params", request.params),
                tabTitle("Headers", request.headers),
                "Auth",
                "Body",
                "Options",
            ).forEachIndexed { index, title -> Tab(tab == index, { viewModel.requestTab = index }, text = { Text(title) }) }
        }
        key(tab) {
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (tab) {
                    0 -> KeyValueEditor("parameter", request.params) { list -> edit { it.copy(params = list) } }
                    1 -> KeyValueEditor("header", request.headers) { list -> edit { it.copy(headers = list) } }
                    2 -> AuthEditor(request.auth) { auth -> edit { it.copy(auth = auth) } }
                    3 -> BodyEditor(request, viewModel.variables, edit)
                    4 -> OptionsEditor(request, edit)
                }
            }
        }
    }
}

private fun tabTitle(name: String, items: List<KeyValue>): String {
    val count = items.count { it.isActive }
    return if (count == 0) name else "$name ($count)"
}

@Composable
fun KeyValueEditor(kind: String, items: List<KeyValue>, onChange: (List<KeyValue>) -> Unit) {
    items.forEach { item ->
        fun update(changed: KeyValue) = onChange(items.map { if (it.id == item.id) changed else it })
        key(item.id) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(item.enabled, { update(item.copy(enabled = it)) })
                OutlinedTextField(
                    item.name, { update(item.copy(name = it)) }, Modifier.weight(1f),
                    label = { Text("Name") }, singleLine = true, keyboardOptions = PLAIN_TEXT,
                )
                OutlinedTextField(
                    item.value, { update(item.copy(value = it)) }, Modifier.weight(1f).padding(start = 8.dp),
                    label = { Text("Value") }, singleLine = true, keyboardOptions = PLAIN_TEXT,
                )
                IconButton({ onChange(items.filter { it.id != item.id }) }) {
                    Icon(Icons.Default.Close, "Remove $kind ${item.name}")
                }
            }
        }
    }
    TextButton({ onChange(items + KeyValue()) }) {
        Icon(Icons.Default.Add, null)
        Text("Add $kind")
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> Choices(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { index, option ->
            SegmentedButton(
                selected = option == selected,
                onClick = { onSelect(option) },
                shape = SegmentedButtonDefaults.itemShape(index, options.size),
                icon = {},
            ) { Text(label(option), maxLines = 1) }
        }
    }
}

@Composable
private fun AuthEditor(auth: Auth, onChange: (Auth) -> Unit) {
    Choices(AuthType.entries, auth.type, { it.label }) { onChange(auth.copy(type = it)) }
    when (auth.type) {
        AuthType.NONE -> Text("No authorization is added.", style = MaterialTheme.typography.bodyMedium)
        AuthType.BEARER -> SecretField("Token", auth.token) { onChange(auth.copy(token = it)) }
        AuthType.BASIC -> {
            OutlinedTextField(
                auth.username, { onChange(auth.copy(username = it)) }, Modifier.fillMaxWidth(),
                label = { Text("Username") }, singleLine = true, keyboardOptions = PLAIN_TEXT,
            )
            SecretField("Password", auth.password) { onChange(auth.copy(password = it)) }
        }
        AuthType.API_KEY -> {
            OutlinedTextField(
                auth.keyName, { onChange(auth.copy(keyName = it)) }, Modifier.fillMaxWidth(),
                label = { Text("Header name") }, singleLine = true, keyboardOptions = PLAIN_TEXT,
            )
            SecretField("Key", auth.keyValue) { onChange(auth.copy(keyValue = it)) }
        }
    }
}

@Composable
private fun SecretField(label: String, value: String, onChange: (String) -> Unit) {
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(
        value, onChange, Modifier.fillMaxWidth(),
        label = { Text(label) },
        singleLine = true,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
        trailingIcon = { TextButton({ visible = !visible }) { Text(if (visible) "Hide" else "Show") } },
    )
}

@Composable
private fun BodyEditor(
    request: ApiRequest,
    variables: List<KeyValue>,
    edit: ((ApiRequest) -> ApiRequest) -> Unit,
) {
    if (!request.allowsBody) {
        Text("${request.method} requests are sent without a body.", style = MaterialTheme.typography.bodyMedium)
        return
    }
    Choices(BodyType.entries, request.bodyType, { it.label }) { type -> edit { it.copy(bodyType = type) } }
    when (request.bodyType) {
        BodyType.NONE -> Text("The body is empty.", style = MaterialTheme.typography.bodyMedium)
        BodyType.FORM -> KeyValueEditor("field", request.form) { list -> edit { it.copy(form = list) } }
        BodyType.JSON, BodyType.TEXT -> {
            val isJson = request.bodyType == BodyType.JSON
            val filled = remember(request.body, variables) { substitute(request.body, variables) }
            val error = remember(filled, isJson) { if (isJson && filled.isNotBlank()) jsonError(filled) else null }
            val unknown = remember(filled) { unresolved(filled) }
            // An unquoted {{variable}} is valid only once filled in, and formatting would split it.
            val canFormat = remember(request.body) { request.body.isNotBlank() && jsonError(request.body) == null }
            OutlinedTextField(
                request.body, { text -> edit { it.copy(body = text) } }, Modifier.fillMaxWidth(),
                label = { Text(if (isJson) "JSON body" else "Text body") },
                minLines = 8,
                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                isError = error != null,
                supportingText = error?.let { { Text("Not valid JSON. You can still send it.\n$it") } },
                keyboardOptions = PLAIN_TEXT,
            )
            if (unknown.isNotEmpty()) {
                Text(
                    "No value set, so sent as written: ${unknown.joinToString()}",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            if (isJson) {
                TextButton(
                    { edit { it.copy(body = indentJson(it.body)) } },
                    enabled = canFormat,
                ) { Text("Format JSON") }
            }
        }
    }
}

@Composable
private fun OptionsEditor(request: ApiRequest, edit: ((ApiRequest) -> ApiRequest) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Follow redirects", Modifier.weight(1f))
        Switch(request.followRedirects, { on -> edit { it.copy(followRedirects = on) } })
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Allow untrusted certificates")
            Text(
                "Skips the check that the server is genuine. Use only with servers you know.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            request.allowUntrustedCertificates,
            { on -> edit { it.copy(allowUntrustedCertificates = on) } },
            Modifier.padding(start = 12.dp),
        )
    }
    Text("Timeout")
    Choices(listOf(10, 30, 60, 300), request.timeoutSeconds, { "$it s" }) { seconds ->
        edit { it.copy(timeoutSeconds = seconds) }
    }
}
