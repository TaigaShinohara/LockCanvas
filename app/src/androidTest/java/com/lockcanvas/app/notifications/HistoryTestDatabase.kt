package com.lockcanvas.app.notifications

// SQLiteOpenHelper has close() on API 26 but cannot be cast to AutoCloseable there.
// The app owns a process-wide helper. These tests open and close their own handles.
internal inline fun <T> HistoryDatabase.useForTest(block: (HistoryDatabase) -> T): T =
    try {
        block(this)
    } finally {
        close()
    }
