package com.lockcanvas.app.ui.screens

import android.app.Application
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.lockcanvas.app.R
import com.lockcanvas.app.quick.TodoItem
import com.lockcanvas.app.quick.TodoOps
import com.lockcanvas.app.quick.TodoRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class TodoViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = TodoRepository.getInstance(application)

    val todos: StateFlow<List<TodoItem>> = repository.todos
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    suspend fun add(title: String) = try { repository.add(title) } catch (_: java.io.IOException) { false }
    fun setDone(id: String, done: Boolean) { viewModelScope.launch { repository.setDone(id, done) } }
    fun rename(id: String, title: String) { viewModelScope.launch { repository.rename(id, title) } }
    fun remove(id: String) { viewModelScope.launch { repository.remove(id) } }
    fun clearDone() { viewModelScope.launch { repository.clearDone() } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TodoScreen(
    onBack: () -> Unit,
    viewModel: TodoViewModel = viewModel(),
) {
    val todos by viewModel.todos.collectAsStateWithLifecycle()
    var newTitle by rememberSaveable { mutableStateOf("") }
    var editing by remember { mutableStateOf<TodoItem?>(null) }

    BackHandler(onBack = onBack)

    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    fun submitNew() {
        if (busy) return
        if (TodoOps.normalizeTitle(newTitle).isEmpty()) return
        busy = true
        scope.launch {
            failed = !viewModel.add(newTitle)
            if (!failed) newTitle = ""
            busy = false
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.todo_screen_title), style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.todo_back),
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding(),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = newTitle, enabled = !busy, isError = failed,
                    onValueChange = { newTitle = it.take(TodoOps.MAX_TITLE_LENGTH) },
                    singleLine = true,
                    label = { Text(stringResource(R.string.todo_add_hint)) },
                    shape = MaterialTheme.shapes.small,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submitNew() }),
                    modifier = Modifier.weight(1f),
                )
                Button(
                    onClick = { submitNew() },
                    enabled = !busy && TodoOps.normalizeTitle(newTitle).isNotEmpty(),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.todo_add_button))
                }
            }

            if (failed) Text(stringResource(R.string.todo_failed), modifier = Modifier.padding(horizontal = 16.dp))
            if (todos.isEmpty()) {
                Text(
                    text = stringResource(R.string.todo_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }

            LazyColumn(modifier = Modifier.weight(1f)) {
                items(todos, key = { it.id }) { item ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = item.done,
                            onCheckedChange = { viewModel.setDone(item.id, it) },
                        )
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.bodyLarge,
                            textDecoration = if (item.done) TextDecoration.LineThrough else null,
                            color = if (item.done) MaterialTheme.colorScheme.onSurfaceVariant
                            else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier
                                .weight(1f)
                                .clickable { editing = item }
                                .padding(vertical = 12.dp),
                        )
                        IconButton(onClick = { viewModel.remove(item.id) }) {
                            Icon(
                                imageVector = Icons.Outlined.Delete,
                                contentDescription = stringResource(R.string.todo_delete),
                            )
                        }
                    }
                }
            }

            if (todos.any { it.done }) {
                TextButton(
                    onClick = { viewModel.clearDone() },
                    modifier = Modifier.padding(horizontal = 8.dp),
                ) { Text(stringResource(R.string.todo_clear_done)) }
            }
        }
    }

    editing?.let { item ->
        var text by rememberSaveable(item.id) { mutableStateOf(item.title) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(stringResource(R.string.todo_edit_title)) },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.take(TodoOps.MAX_TITLE_LENGTH) },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.rename(item.id, text)
                    editing = null
                }) { Text(stringResource(R.string.todo_save)) }
            },
            dismissButton = {
                TextButton(onClick = { editing = null }) { Text(stringResource(R.string.todo_cancel)) }
            },
        )
    }
}
