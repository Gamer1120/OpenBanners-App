package org.openbanners.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.ViewList
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import org.openbanners.app.data.BannerFilters
import org.openbanners.app.data.BannerSort
import org.openbanners.app.i18n.t

/** Sort, Filters (n) and Wall/List: the controls row above banner lists (website: SortingButtons + BannerFilterButton + ViewModeToggle). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ListControls(
    sort: BannerSort,
    sorts: List<BannerSort>,
    onSort: (BannerSort) -> Unit,
    filters: BannerFilters,
    onFilters: (BannerFilters) -> Unit,
    signedIn: Boolean,
    viewMode: String,
    onViewMode: (String) -> Unit,
    modifier: Modifier = Modifier,
    trailing: @Composable () -> Unit = {},
) {
    var sortMenu by remember { mutableStateOf(false) }
    var sheet by remember { mutableStateOf(false) }
    FlowRow(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        androidx.compose.foundation.layout.Box {
            AssistChip(onClick = { sortMenu = true }, label = { Text(t(sort.label)) }, leadingIcon = { Icon(Icons.AutoMirrored.Outlined.Sort, null, Modifier.size(18.dp)) })
            DropdownMenu(sortMenu, onDismissRequest = { sortMenu = false }) {
                sorts.forEach { s ->
                    DropdownMenuItem(text = { Text(t(s.label)) }, onClick = { sortMenu = false; onSort(s) },
                        trailingIcon = { if (s == sort) Icon(Icons.Outlined.Check, null, tint = MaterialTheme.colorScheme.primary) })
                }
            }
        }
        val count = filters.activeCount(includeListState = signedIn)
        FilterChip(
            selected = count > 0,
            onClick = { sheet = true },
            label = { Text(if (count > 0) t("Filters ({count})", "count" to count) else t("Filters")) },
            leadingIcon = { Icon(Icons.Outlined.FilterList, null, Modifier.size(18.dp)) },
        )
        FilterChip(
            selected = viewMode == "compact",
            onClick = { onViewMode(if (viewMode == "compact") "visual" else "compact") },
            label = { Text(if (viewMode == "compact") t("List") else t("Wall")) },
            leadingIcon = { Icon(if (viewMode == "compact") Icons.Outlined.ViewList else Icons.Outlined.GridView, null, Modifier.size(18.dp)) },
        )
        trailing()
    }
    if (sheet) FilterSheet(filters, signedIn, onDismiss = { sheet = false }, onApply = { onFilters(it) })
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun FilterSheet(initial: BannerFilters, signedIn: Boolean, onDismiss: () -> Unit, onApply: (BannerFilters) -> Unit) {
    var f by remember { mutableStateOf(initial) }
    fun set(n: BannerFilters) { f = n; onApply(n) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding().padding(bottom = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(t("Banner Filters"), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                TextButton(onClick = { set(BannerFilters()) }) { Text(t("Reset")) }
            }
            SwitchRow(t("Show offline banners"), null, f.showOffline) { set(f.copy(showOffline = it)) }
            if (signedIn) {
                SwitchRow(t("Show hidden banners"), t("To do and Done markers can't be shown."), f.showHidden) {
                    set(if (it) f.copy(showHidden = true, hideDone = false, todoOnly = false) else f.copy(showHidden = false))
                }
                SwitchRow(t("Hide done banners"), t("Can't be combined with Show hidden banners."), f.hideDone, enabled = !f.showHidden) {
                    set(f.copy(hideDone = it, todoOnly = if (it) f.todoOnly else f.todoOnly))
                }
                SwitchRow(t("Only to do banners"), t("Can't be combined with Show hidden banners or Show done banners."), f.todoOnly, enabled = !f.showHidden) {
                    set(f.copy(todoOnly = it, hideDone = if (it) true else f.hideDone))
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(t("Distance"), style = MaterialTheme.typography.titleSmall)
            val kmCustom = remember { mutableStateOf(f.minKm.isNotEmpty() || (f.maxKm.isNotEmpty() && f.maxKm.toIntOrNull() !in BannerFilters.PRESET_MAX_KM)) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = !kmCustom.value && f.maxKm.isEmpty() && f.minKm.isEmpty(), onClick = { kmCustom.value = false; set(f.copy(minKm = "", maxKm = "")) }, label = { Text(t("Any")) })
                BannerFilters.PRESET_MAX_KM.forEach { km ->
                    FilterChip(selected = !kmCustom.value && f.minKm.isEmpty() && f.maxKm == km.toString(), onClick = { kmCustom.value = false; set(f.copy(minKm = "", maxKm = km.toString())) }, label = { Text("< $km km") })
                }
                FilterChip(selected = kmCustom.value, onClick = { kmCustom.value = true }, label = { Text(t("Custom")) })
            }
            if (kmCustom.value) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(f.minKm, { v -> set(f.copy(minKm = v.filter { it.isDigit() || it == '.' || it == ',' }.take(6))) }, Modifier.weight(1f), label = { Text(t("Minimum km")) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                    OutlinedTextField(f.maxKm, { v -> set(f.copy(maxKm = v.filter { it.isDigit() || it == '.' || it == ',' }.take(6))) }, Modifier.weight(1f), label = { Text(t("Maximum km")) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                }
                Text(t("Leave a field empty to remove that limit."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(12.dp))
            Text(t("Number of missions"), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BannerFilters.PRESET_MISSIONS.forEach { n ->
                    FilterChip(selected = f.missionsMode == "preset" && f.minMissions == n, onClick = { set(f.copy(missionsMode = "preset", minMissions = n)) },
                        label = { Text(if (n == 0) t("Any") else "$n+") })
                }
                FilterChip(selected = f.missionsMode == "custom", onClick = { set(f.copy(missionsMode = "custom")) }, label = { Text(t("Custom")) })
            }
            if (f.missionsMode == "custom") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(f.customMinMissions, { v -> set(f.copy(customMinMissions = v.filter { it.isDigit() }.take(4))) }, Modifier.weight(1f), label = { Text(t("Minimum")) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    OutlinedTextField(f.customMaxMissions, { v -> set(f.copy(customMaxMissions = v.filter { it.isDigit() }.take(4))) }, Modifier.weight(1f), label = { Text(t("Maximum")) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                }
                Text(t("Leave a field empty to remove that limit."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun SwitchRow(title: String, body: String?, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            body?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

@Composable
fun <T> Segmented(options: List<T>, selected: T, label: @Composable (T) -> String, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    SingleChoiceSegmentedButtonRow(modifier.fillMaxWidth()) {
        options.forEachIndexed { i, o ->
            SegmentedButton(selected = o == selected, onClick = { onSelect(o) }, shape = SegmentedButtonDefaults.itemShape(i, options.size)) { Text(label(o), maxLines = 1) }
        }
    }
}

@Suppress("unused")
@Composable
private fun CountBadge(n: Int, content: @Composable () -> Unit) { BadgedBox(badge = { if (n > 0) Badge { Text("$n") } }) { content() } }
