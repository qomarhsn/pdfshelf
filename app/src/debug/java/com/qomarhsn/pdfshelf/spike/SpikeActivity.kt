package com.qomarhsn.pdfshelf.spike

import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.qomarhsn.pdfshelf.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

data class SpikeUiState(
    val running: Boolean = false,
    val password: String = "",
    val query: String = "the",
    val lines: List<SpikeLine> = emptyList(),
    val bitmap: Bitmap? = null,
    val needsPassword: Boolean = false,
    val fixturesAvailable: Boolean = false,
)

/**
 * Debug-only throwaway screen for the M0 engine spike. Deleted after the verdict is recorded.
 *
 * Automation: `am start -n com.qomarhsn.pdfshelf/.spike.SpikeActivity --ez auto_run true [--es password test123]`
 * runs every fixture found in the app's external files dir and logs each report line under tag PdfiumSpike.
 */
class SpikeActivity : ComponentActivity() {
    private val spike = PdfiumSpike { uri ->
        requireNotNull(contentResolver.openFileDescriptor(uri, "r")) { "cannot open $uri" }
    }
    private val state = MutableStateFlow(SpikeUiState())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var pendingUri: Uri? = null

    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) run(uri, state.value.password.ifBlank { null })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Context is only usable after attach, so this cannot live in a field initialiser.
        state.update { it.copy(fixturesAvailable = fixtureFiles().isNotEmpty()) }
        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    SpikeScreen(
                        state = state.collectAsState().value,
                        onPick = { picker.launch(arrayOf("application/pdf")) },
                        onRunFixtures = { runFixtures(state.value.password.ifBlank { null }, state.value.query) },
                        onRetry = { pendingUri?.let { run(it, state.value.password.ifBlank { null }) } },
                        onPassword = { p -> state.update { it.copy(password = p) } },
                        onQuery = { q -> state.update { it.copy(query = q) } },
                    )
                }
            }
        }
        if (savedInstanceState == null && intent.getBooleanExtra(EXTRA_AUTO_RUN, false)) {
            runFixtures(intent.getStringExtra(EXTRA_PASSWORD) ?: "test123", intent.getStringExtra(EXTRA_QUERY) ?: "the")
        }
    }

    override fun onDestroy() {
        scope.cancel()
        spike.shutdown()
        super.onDestroy()
    }

    private fun fixtureFiles(): List<File> =
        getExternalFilesDir(null)?.listFiles().orEmpty().filter { it.extension.equals("pdf", ignoreCase = true) }

    private suspend fun safe(block: suspend () -> SpikeReport): SpikeReport =
        try {
            block()
        } catch (t: Throwable) {
            Log.e(TAG, "spike threw", t)
            SpikeReport().apply { fail("EXCEPTION ${t.javaClass.simpleName}: ${t.message}") }
        }

    /** Runs without a password first; if the document wants one, runs again with [password]. */
    private suspend fun runWithPasswordFallback(uri: Uri, password: String?, query: String): SpikeReport {
        val first = safe { spike.run(uri, null, query) }
        if (!first.needsPassword) return first
        if (password == null) return first
        val second = safe { spike.run(uri, password, query) }
        return SpikeReport().apply {
            lines += first.lines.filter { it.text.startsWith("open") } +
                SpikeLine(true, "password required without password: yes (expected for the encrypted fixtures)")
            lines += second.lines
            pageOneBitmap = second.pageOneBitmap
        }
    }

    private fun append(report: SpikeReport) {
        state.update { s -> s.copy(lines = s.lines + report.lines, bitmap = report.pageOneBitmap ?: s.bitmap) }
        report.lines.forEach { Log.i(TAG, "${it.passed} ${it.text}") }
    }

    private fun run(uri: Uri, password: String?) {
        pendingUri = uri
        state.update { it.copy(running = true, needsPassword = false) }
        scope.launch {
            val report = safe { spike.run(uri, password, state.value.query) }
            state.update { it.copy(running = false, needsPassword = report.needsPassword) }
            append(report)
        }
    }

    private fun runFixtures(password: String?, query: String) {
        state.update { it.copy(running = true, lines = emptyList(), bitmap = null, needsPassword = false) }
        scope.launch {
            for (f in fixtureFiles()) {
                val uri = Uri.fromFile(f)
                append(runWithPasswordFallback(uri, password, query))
                if (f.name == "500pages.pdf") {
                    append(safe { spike.runBulk(uri, query, intArrayOf(0, 250, 499)) })
                }
            }
            state.update { it.copy(running = false) }
        }
    }

    companion object {
        private const val TAG = "PdfiumSpike"
        const val EXTRA_AUTO_RUN = "auto_run"
        const val EXTRA_PASSWORD = "password"
        const val EXTRA_QUERY = "query"
    }
}

@Composable
private fun SpikeScreen(
    state: SpikeUiState,
    onPick: () -> Unit,
    onRunFixtures: () -> Unit,
    onRetry: () -> Unit,
    onPassword: (String) -> Unit,
    onQuery: (String) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(stringResource(R.string.spike_heading), style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onPick, enabled = !state.running) { Text(stringResource(R.string.spike_pick)) }
            if (state.fixturesAvailable) {
                OutlinedButton(onClick = onRunFixtures, enabled = !state.running) {
                    Text(stringResource(R.string.spike_run_fixtures))
                }
            }
        }
        OutlinedTextField(
            value = state.query,
            onValueChange = onQuery,
            label = { Text(stringResource(R.string.spike_query_label)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = state.password,
            onValueChange = onPassword,
            label = { Text(stringResource(R.string.spike_password_label)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        if (state.needsPassword) {
            Button(onClick = onRetry, enabled = !state.running) { Text(stringResource(R.string.spike_retry)) }
        }
        Text(
            if (state.running) stringResource(R.string.spike_running) else stringResource(R.string.spike_idle),
            style = MaterialTheme.typography.bodySmall,
        )
        state.bitmap?.let { bmp ->
            Text(stringResource(R.string.spike_render_heading), style = MaterialTheme.typography.titleSmall)
            Image(bitmap = bmp.asImageBitmap(), contentDescription = null, modifier = Modifier.width(240.dp))
        }
        Text(stringResource(R.string.spike_report_heading), style = MaterialTheme.typography.titleSmall)
        for (line in state.lines) {
            Text(
                text = line.text,
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodySmall,
                color = when (line.passed) {
                    true -> Color(0xFF1B7F3B)
                    false -> Color(0xFFB3261E)
                    null -> MaterialTheme.colorScheme.onSurface
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .background(if (line.passed == false) Color(0x22B3261E) else Color.Transparent)
                    .padding(2.dp),
            )
        }
    }
}
