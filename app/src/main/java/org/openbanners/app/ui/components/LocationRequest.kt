package org.openbanners.app.ui.components

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import org.openbanners.app.i18n.t

/**
 * Asks for location and calls [onGranted] once it's allowed (straight away when it already is). When Android no longer
 * shows its permission dialog (refused twice, or "Don't allow" for good), a short dialog explains it and opens this
 * app's Android settings; before, the button just did nothing.
 */
@Composable
fun rememberLocationRequest(onDenied: () -> Unit = {}, onGranted: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val granted by rememberUpdatedState(onGranted)
    val denied by rememberUpdatedState(onDenied)
    var blocked by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result.values.any { it }) granted()
        else {
            denied()
            if (DeviceLocation.blockedForGood(context)) blocked = true
        }
    }
    if (blocked) {
        AlertDialog(
            onDismissRequest = { blocked = false },
            text = { Text(t("Location access is off for OpenBanners and Android won't ask again. You can allow it in the app's settings.")) },
            confirmButton = { TextButton(onClick = { blocked = false; DeviceLocation.openAppSettings(context) }) { Text(t("Open settings")) } },
            dismissButton = { TextButton(onClick = { blocked = false }) { Text(t("Cancel")) } },
        )
    }
    return { if (DeviceLocation.granted(context)) granted() else launcher.launch(DeviceLocation.permissions) }
}

private fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) { if (c is Activity) return c; c = c.baseContext }
    return null
}

/** True right after a refusal when Android won't ask again: it no longer wants a rationale for either permission. */
fun DeviceLocation.blockedForGood(context: Context): Boolean {
    val activity = context.findActivity() ?: return false
    return permissions.none { ActivityCompat.shouldShowRequestPermissionRationale(activity, it) }
}

/** This app's page in Android's settings (Permissions → Location). */
fun DeviceLocation.openAppSettings(context: Context) {
    try {
        context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + context.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: RuntimeException) {
        Toast.makeText(context, t("Couldn't open Android settings"), Toast.LENGTH_LONG).show()
    }
}
