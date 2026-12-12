package dev.kalle.podcasts

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import org.json.JSONObject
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
    private var noteRequest by mutableStateOf<PodcastPositionRequest?>(null)
    private fun readNoteIntent(intent: Intent) {
        if (intent.action != PodcastNotesWire.OPEN_POSITION) return
        noteRequest = runCatching {
            PodcastPositionRequest(requireNotNull(intent.getStringExtra("podcast_id")),
                PodcastNotesWire.position(JSONObject(requireNotNull(intent.getStringExtra("podcast_position")))))
        }.getOrNull()
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); readNoteIntent(intent) }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        readNoteIntent(intent)
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(0xFF101113.toInt()), navigationBarStyle = SystemBarStyle.dark(0xFF101113.toInt()))
        setContent { PodcastTheme { PodcastsApp(repository, controller, connectionError, reconnect = { attempts = 0; connect() }, noteRequest = noteRequest, noteHandled = { noteRequest = null; intent.action = Intent.ACTION_MAIN; intent.removeExtra("podcast_position") }) } }
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 100)
    }
    override fun onStart() { super.onStart(); repository.appVisible = true; HeadphoneStandbyService.reconcile(this); attempts = 0; connect() }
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
        connectionError = uiText("Player connection interrupted.", "Anslutningen till spelaren bröts.")
        if (attempts < 4) lifecycleScope.launch { delay(1500L * attempts.coerceAtLeast(1)); if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) && token == generation) connect() }
    }
    override fun onStop() {
        repository.appVisible = false
        ++generation; controller = null; future?.let(MediaController::releaseFuture); future = null
        super.onStop()
    }
}
