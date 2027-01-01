package dev.kalle.podcasts

import android.app.Activity
import android.app.Instrumentation
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import java.util.concurrent.TimeUnit

/** Runs only on the task-owned emulator, with external backed-up fixtures. No production test hooks. */
class ListeningChecks : Instrumentation() {
    private var scenario = "usage"
    override fun onCreate(arguments: Bundle?) { scenario = arguments?.getString("scenario") ?: scenario; super.onCreate(arguments); start() }
    override fun onStart() {
        val results = mutableListOf<String>()
        fun main(block: () -> Unit) {
            var failure: Throwable? = null
            runOnMainSync { try { block() } catch (error: Throwable) { failure = error } }
            failure?.let { throw it }
        }
        fun check(name: String, value: Boolean) { require(value) { name }; results += "PASS: $name" }
        fun request(token: String? = null) = requireNotNull(targetContext.contentResolver.call(
            Uri.parse("content://${ListeningGate.AUTHORITY}"), "listen.v1", null, Bundle().apply { putString("confirmation", token) }))
        try {
            when (scenario) {
                "usage", "off", "unlock", "exception" -> {
                    check("first playback allowed", request().getString("status") == "allowed")
                    check("repeated delivery allowed without another approval", request().getString("status") == "allowed")
                }
                "limit" -> {
                    val first = request(); val token = first.getString("confirmation")
                    check("warn before count or playback", first.getString("status") == "warn" && token != null)
                    check("warn names the current streak", first.getString("message").orEmpty().contains("3 day streak"))
                    check("forged confirmation rejected", request("wrong").getString("status") == "warn")
                    check("fresh confirmation approves", request(token).getString("status") == "allowed")
                    check("replayed confirmation cannot increment again", request(token).getString("status") == "allowed")
                }
                "blocked", "task" -> check("screen-only rule cannot be bypassed", request("wrong").getString("status") == "blocked")
                "repeat" -> {
                    check("repeat equality allowed", request().getString("status") == "allowed")
                    targetContext.contentResolver.call(Uri.parse("content://${ListeningGate.AUTHORITY}"), "listen.end.v1", null, null)
                    val next = request()
                    check("next repeat visit warns above maximum", next.getString("status") == "warn")
                    check("repeat approval succeeds", request(next.getString("confirmation")).getString("status") == "allowed")
                }
                "playback" -> {
                    val future = MediaController.Builder(targetContext, SessionToken(targetContext, ComponentName(targetContext, PlaybackService::class.java))).buildAsync()
                    val controller = future.get(15, TimeUnit.SECONDS)
                    main { controller.prepare(); controller.play() }
                    // Await either actual synthesized speech completion or the visible no-voice recovery.
                    val until = SystemClock.elapsedRealtime() + 30_000
                    var heardWarning = false
                    while (SystemClock.elapsedRealtime() < until) {
                        SystemClock.sleep(500)
                        var done = false
                        main {
                            if (controller.currentMediaItem?.mediaId == ListeningGate.WARNING_ID) heardWarning = true
                            done = targetContext.repository.listeningNotice.value?.contains("Voice unavailable") == true ||
                                (heardWarning && !controller.playWhenReady && controller.currentMediaItem?.mediaId != ListeningGate.WARNING_ID)
                        }
                        if (done) break
                    }
                    val missingVoice = targetContext.repository.listeningNotice.value?.contains("Voice unavailable") == true
                    check(if (heardWarning) "synthesized warning played through media session" else "missing voice uses visible warning recovery",
                        heardWarning || missingVoice)
                    main {
                        check("podcast remains paused for warning", !controller.playWhenReady && controller.currentMediaItem?.mediaId == "headphone-current")
                        check("position retained during warning", controller.currentPosition in 59_500..60_500)
                        check("warning remains visible", targetContext.repository.listeningNotice.value?.contains("Press Play again") == true)
                    }
                    if (missingVoice) {
                        startActivitySync(Intent(targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        SystemClock.sleep(1000)
                        main { controller.play() }
                    } else {
                        fun headsetPlay() = uiAutomation.executeShellCommand("cmd media_session dispatch play").use {
                            android.os.ParcelFileDescriptor.AutoCloseInputStream(it).bufferedReader().readText()
                        }
                        headsetPlay()
                        SystemClock.sleep(500)
                        main {
                            check("immediate headset Play leaves confirmation pending", !controller.playWhenReady &&
                                targetContext.repository.playback?.warning?.blocksPress == true)
                        }
                        SystemClock.sleep(2_600)
                        main { check("early press was discarded", !controller.playWhenReady) }
                        headsetPlay()
                    }
                    SystemClock.sleep(3000)
                    main {
                        check("second play starts saved podcast", controller.isPlaying && controller.currentMediaItem?.mediaId == "headphone-current")
                        check("confirmation clears warning", targetContext.repository.listeningNotice.value == null)
                        check("effective speed retained", kotlin.math.abs(controller.playbackParameters.speed - 1.25f) < .001f)
                        controller.pause(); controller.release()
                    }
                }
                "handover" -> {
                    fun shell(command: String): String = getUiAutomation().executeShellCommand(command).use {
                        android.os.ParcelFileDescriptor.AutoCloseInputStream(it).bufferedReader().readText()
                    }
                    val future = MediaController.Builder(targetContext, SessionToken(targetContext, ComponentName(targetContext, PlaybackService::class.java))).buildAsync()
                    val controller = future.get(15, TimeUnit.SECONDS)
                    main { targetContext.repository.setHeadphoneResume(true) }
                    SystemClock.sleep(800)
                    context.startForegroundService(Intent().setComponent(ComponentName("dev.kalle.podcasts.test", MediaRivalService::class.java.name)))
                    val audio = targetContext.getSystemService(android.media.AudioManager::class.java)
                    val activeUntil = SystemClock.elapsedRealtime() + 15_000
                    while (!audio.isMusicActive && SystemClock.elapsedRealtime() < activeUntil) SystemClock.sleep(100)
                    check("rival actually started audio", audio.isMusicActive)
                    targetContext.startForegroundService(Intent(targetContext, PlaybackService::class.java).setAction(PlaybackService.HEADPHONE_RESUME))
                    SystemClock.sleep(400)
                    main { check("active rival audio is not replaced", controller.currentMediaItem?.mediaId == "headphone-current" && !controller.playWhenReady) }
                    val idleUntil = SystemClock.elapsedRealtime() + 15_000
                    while (audio.isMusicActive && SystemClock.elapsedRealtime() < idleUntil) SystemClock.sleep(100)
                    SystemClock.sleep(500)
                    check("rival owns media buttons after resting", shell("dumpsys media_session").contains("Media button session is dev.kalle.podcasts.test"))
                    targetContext.startForegroundService(Intent(targetContext, PlaybackService::class.java).setAction(PlaybackService.HEADPHONE_RESUME))
                    val readyUntil = SystemClock.elapsedRealtime() + 15_000
                    var restored = false
                    while (!restored && SystemClock.elapsedRealtime() < readyUntil) {
                        SystemClock.sleep(250)
                        main { restored = !controller.playWhenReady && controller.currentMediaItem?.mediaId == "headphone-current" }
                    }
                    main {
                        check("silent registration restores podcast paused (id=${controller.currentMediaItem?.mediaId}, ready=${controller.playWhenReady}, state=${controller.playbackState}, error=${controller.playerError})", restored)
                        check("silent registration preserves position", controller.currentPosition in 59_500..60_500)
                        check("silent registration does not contact One Breath", targetContext.repository.listeningNotice.value == null)
                    }
                    check("Buds becomes last media button target", shell("dumpsys media_session").contains("Media button session is dev.kalle.podcasts/"))
                    check("silent registration adds no open", !shell("run-as dev.kalle.onebreath cat shared_prefs/one_breath.xml").contains("name=\"opens:dev.kalle.podcasts\""))
                    main { controller.release() }
                    targetContext.stopService(Intent(targetContext, PlaybackService::class.java))
                    SystemClock.sleep(1200)
                    shell("cmd media_session dispatch play")
                    SystemClock.sleep(3000)
                    val resumed = MediaController.Builder(targetContext, SessionToken(targetContext, ComponentName(targetContext, PlaybackService::class.java))).buildAsync().get(15, TimeUnit.SECONDS)
                    val playUntil = SystemClock.elapsedRealtime() + 15_000
                    var playing = false
                    while (!playing && SystemClock.elapsedRealtime() < playUntil) {
                        SystemClock.sleep(200)
                        main { playing = resumed.isPlaying }
                    }
                    main {
                        check("standby preserves headset Play after activity controller releases", resumed.isPlaying && resumed.currentMediaItem?.mediaId == "headphone-current")
                        resumed.pause(); resumed.release()
                        targetContext.repository.setHeadphoneResume(false)
                    }
                    context.stopService(Intent().setComponent(ComponentName("dev.kalle.podcasts.test", MediaRivalService::class.java.name)))
                }
            }
            finish(Activity.RESULT_OK, Bundle().apply { putString("stream", results.joinToString("\n") + "\n") })
        } catch (error: Throwable) {
            finish(Activity.RESULT_CANCELED, Bundle().apply { putString("stream", results.joinToString("\n") + "\nFAIL: " + error.stackTraceToString()) })
        }
    }
}
