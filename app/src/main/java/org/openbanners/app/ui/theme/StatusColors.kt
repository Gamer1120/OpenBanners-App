package org.openbanners.app.ui.theme

import org.openbanners.app.data.ListType

/**
 * To do / Done / Hidden colours, the same as openbanners.org (2026-12-29 status design). ARGB longs, so the mapping is
 * plain Kotlin and unit-testable; the composables in ui/components/StatusUi.kt turn them into Compose colours.
 * [background]: the whole card's tint; [pressed]: its pressed variant; [line]: the 1 dp border; [strong]: the 4 dp
 * stripe, badges, chip dots and active buttons; [onStrong]: icons and text on [strong].
 */
data class StatusPalette(val background: Long, val pressed: Long, val line: Long, val strong: Long, val onStrong: Long)

object StatusColors {
    val DarkTodo = StatusPalette(0xFF4B3410, 0xFF5A3E13, 0x47F0BE5A, 0xFFE4AA3A, 0xFF241703)
    val DarkDone = StatusPalette(0xFF173F26, 0xFF1C4A2D, 0x3D82D296, 0xFF69B77B, 0xFF0B2414)
    val DarkHidden = StatusPalette(0xFF431E1E, 0xFF522424, 0x3DF5A8A8, 0xFFD47777, 0xFF2A0C0C)

    val LightTodo = StatusPalette(0xFFFBECC8, 0xFFF6E0AC, 0x59B7791F, 0xFFB7791F, 0xFFFFFFFF)
    val LightDone = StatusPalette(0xFFD6EFDC, 0xFFC5E7CD, 0x592F8A4A, 0xFF2F8A4A, 0xFFFFFFFF)
    val LightHidden = StatusPalette(0xFFF6D9D9, 0xFFF0C8C8, 0x59B84A4A, 0xFFB84A4A, 0xFFFFFFFF)

    /** Null for a banner on no list (a plain card). */
    fun palette(type: ListType?, dark: Boolean): StatusPalette? = when (type) {
        ListType.TODO -> if (dark) DarkTodo else LightTodo
        ListType.DONE -> if (dark) DarkDone else LightDone
        ListType.HIDDEN -> if (dark) DarkHidden else LightHidden
        ListType.NONE, null -> null
    }

    /** From the API's listType string ("todo", "done", "blacklist"/"hide"). */
    fun palette(listType: String?, dark: Boolean): StatusPalette? = palette(ListType.fromApi(listType), dark)
}
