package com.example.daytrack.ui.debug

import android.content.Context
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.daytrack.DayTrackApp
import com.example.daytrack.data.DayRepository
import com.example.daytrack.ocr.DiaryPhoto
import com.example.daytrack.ocr.OcrEngine
import com.example.daytrack.ui.components.DayTrackTopBar
import com.example.daytrack.ui.components.PhotoThumbnail
import com.example.daytrack.util.PhotoStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** How far one photo has got in the OCR test. */
sealed interface OcrRow {
    data object Waiting : OcrRow
    data object Running : OcrRow
    data class Done(val text: String, val lines: Int, val millis: Long) : OcrRow
    data class Failed(val message: String) : OcrRow
}

/** One photo of the OCR test and its result. */
data class OcrTestItem(val photo: DiaryPhoto, val row: OcrRow = OcrRow.Waiting)

private const val TEST_PHOTOS = 10
private const val OCR_SIDE = 1080

/** Runs text recognition on the newest diary photos, one after the other, and keeps the results for the screen. */
class OcrTestViewModel(
    private val repository: DayRepository,
    private val photoStore: PhotoStore,
) : ViewModel() {
    private val engine = OcrEngine()
    private var job: Job? = null

    private val _items = MutableStateFlow<List<OcrTestItem>>(emptyList())
    val items: StateFlow<List<OcrTestItem>> = _items

    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running

    /** Loads the newest photos and recognizes them one by one. */
    fun run() {
        if (_running.value) return
        _running.value = true
        job = viewModelScope.launch {
            try {
                _items.value = repository.latestPhotos(TEST_PHOTOS).map { OcrTestItem(it) }
                for (index in _items.value.indices) {
                    set(index, OcrRow.Running)
                    val photo = _items.value[index].photo
                    val result = try {
                        val bitmap = photoStore.load(photo.path, OCR_SIDE)
                        if (bitmap == null) OcrRow.Failed("The photo file is gone.")
                        else {
                            val r = engine.recognize(bitmap)
                            OcrRow.Done(r.text, r.lineCount, r.millis)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        OcrRow.Failed(e.message ?: e.javaClass.simpleName)
                    }
                    set(index, result)
                }
            } finally {
                _running.value = false
            }
        }
    }

    private fun set(index: Int, row: OcrRow) = _items.update { list ->
        list.mapIndexed { i, item -> if (i == index) item.copy(row = row) else item }
    }

    override fun onCleared() {
        job?.cancel()
        engine.close()
    }
}

private val WHEN_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d MMM yyyy HH:mm", Locale.getDefault())

private fun airplaneModeOn(context: Context): Boolean =
    Settings.Global.getInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1

/**
 * Debug > OCR test: shows each of the newest 10 plan and check-in photos next to the text the phone reads in it, with
 * the time taken. The recognizer runs on the phone with its bundled model, so it works in airplane mode.
 */
@Composable
fun OcrTestScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val container = (context.applicationContext as DayTrackApp).container
    val viewModel: OcrTestViewModel = viewModel(
        factory = viewModelFactory { initializer { OcrTestViewModel(container.repository, container.photoStore) } },
    )
    val items by viewModel.items.collectAsStateWithLifecycle()
    val running by viewModel.running.collectAsStateWithLifecycle()
    val done = items.mapNotNull { it.row as? OcrRow.Done }

    Scaffold(topBar = { DayTrackTopBar(title = "OCR test", onBack = onBack) }) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text(
                    "Reads your newest $TEST_PHOTOS plan and check-in photos on the phone with ML Kit (bundled Latin model, " +
                        "no download). Airplane mode: ${if (airplaneModeOn(context)) "ON" else "off"}. " +
                        "The first photo also includes the model start-up.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            item {
                Button(onClick = viewModel::run, enabled = !running, modifier = Modifier.fillMaxWidth()) {
                    Text(if (running) "Reading photos..." else "Run on the last $TEST_PHOTOS photos")
                }
            }
            if (done.isNotEmpty()) {
                item {
                    Text(
                        "Finished ${done.size} of ${items.size}. Average ${done.map { it.millis }.average().toLong()} ms, " +
                            "slowest ${done.maxOf { it.millis }} ms.",
                        style = MaterialTheme.typography.titleSmall,
                    )
                }
            }
            items(items, key = { it.photo.path }) { item -> OcrCard(item) }
        }
    }
}

@Composable
private fun OcrCard(item: OcrTestItem) {
    val zone = ZoneId.systemDefault()
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PhotoThumbnail(path = item.photo.path, size = 110.dp, onClick = {})
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(item.photo.title, style = MaterialTheme.typography.titleSmall)
                Text(
                    item.photo.savedAt.atZone(zone).format(WHEN_FORMAT),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                when (val row = item.row) {
                    OcrRow.Waiting -> Text("Waiting", style = MaterialTheme.typography.bodySmall)
                    OcrRow.Running -> Text("Reading...", style = MaterialTheme.typography.bodySmall)
                    is OcrRow.Failed -> Text("Failed: ${row.message}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    is OcrRow.Done -> Text(
                        "${row.millis} ms, ${row.lines} lines",
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }
        (item.row as? OcrRow.Done)?.let { row ->
            SelectionContainer {
                Text(
                    row.text.ifBlank { "(no text found)" },
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp).fillMaxWidth(),
                )
            }
        }
    }
}
