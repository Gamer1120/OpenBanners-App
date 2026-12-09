package org.openbanners.app.ui.together

import android.content.Context
import org.openbanners.app.container
import org.openbanners.app.together.LiveAccessStore
import org.openbanners.app.together.LiveSignalingApi
import org.openbanners.app.together.PrefsStore
import org.openbanners.app.together.TogetherCache
import org.openbanners.app.together.TogetherData
import java.io.File

/** Banner Together's services, built on the app container (kept here so AppContainer stays untouched). */
class TogetherServices private constructor(context: Context) {
    private val c = context.container
    val signaling = LiveSignalingApi(c.http)
    val access = LiveAccessStore(PrefsStore(context, "banner-together-live"))
    val data = TogetherData({ url, authenticate -> c.bannergress.getRaw(url, authenticate, requireAuth = authenticate) })
    val cache = TogetherCache(File(context.cacheDir, "together"), File(context.filesDir, "together"))

    /** A room just created or joined on this device: the next room screen skips the rejoin (website skipReconnectRef). */
    data class FreshJoin(val roomId: String, val participantToken: String, val peers: List<String>)
    @Volatile var freshJoin: FreshJoin? = null
    @Volatile var pendingFeedback: Pair<String, String>? = null

    companion object {
        @Volatile private var instance: TogetherServices? = null
        fun get(context: Context): TogetherServices =
            instance ?: synchronized(this) { instance ?: TogetherServices(context.applicationContext).also { instance = it } }
    }
}
