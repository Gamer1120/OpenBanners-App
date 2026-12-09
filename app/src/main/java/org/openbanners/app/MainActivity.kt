package org.openbanners.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import org.openbanners.app.data.AppLink
import org.openbanners.app.ui.AppRoot
import org.openbanners.app.ui.theme.OpenBannersTheme

class MainActivity : ComponentActivity() {
    private val bannerLinks = Channel<AppLink>(Channel.BUFFERED)

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val settings = container.settings
        setContent {
            val theme by settings.theme.collectAsStateWithLifecycle()
            val dynamic by settings.dynamicColor.collectAsStateWithLifecycle()
            OpenBannersTheme(theme, dynamic) {
                AppRoot(bannerLinks.receiveAsFlow())
            }
        }
        if (savedInstanceState == null) handle(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent?) {
        val link: String? = when (intent?.action) {
            Intent.ACTION_VIEW -> intent.dataString
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)?.let { text -> Regex("https?://\\S+").find(text)?.value }
            else -> null
        }
        if (link == null) return
        val uri = Uri.parse(link)
        val auth = container.auth
        if (auth.isRedirect(uri)) {
            lifecycleScope.launch {
                val error = auth.handleRedirect(uri)
                if (error == null) {
                    runCatching { auth.setAgent(container.bannergress.agentName()) }
                    Toast.makeText(this@MainActivity, "Signed in with Bannergress", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this@MainActivity, error, Toast.LENGTH_LONG).show()
                }
            }
            return
        }
        // Banner pages, walk mode (/banner/<id>/walk) and BannerGuider (/bannerguider/<id>).
        AppLink.parse(link)?.let { target -> lifecycleScope.launch { bannerLinks.send(target) } }
            ?: Toast.makeText(this, "That isn't a banner link.", Toast.LENGTH_SHORT).show()
    }
}
