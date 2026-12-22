package com.apitester

import android.content.ClipData
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import java.util.Locale

/** Android's clipboard rejects, with a crash, anything near 1 MB (two bytes per character). */
const val MAX_COPY_CHARS = 200_000

private const val MAX_LINE_CHARS = 1_000

@Composable
fun ResponsePane(viewModel: MainViewModel, bodyScroll: LazyListState, modifier: Modifier = Modifier) {
    when (val state = viewModel.responseState) {
        ResponseState.Idle -> Centered(modifier) { Hint("Send a request to see the response.") }
        ResponseState.Loading -> Centered(modifier) { CircularProgressIndicator() }
        is ResponseState.Failure -> SelectionContainer(modifier) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
                Text("No response", style = MaterialTheme.typography.titleMedium)
                Text(state.message, color = MaterialTheme.colorScheme.error)
                if (state.untrustedCertificate) {
                    Text(
                        "If you know this server, you can skip the certificate check for this request. " +
                            "Anyone on the network could then pose as the server and read what you send.",
                        Modifier.padding(top = 12.dp),
                    )
                    Button(viewModel::allowCertificateAndSend, Modifier.padding(top = 12.dp)) {
                        Text("Allow and retry")
                    }
                }
            }
        }
        is ResponseState.Success -> ResponseView(state.response, viewModel, bodyScroll, modifier)
    }
}

@Composable
private fun Centered(modifier: Modifier, content: @Composable () -> Unit) {
    Box(modifier.fillMaxSize(), Alignment.Center) { content() }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ResponseView(
    response: ApiResponse,
    viewModel: MainViewModel,
    bodyScroll: LazyListState,
    modifier: Modifier,
) {
    val tab = viewModel.responseTab
    Column(modifier) {
        FlowRow(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                "${response.status} ${response.reason}".trim(),
                color = statusColor(response.status),
                fontWeight = FontWeight.Bold,
            )
            Text("${response.durationMs} ms")
            Text(formatSize(response.sizeBytes) + if (response.truncated) "+" else "")
        }
        PrimaryTabRow(tab) {
            Tab(tab == 0, { viewModel.responseTab = 0 }, text = { Text("Body") })
            Tab(tab == 1, { viewModel.responseTab = 1 }, text = { Text("Headers (${response.headers.size})") })
        }
        if (tab == 0) BodyView(response, viewModel, bodyScroll) else HeadersView(response)
    }
}

@Composable
private fun BodyView(response: ApiResponse, viewModel: MainViewModel, scroll: LazyListState) {
    val raw = viewModel.showRaw
    val text = if (raw) response.text else response.prettyText ?: response.text
    if (text == null) {
        Hint("This is binary data (${formatSize(response.sizeBytes)}), so it can't be shown as text.")
        return
    }
    if (text.isEmpty()) {
        Hint("The response has no body.")
        return
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        if (response.prettyText != null) {
            FilterChip(!raw, { viewModel.showRaw = false }, { Text("Pretty") })
            FilterChip(raw, { viewModel.showRaw = true }, { Text("Raw") })
        }
        CopyButton(text)
    }
    if (response.truncated) Hint("Only the first ${formatSize(response.sizeBytes)} is shown.")
    // Drawn in pieces, because laying out megabytes of text at once would freeze the screen.
    val lines = remember(text) { text.lineSequence().flatMap(::splitLine).toList() }
    SelectionContainer {
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), scroll) {
            items(lines) {
                Text(it, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

private fun splitLine(line: String): Sequence<String> =
    if (line.length <= MAX_LINE_CHARS) sequenceOf(line) else line.chunkedSequence(MAX_LINE_CHARS)

@Composable
private fun CopyButton(text: String) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var copied by remember(text) { mutableStateOf(false) }
    val tooLong = text.length > MAX_COPY_CHARS
    TextButton(
        {
            scope.launch {
                clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Response", text)))
                copied = true
            }
        },
        enabled = !tooLong,
    ) { Text(if (tooLong) "Too long to copy" else if (copied) "Copied" else "Copy") }
}

@Composable
private fun HeadersView(response: ApiResponse) {
    SelectionContainer {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp)) {
            item { HeaderLine("URL", response.finalUrl) }
            item { HeaderLine("Protocol", response.protocol) }
            items(response.headers) { (name, value) -> HeaderLine(name, value) }
        }
    }
}

@Composable
private fun HeaderLine(name: String, value: String) {
    Column(Modifier.padding(bottom = 12.dp)) {
        Text(name, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

/** Status class colors, chosen to stay readable on light and dark surfaces. */
@Composable
fun statusColor(status: Int?): Color {
    val dark = isSystemInDarkTheme()
    return when (status) {
        null, in 400..599 -> MaterialTheme.colorScheme.error
        in 200..299 -> if (dark) Color(0xFF81C995) else Color(0xFF146C2E)
        else -> if (dark) Color(0xFFFDD663) else Color(0xFF7A5900)
    }
}

fun formatSize(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> String.format(Locale.getDefault(), "%.1f KB", bytes / 1024.0)
    else -> String.format(Locale.getDefault(), "%.1f MB", bytes / (1024.0 * 1024))
}
