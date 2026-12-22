package com.apitester

import android.content.ClipData
import android.os.PersistableBundle
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

/** From this width (the unfolded inner screen) request and response sit side by side. */
private val TWO_PANE_WIDTH = 600.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ApiTesterApp(viewModel: MainViewModel) {
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    var showSave by rememberSaveable { mutableStateOf(false) }
    var showImport by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val clipboard = LocalClipboard.current
    var page by rememberSaveable { mutableIntStateOf(0) }

    val bodyScroll = rememberSaveable(viewModel.responseState, saver = LazyListState.Saver) { LazyListState() }

    BackHandler(drawer.isOpen) { scope.launch { drawer.close() } }

    val send = {
        focus.clearFocus()
        page = 1
        viewModel.send()
    }
    val open = { request: ApiRequest ->
        viewModel.open(request)
        page = 0
        scope.launch { drawer.close() }
        Unit
    }

    val copyCurl = {
        scope.launch {
            val message = try {
                val command = toCurl(viewModel.request.resolve(viewModel.variables))
                if (command.length > MAX_COPY_CHARS) throw InvalidRequestException("The request is too long to copy.")
                val clip = ClipData.newPlainText("cURL", command)
                // The command can hold a token, so Android shouldn't show it in its clipboard preview.
                clip.description.extras =
                    PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
                clipboard.setClipEntry(ClipEntry(clip))
                "Copied as cURL"
            } catch (e: InvalidRequestException) {
                e.message!!
            }
            snackbar.showSnackbar(message)
        }
        Unit
    }

    ModalNavigationDrawer(
        drawerState = drawer,
        drawerContent = { ModalDrawerSheet { Library(viewModel, open) } },
    ) {
        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbar) },
            topBar = {
                TopAppBar(
                    title = { Text("API Tester") },
                    navigationIcon = {
                        IconButton({
                            focus.clearFocus()
                            scope.launch { drawer.open() }
                        }) { Icon(Icons.Default.Menu, "Saved requests, history and variables") }
                    },
                    actions = {
                        IconButton({ open(ApiRequest()) }) { Icon(Icons.Default.Add, "New request") }
                        TextButton({ showSave = true }) { Text("Save") }
                        CurlMenu(onImport = { showImport = true }, onCopy = copyCurl)
                    },
                )
            },
        ) { insets ->
            Column(Modifier.fillMaxSize().padding(insets).consumeWindowInsets(insets).imePadding()) {
                RequestLine(viewModel, send)
                BoxWithConstraints(Modifier.weight(1f)) {
                    if (maxWidth >= TWO_PANE_WIDTH) {
                        Row(Modifier.fillMaxSize()) {
                            RequestPane(viewModel, Modifier.weight(1f))
                            VerticalDivider()
                            ResponsePane(viewModel, bodyScroll, Modifier.weight(1f))
                        }
                    } else {
                        Column {
                            PrimaryTabRow(page) {
                                Tab(page == 0, { page = 0 }, text = { Text("Request") })
                                Tab(page == 1, { focus.clearFocus(); page = 1 }, text = { Text("Response") })
                            }
                            if (page == 0) {
                                RequestPane(viewModel, Modifier.fillMaxSize())
                            } else {
                                ResponsePane(viewModel, bodyScroll, Modifier.fillMaxSize())
                            }
                        }
                    }
                }
            }
        }
    }

    if (showImport) {
        ImportDialog(onDismiss = { showImport = false }, onImport = { showImport = false; open(it) })
    }
    if (showSave) {
        SaveDialog(onDismiss = { showSave = false }, onSave = { viewModel.save(it); showSave = false })
    }
}

@Composable
private fun RequestLine(viewModel: MainViewModel, send: () -> Unit) {
    val request = viewModel.request
    var menuOpen by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OutlinedTextField(
            value = request.url,
            onValueChange = { url -> viewModel.edit { it.copy(url = url) } },
            modifier = Modifier.weight(1f),
            label = { Text("URL") },
            placeholder = { Text("api.example.com/users", maxLines = 1) },
            singleLine = true,
            leadingIcon = {
                Box {
                    TextButton({ menuOpen = true }) {
                        Text(request.method, fontWeight = FontWeight.Bold)
                        Icon(Icons.Default.ArrowDropDown, "Change method")
                    }
                    DropdownMenu(menuOpen, { menuOpen = false }) {
                        HTTP_METHODS.forEach { method ->
                            DropdownMenuItem(
                                text = { Text(method) },
                                onClick = {
                                    viewModel.edit { it.copy(method = method) }
                                    menuOpen = false
                                },
                            )
                        }
                    }
                }
            },
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Uri,
                imeAction = ImeAction.Send,
                autoCorrectEnabled = false,
            ),
            keyboardActions = KeyboardActions(onSend = { send() }),
        )
        if (viewModel.responseState == ResponseState.Loading) {
            OutlinedButton(viewModel::cancel) { Text("Cancel") }
        } else {
            Button(send) { Text("Send") }
        }
    }
}

@Composable
private fun CurlMenu(onImport: () -> Unit, onCopy: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton({ expanded = true }) { Icon(Icons.Default.MoreVert, "More") }
        DropdownMenu(expanded, { expanded = false }) {
            DropdownMenuItem({ Text("Import cURL") }, { expanded = false; onImport() })
            DropdownMenuItem({ Text("Copy as cURL") }, { expanded = false; onCopy() })
        }
    }
}

@Composable
private fun ImportDialog(onDismiss: () -> Unit, onImport: (ApiRequest) -> Unit) {
    var command by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Import cURL") },
        text = {
            OutlinedTextField(
                command,
                { command = it; error = null },
                label = { Text("Paste a curl command") },
                minLines = 3,
                maxLines = 10,
                isError = error != null,
                supportingText = error?.let { { Text(it) } },
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
            )
        },
        confirmButton = {
            TextButton(
                {
                    try {
                        onImport(parseCurl(command))
                    } catch (e: InvalidRequestException) {
                        error = e.message
                    }
                },
                enabled = command.isNotBlank(),
            ) { Text("Import") }
        },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun SaveDialog(onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Save request") },
        text = { OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true) },
        confirmButton = { TextButton({ onSave(name) }, enabled = name.isNotBlank()) { Text("Save request") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Library(viewModel: MainViewModel, open: (ApiRequest) -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var deleting by remember { mutableStateOf<SavedRequest?>(null) }
    var clearing by remember { mutableStateOf(false) }

    PrimaryTabRow(tab) {
        Tab(tab == 0, { tab = 0 }, text = { Text("Saved") })
        Tab(tab == 1, { tab = 1 }, text = { Text("History") })
        Tab(tab == 2, { tab = 2 }, text = { Text("Variables") })
    }
    if (tab == 2) {
        Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(8.dp)) {
            Hint("Use a variable anywhere in a request by writing its name in double braces, like {{baseUrl}}.")
            KeyValueEditor("variable", viewModel.variables) { viewModel.variables = it }
        }
        return
    }
    LazyColumn(Modifier.fillMaxSize()) {
        if (tab == 0) {
            if (viewModel.saved.isEmpty()) item { Hint("Tap Save on a request to keep it here.") }
            items(viewModel.saved, key = { it.id }) { item ->
                RequestItem(item.name, "${item.request.method} ${item.request.url}", { open(item.request) }) {
                    IconButton({ deleting = item }) { Icon(Icons.Default.Delete, "Delete ${item.name}") }
                }
            }
        } else {
            if (viewModel.history.isEmpty()) {
                item { Hint("Requests you send appear here.") }
            } else {
                item { TextButton({ clearing = true }, Modifier.padding(horizontal = 8.dp)) { Text("Clear history") } }
            }
            items(viewModel.history, key = { it.id }) { item ->
                val time = remember(item.timestamp) {
                    DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(item.timestamp))
                }
                RequestItem("${item.request.method} ${item.request.url}", time, { open(item.request) }) {
                    Text(
                        item.status?.toString() ?: "Failed",
                        color = statusColor(item.status),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }
    }

    deleting?.let { item ->
        ConfirmDialog("Delete \"${item.name}\"?", "Delete", { deleting = null }) { viewModel.deleteSaved(item.id) }
    }
    if (clearing) ConfirmDialog("Clear all history?", "Clear", { clearing = false }, viewModel::clearHistory)
}

@Composable
private fun RequestItem(title: String, detail: String, onClick: () -> Unit, trailing: @Composable () -> Unit) {
    ListItem(
        headlineContent = { Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        supportingContent = { Text(detail, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        trailingContent = trailing,
        modifier = Modifier.clickable(onClick = onClick),
    )
    HorizontalDivider()
}

@Composable
private fun ConfirmDialog(title: String, action: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        confirmButton = { TextButton({ onConfirm(); onDismiss() }) { Text(action) } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun Hint(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier.padding(16.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
