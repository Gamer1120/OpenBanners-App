package org.openbanners.app.ui.guider

import android.content.Context
import android.graphics.drawable.BitmapDrawable
import org.openbanners.app.ui.map.labelMarker

/**
 * A mission waypoint on the BannerGuider map (MissionStepMarker.jsx): the first step a 24 dp dot in the mission's
 * colour with its number, every other step a 12 dp dot.
 */
fun missionStepIcon(context: Context, color: Int, isFirst: Boolean, missionNumber: Int): BitmapDrawable =
    if (isFirst) labelMarker(context, missionNumber.toString(), color, 0xFF000000.toInt(), sizeDp = 26f)
    else labelMarker(context, "", color, 0, sizeDp = 13f, stroke = 0xCC000000.toInt())
