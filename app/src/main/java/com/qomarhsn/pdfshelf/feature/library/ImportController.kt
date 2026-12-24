package com.qomarhsn.pdfshelf.feature.library

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import com.qomarhsn.pdfshelf.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** One-shot snackbar content; counts only, composed from resources at render time. */
data class ImportSummary(val added: Int, val duplicates: Int, val failed: Int)

/** Snackbar text, resolved during composition so configuration changes are picked up. */
@Composable
fun ImportSummary.message(): String = listOfNotNull(
    if (added > 0) pluralStringResource(R.plurals.import_added, added, added) else null,
    if (duplicates > 0) pluralStringResource(R.plurals.import_duplicates, duplicates, duplicates) else null,
    if (failed > 0) pluralStringResource(R.plurals.import_failed, failed, failed) else null,
    // One outcome per line so added / duplicate / failed stay distinct instead of reading as
    // one run-together sentence (F-Droid review, 1.1.0).
).joinToString("\n")

data class ImportState(
    val adding: Boolean = false,
    val summary: ImportSummary? = null,
)

/**
 * The SAF import flow behind a screen (PRD F2): batch add with duplicate detection,
 * the snackbar "Add anyway" retry with force = true. One instance per ViewModel
 * scope; URIs arrive as strings (`.toString()` at the UI boundary).
 */
class ImportController(
    private val addBooks: AddBooksUseCase,
    private val scope: CoroutineScope,
) {

    private val stateFlow = MutableStateFlow(ImportState())
    val state: StateFlow<ImportState> = stateFlow.asStateFlow()

    private var pendingDuplicateUris: List<String> = emptyList()
    private var pendingCategoryId: String? = null

    fun add(uris: List<String>, categoryId: String?) {
        if (uris.isEmpty() || stateFlow.value.adding) return
        pendingCategoryId = categoryId
        runImport(uris, categoryId, force = false)
    }

    fun addDuplicatesAnyway() {
        val uris = pendingDuplicateUris
        pendingDuplicateUris = emptyList()
        stateFlow.value = stateFlow.value.copy(summary = null)
        if (uris.isNotEmpty()) runImport(uris, pendingCategoryId, force = true)
    }

    fun summaryShown() {
        stateFlow.value = stateFlow.value.copy(summary = null)
        pendingDuplicateUris = emptyList()
    }

    private fun runImport(uris: List<String>, categoryId: String?, force: Boolean) {
        scope.launch {
            stateFlow.value = stateFlow.value.copy(adding = true)
            val results = addBooks.add(uris, categoryId, force)
            pendingDuplicateUris = if (force) {
                emptyList()
            } else {
                results.zip(uris)
                    .filter { (result, _) -> result is AddResult.Duplicate }
                    .map { (_, uri) -> uri }
            }
            stateFlow.value = stateFlow.value.copy(
                adding = false,
                summary = ImportSummary(
                    added = results.count { it is AddResult.Added },
                    duplicates = pendingDuplicateUris.size,
                    failed = results.count { it is AddResult.Failed },
                ),
            )
        }
    }
}
