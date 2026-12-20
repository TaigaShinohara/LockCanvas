package com.lockcanvas.app.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.lockcanvas.app.R
import com.lockcanvas.app.data.OptionalFeature
import com.lockcanvas.app.quick.AppEntry
import com.lockcanvas.app.quick.AppFilter
import com.lockcanvas.app.quick.QuickActionSettings
import com.lockcanvas.app.quick.QuickApps
import com.lockcanvas.app.quick.QuickNotifications
import com.lockcanvas.app.widget.LockCanvasWidgetProvider

/** Opt-in settings for the lock-screen notification, ToDo visibility and the payment / camera apps. */
@Composable
internal fun QuickActionSection(
    enabled: Set<OptionalFeature>,
    setEnabled: (OptionalFeature, Boolean) -> Unit,
    onOpenTodo: () -> Unit,
) {
    val context = LocalContext.current
    var notificationsGranted by remember { mutableStateOf(QuickNotifications.hasPostPermission(context)) }
    var paymentPackage by remember { mutableStateOf(QuickActionSettings.paymentPackage(context)) }
    var cameraPackage by remember { mutableStateOf(QuickActionSettings.cameraPackage(context)) }
    var showDenied by rememberSaveable { mutableStateOf(false) }
    var showPicker by rememberSaveable { mutableStateOf(false) }
    var showCameraPicker by rememberSaveable { mutableStateOf(false) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        notificationsGranted = QuickNotifications.hasPostPermission(context)
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        notificationsGranted = QuickNotifications.hasPostPermission(context)
        if (granted) setEnabled(OptionalFeature.QUICK_NOTIFICATION, true) else showDenied = true
    }

    SpecListItem(
        icon = Icons.Outlined.NotificationsActive,
        headline = stringResource(R.string.quick_settings_headline),
        supporting = stringResource(R.string.quick_settings_supporting),
    )
    FeatureSwitch(
        label = stringResource(R.string.quick_settings_switch),
        description = stringResource(R.string.quick_settings_switch_desc),
        checked = notificationsGranted && OptionalFeature.QUICK_NOTIFICATION in enabled,
    ) { on ->
        if (!on || Build.VERSION.SDK_INT < 33 || notificationsGranted) {
            setEnabled(OptionalFeature.QUICK_NOTIFICATION, on)
        } else {
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    FeatureSwitch(
        label = stringResource(R.string.quick_settings_todo_lock),
        description = stringResource(R.string.quick_settings_todo_lock_desc),
        checked = OptionalFeature.QUICK_TODO_ON_LOCKSCREEN in enabled,
    ) { setEnabled(OptionalFeature.QUICK_TODO_ON_LOCKSCREEN, it) }

    ListItem(
        modifier = Modifier.clickable(onClick = onOpenTodo),
        headlineContent = { Text(stringResource(R.string.quick_settings_manage_todo)) },
        trailingContent = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null) },
    )
    ListItem(
        modifier = Modifier.clickable { showPicker = true },
        headlineContent = { Text(stringResource(R.string.quick_settings_payment_app)) },
        trailingContent = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null) },
        supportingContent = {
            Text(
                paymentPackage?.let { QuickApps.labelOf(context, it) ?: it }
                    ?: stringResource(R.string.quick_settings_payment_unset),
            )
        },
    )
    ListItem(
        modifier = Modifier.clickable { showCameraPicker = true },
        headlineContent = { Text(stringResource(R.string.quick_settings_camera_app)) },
        trailingContent = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null) },
        supportingContent = {
            Text(
                cameraPackage?.let { QuickApps.labelOf(context, it) ?: it }
                    ?: stringResource(R.string.quick_settings_camera_unset),
            )
        },
    )

    if (showDenied) {
        AlertDialog(
            onDismissRequest = { showDenied = false },
            title = { Text(stringResource(R.string.quick_perm_denied_title)) },
            text = { Text(stringResource(R.string.quick_perm_denied_text)) },
            confirmButton = {
                TextButton(onClick = {
                    showDenied = false
                    context.startActivity(
                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
                    )
                }) { Text(stringResource(R.string.quick_perm_open_settings)) }
            },
            dismissButton = {
                TextButton(onClick = { showDenied = false }) { Text(stringResource(R.string.todo_close)) }
            },
        )
    }

    if (showPicker) {
        AppPickerDialog(
            title = stringResource(R.string.quick_settings_payment_app),
            loadApps = QuickApps::launchableApps,
            onDismiss = { showPicker = false },
            onSelect = { pkg ->
                QuickActionSettings.setPaymentPackage(context, pkg)
                paymentPackage = pkg
                showPicker = false
                QuickNotifications.sync(context)
            },
        )
    }

    if (showCameraPicker) {
        AppPickerDialog(
            title = stringResource(R.string.quick_settings_camera_app),
            loadApps = QuickApps::cameraApps,
            onDismiss = { showCameraPicker = false },
            onSelect = { pkg ->
                QuickActionSettings.setCameraPackage(context, pkg)
                cameraPackage = pkg
                showCameraPicker = false
                // The notification and the widget both carry the camera button.
                QuickNotifications.sync(context)
                LockCanvasWidgetProvider.refreshWidgets(context)
            },
        )
    }
}

@Composable
private fun AppPickerDialog(
    title: String,
    loadApps: (android.content.Context) -> List<AppEntry>,
    onDismiss: () -> Unit,
    onSelect: (String?) -> Unit,
) {
    val context = LocalContext.current
    val apps = remember { loadApps(context) }
    var query by rememberSaveable { mutableStateOf("") }
    val shown = remember(query, apps) { AppFilter.filter(apps, query) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    placeholder = { Text(stringResource(R.string.quick_picker_search)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                LazyColumn(modifier = Modifier.heightIn(max = 360.dp).padding(top = 8.dp)) {
                    items(shown, key = { it.packageName }) { app ->
                        ListItem(
                            modifier = Modifier.clickable { onSelect(app.packageName) },
                            headlineContent = { Text(app.label) },
                            supportingContent = {
                                Text(app.packageName, style = MaterialTheme.typography.bodySmall)
                            },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSelect(null) }) { Text(stringResource(R.string.quick_picker_clear)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.todo_cancel)) }
        },
    )
}
