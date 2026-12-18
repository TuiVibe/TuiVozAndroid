/** Main activity: hosts Compose root and OAuth deep-link state. */
package app.tuivoz

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import app.tuivoz.feature.TuiVozRoot
import app.tuivoz.settings.TuiVozTheme

class MainActivity : ComponentActivity() {
    private val oauthUri = mutableStateOf<Uri?>(null)
    private val deepLink = mutableStateOf<Uri?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        oauthUri.value = oauthFromIntent(intent)
        deepLink.value = threadLinkFromIntent(intent)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1001)
        }
        val graph = TuiVozApp.graph
        setContent {
            val settings by graph.settings.settings.collectAsState()
            TuiVozTheme(settings) {
                TuiVozRoot(graph = graph, oauthUri = oauthUri, deepLink = deepLink)
            }
        }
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
