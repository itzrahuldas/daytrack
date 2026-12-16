package com.example.daytrack.ui.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.daytrack.DayTrackApp
import com.example.daytrack.ocr.SearchHit
import com.example.daytrack.ocr.searchWords
import com.example.daytrack.ui.components.DayTrackTopBar
import kotlinx.coroutines.delay
import java.time.format.DateTimeFormatter
import java.util.Locale

private val DATE_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d MMM yyyy", Locale.getDefault())

/** The line with the searched words in bold. */
private fun highlight(line: String, input: String): AnnotatedString {
    val words = searchWords(input)
    if (words.isEmpty()) return AnnotatedString(line)
    val lower = line.lowercase()
    val marked = BooleanArray(line.length)
    for (word in words) {
        var from = 0
        while (true) {
            val at = lower.indexOf(word, from)
            if (at < 0) break
            for (i in at until minOf(at + word.length, marked.size)) marked[i] = true
            from = at + word.length
        }
    }
    return buildAnnotatedString {
        var i = 0
        while (i < line.length) {
            var j = i
            while (j < line.length && marked[j] == marked[i]) j++
            val piece = line.substring(i, j)
            if (marked[i]) withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(piece) } else append(piece)
            i = j
        }
    }
}

/**
 * Search over all the text read from diary photos. Type a word you wrote (for example "DSA"): the days whose plan or
 * check-in photo contains it are listed with the matching line; tap one to open that day.
 */
@Composable
fun SearchScreen(onBack: () -> Unit, onOpenDay: (String) -> Unit) {
    val container = (LocalContext.current.applicationContext as DayTrackApp).container
    val repository = container.ocrRepository
    val textCount by repository.observeTextCount().collectAsStateWithLifecycle(0)
    var query by remember { mutableStateOf("") }
    var hits by remember { mutableStateOf<List<SearchHit>>(emptyList()) }
    var searched by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }

    LaunchedEffect(Unit) { focus.requestFocus() }
    LaunchedEffect(query, textCount) {
        delay(200)
        hits = repository.search(query)
        searched = query
    }

    Scaffold(topBar = { DayTrackTopBar(title = "Search", onBack = onBack) }) { padding ->
        Column(modifier = Modifier.padding(padding).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("Search your diary text") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {}),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
            val note = when {
                textCount == 0 -> "No text has been read yet. Photos are read in the background after they are saved."
                searched.isBlank() -> "Type a word you wrote, for example DSA. $textCount photos have text."
                hits.isEmpty() -> "No diary text matches \"$searched\"."
                else -> "${hits.size} match${if (hits.size == 1) "" else "es"}."
            }
            Text(note, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            LazyColumn(contentPadding = PaddingValues(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(hits, key = { it.photoPath }) { hit ->
                    Card(modifier = Modifier.fillMaxWidth().clickable { onOpenDay(hit.date.toString()) }) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(hit.date.format(DATE_FORMAT), style = MaterialTheme.typography.titleSmall)
                            Text(hit.title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(highlight(hit.line, searched), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
    }
}
