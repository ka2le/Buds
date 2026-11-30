package dev.kalle.podcasts

import android.Manifest
import android.content.ComponentName
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import androidx.compose.runtime.*
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private var controller by mutableStateOf<MediaController?>(null)
    private var future: ListenableFuture<MediaController>? = null
    private var generation = 0
    private var attempts = 0
    private var connectionError by mutableStateOf<String?>(null)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(0xFF101113.toInt()), navigationBarStyle = SystemBarStyle.dark(0xFF101113.toInt()))
        setContent { PodcastTheme { PodcastsApp(repository, controller, connectionError) { attempts = 0; connect() } } }
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 100)
    }
    override fun onStart() { super.onStart(); attempts = 0; connect() }
    private fun connect() {
        val token = ++generation
        future?.let(MediaController::releaseFuture); future = null; controller = null
        attempts++
        val pending = MediaController.Builder(this, SessionToken(this, ComponentName(this, PlaybackService::class.java))).setListener(object : MediaController.Listener {
            override fun onDisconnected(controller: MediaController) {
                if (token == generation) {
                    this@MainActivity.controller = null
                    retryConnection(token)
                }
            }
        }).buildAsync()
        future = pending
        pending.addListener({
            if (token == generation && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                runCatching { pending.get() }.onSuccess { controller = it; attempts = 0; connectionError = null }.onFailure { retryConnection(token) }
            }
        }, ContextCompat.getMainExecutor(this))
    }
    private fun retryConnection(token: Int) {
        connectionError = "Player connection interrupted."
        if (attempts < 4) lifecycleScope.launch { delay(1500L * attempts.coerceAtLeast(1)); if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) && token == generation) connect() }
    }
    override fun onStop() {
        ++generation; controller = null; future?.let(MediaController::releaseFuture); future = null
        super.onStop()
    }
}
