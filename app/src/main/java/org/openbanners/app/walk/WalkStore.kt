package org.openbanners.app.walk

import android.content.Context

/**
 * Walk mode progress and the BannerGuider mission, per banner, on this device (the website keeps them in
 * localStorage). Written at once (commit), so a tap's state is saved before Ingress opens.
 */
class WalkStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("walk", Context.MODE_PRIVATE)

    fun load(bannerId: String): WalkState = WalkMode.decodeState(prefs.getString(WalkMode.STATE_PREFIX + bannerId, null))

    fun save(bannerId: String, state: WalkState) {
        val editor = prefs.edit()
        if (WalkMode.isEmpty(state)) editor.remove(WalkMode.STATE_PREFIX + bannerId)
        else editor.putString(WalkMode.STATE_PREFIX + bannerId, WalkMode.encodeState(state))
        editor.commit()
    }

    /** BannerGuider: missions opened so far (0…n), kept per banner. */
    fun guiderMission(bannerId: String): Int? = prefs.getInt(GUIDER_PREFIX + bannerId, -1).takeIf { it >= 0 }

    fun saveGuiderMission(bannerId: String, mission: Int) {
        prefs.edit().putInt(GUIDER_PREFIX + bannerId, mission).apply()
    }

    companion object {
        const val GUIDER_PREFIX = "openbanners-guider:"
    }
}
