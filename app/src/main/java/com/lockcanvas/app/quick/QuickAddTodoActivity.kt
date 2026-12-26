package com.lockcanvas.app.quick

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import com.lockcanvas.app.R
import com.lockcanvas.app.ui.theme.LockCanvasTheme
import kotlinx.coroutines.launch

/** Small dialog opened from the "add ToDo" quick-settings tile. */
class QuickAddTodoActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            LockCanvasTheme {
                QuickAddTodoDialog(onFinished = { finish() })
            }
        }
    }
}

@Composable
private fun QuickAddTodoDialog(onFinished: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var title by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }

    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    fun submit() {
        if (busy) return
        if (TodoOps.normalizeTitle(title).isEmpty()) {
            onFinished()
            return
        }
        busy = true
        scope.launch {
            failed = try { !TodoRepository.getInstance(context).add(title) } catch (_: java.io.IOException) { true }
            busy = false
            if (!failed) onFinished()
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onFinished() },
        title = { Text(stringResource(R.string.todo_add_title)) },
        text = {
            // The text field lives in the dialog window, so request focus from inside this
            // content. Doing it in the Activity's composition runs before the focusRequester
            // modifier is attached and throws IllegalStateException.
            LaunchedEffect(Unit) { focus.requestFocus() }
            OutlinedTextField(
                value = title, enabled = !busy, isError = failed,
                supportingText = if (failed) {{ Text(stringResource(R.string.todo_failed)) }} else null,
                onValueChange = { title = it.take(TodoOps.MAX_TITLE_LENGTH) },
                singleLine = true,
                placeholder = { Text(stringResource(R.string.todo_add_hint)) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit() }),
                modifier = Modifier.focusRequester(focus),
            )
        },
        confirmButton = { TextButton(enabled = !busy, onClick = { submit() }) { Text(stringResource(R.string.todo_add_button)) } },
        dismissButton = { TextButton(enabled = !busy, onClick = onFinished) { Text(stringResource(R.string.todo_cancel)) } },
    )
}
