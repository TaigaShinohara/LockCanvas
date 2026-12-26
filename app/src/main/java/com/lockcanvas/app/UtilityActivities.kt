package com.lockcanvas.app

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.lockcanvas.app.ui.history.HistoryScreen
import com.lockcanvas.app.ui.screens.TodoScreen
import com.lockcanvas.app.ui.theme.LockCanvasTheme

// Independent entry points keep the current editor and its navigation stack intact.
class HistoryActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        enableEdgeToEdge()
        setContent {
            LockCanvasTheme {
                Surface(Modifier.fillMaxSize()) {
                    Box(Modifier.navigationBarsPadding()) {
                        HistoryScreen(
                            onBack = ::finish,
                            openSettings = intent.getBooleanExtra("settings", false),
                            openTrends = intent.getBooleanExtra("trends", false),
                        )
                    }
                }
            }
        }
    }
}

class TodoListActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        enableEdgeToEdge()
        setContent { LockCanvasTheme { TodoScreen(onBack = ::finish) } }
    }
}
