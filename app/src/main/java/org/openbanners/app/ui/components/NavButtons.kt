package org.openbanners.app.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import org.openbanners.app.i18n.t

/**
 * The top bar's back arrow (navigation contract "back"): AppNav.up goes back when there is in-app history and
 * otherwise up to the parent page.
 */
@Composable
fun BackArrow(onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.testTag("nav:back")) { Icon(Icons.AutoMirrored.Filled.ArrowBack, t("Back")) }
}
