package com.example.daytrack.ui.today

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import com.example.daytrack.ui.components.DtCard
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.example.daytrack.data.PlanTask
import com.example.daytrack.data.TaskSource

/** The task being edited in the dialog: null for a new task. */
private data class TaskEdit(val task: PlanTask?)

/**
 * The tasks of today's plan: read from the plan photo, or typed by hand. A task can be ticked, edited, deleted, and
 * new ones can be added. [planDone] says whether the plan photo exists (an empty list then explains that it is read in
 * the background).
 */
@Composable
fun PlanTasksCard(
    tasks: List<PlanTask>,
    planDone: Boolean,
    ocrEnabled: Boolean,
    onAdd: (String) -> Unit,
    onEdit: (PlanTask, String) -> Unit,
    onToggle: (PlanTask, Boolean) -> Unit,
    onDelete: (PlanTask) -> Unit,
) {
    var editing by remember { mutableStateOf<TaskEdit?>(null) }
    DtCard(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("Plan tasks", style = MaterialTheme.typography.titleMedium)
                if (tasks.isNotEmpty()) {
                    Text(
                        com.example.daytrack.stats.tasksDoneText(tasks.count { it.done }, tasks.size),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (tasks.isEmpty()) {
                Text(
                    when {
                        planDone && ocrEnabled -> "No tasks yet. The text in your plan photo is read in the background; you can also add tasks by hand."
                        else -> "Type the tasks from today's plan. You tick them off here and rate them in the evening review."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            tasks.forEach { task ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Checkbox(checked = task.done, onCheckedChange = { onToggle(task, it) })
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            task.text,
                            style = MaterialTheme.typography.bodyMedium,
                            textDecoration = if (task.done) TextDecoration.LineThrough else null,
                            color = if (task.done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                        )
                        if (task.source == TaskSource.OCR) {
                            Text("from photo", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    IconButton(onClick = { editing = TaskEdit(task) }) {
                        Icon(Icons.Default.Edit, contentDescription = "Edit task: ${task.text}")
                    }
                    IconButton(onClick = { onDelete(task) }) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete task: ${task.text}")
                    }
                }
            }
            OutlinedButton(onClick = { editing = TaskEdit(null) }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Add, contentDescription = null)
                Text("Add task", modifier = Modifier.padding(start = 8.dp))
            }
        }
    }

    editing?.let { edit ->
        var text by remember(edit) { mutableStateOf(edit.task?.text.orEmpty()) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(if (edit.task == null) "New task" else "Edit task") },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("Task") },
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    enabled = text.isNotBlank(),
                    onClick = {
                        if (edit.task == null) onAdd(text) else onEdit(edit.task, text)
                        editing = null
                    },
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Cancel") } },
        )
    }
}
