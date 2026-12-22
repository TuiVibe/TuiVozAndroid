/** Main activity: hosts Compose root and OAuth deep-link state. */
package app.tuivoz

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import app.tuivoz.feature.TuiVozRoot
import app.tuivoz.settings.TuiVozTheme

class MainActivity : ComponentActivity() {
    private val oauthUri = mutableStateOf<Uri?>(null)
    private val deepLink = mutableStateOf<Uri?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
        hideNavigationBar()
        oauthUri.value = oauthFromIntent(intent)
        deepLink.value = threadLinkFromIntent(intent)
        val graph = TuiVozApp.graph
        setContent {
            val settings by graph.settings.settings.collectAsState()
            TuiVozTheme(settings) {
                TuiVozRoot(graph = graph, oauthUri = oauthUri, deepLink = deepLink)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        hideNavigationBar()
        TuiVozApp.graph.updater.onResume(this)
    }

    override fun onStop() {
        if (!isChangingConfigurations) TuiVozApp.graph.readingPosition.persist()
        super.onStop()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideNavigationBar()
    }

    private fun hideNavigationBar() {
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
            WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
        } else {
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        controller.setAppearanceLightNavigationBars(false)
        controller.hide(WindowInsetsCompat.Type.navigationBars())
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        oauthFromIntent(intent)?.let { oauthUri.value = it }
        threadLinkFromIntent(intent)?.let { deepLink.value = it }
    }

    private fun oauthFromIntent(intent: Intent?): Uri? {
        val data = intent?.data ?: return null
        return if (data.scheme == "vozma26" && data.host == "oauth") data else null
    }

    private fun threadLinkFromIntent(intent: Intent?): Uri? {
        val data = intent?.data ?: return null
        if (data.scheme != "http" && data.scheme != "https") return null
        val host = data.host?.lowercase().orEmpty()
        if (host != "voz.vn" && host != "www.voz.vn") return null
        return data
    }
}
