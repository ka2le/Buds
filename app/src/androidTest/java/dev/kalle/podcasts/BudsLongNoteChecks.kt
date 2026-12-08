package dev.kalle.podcasts

import android.app.Instrumentation
import android.content.Intent
import android.graphics.Rect
import android.graphics.RectF
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.*

/** Real key events and accessibility character bounds verify that writing stays above transport/IME. */
internal fun Instrumentation.budsLongNoteChecks(check: (String,Boolean)->Unit) = runBlocking {
    val repo = targetContext.repository
    val episode = requireNotNull(repo.library.value.episode(repo.library.value.selectedEpisode))
    val position = PodcastNotesWire.Position(episode.id,episode.title,92_345,episode.episodeNumber)
    startActivitySync(Intent().setClassName(targetContext.packageName,"dev.kalle.podcasts.MainActivity")
        .setAction(PodcastNotesWire.OPEN_POSITION).putExtra("podcast_id",episode.podcastId)
        .putExtra("podcast_position",position.json().toString()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    fun all(node: AccessibilityNodeInfo?): List<AccessibilityNodeInfo> = if(node==null) emptyList() else
        listOf(node)+(0 until node.childCount).flatMap { all(node.getChild(it)) }
    fun find(predicate: (AccessibilityNodeInfo)->Boolean): AccessibilityNodeInfo {
        val end=SystemClock.uptimeMillis()+15_000
        while(SystemClock.uptimeMillis()<end) {
            all(uiAutomation.rootInActiveWindow).firstOrNull(predicate)?.let { return it }
            SystemClock.sleep(300)
        }
        error("Required note control did not appear")
    }
    fun click(node: AccessibilityNodeInfo) {
        var target: AccessibilityNodeInfo? = node
        while(target!=null && !target.isClickable) target=target.parent
        require(target?.performAction(AccessibilityNodeInfo.ACTION_CLICK)==true)
    }
    // Reveal the note area through its real scroll parent before starting a new thought.
    find { it.contentDescription?.contains("Collapse player")==true }
    val scroll = all(uiAutomation.rootInActiveWindow).firstOrNull { it.isScrollable }
    scroll?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
    click(find { it.text?.startsWith("Add note at")==true })
    find { it.isEditable && it.isFocused }
    val content = ("I can keep writing a long thought while listening and the next line stays visible. ").repeat(7)+"tailmarker42"
    sendStringSync(content)
    delay(1200)
    var field=find { it.isEditable && it.text?.toString()==content }
    check("Real keyboard typing retains every character of a long note", field.text?.toString()==content)
    field.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION,Bundle().apply {
        putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT,content.length)
        putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT,content.length)
    })
    delay(700)
    field=find { it.isEditable && it.text?.toString()==content }
    val args=Bundle().apply {
        putInt(AccessibilityNodeInfo.EXTRA_DATA_TEXT_CHARACTER_LOCATION_ARG_START_INDEX,content.lastIndex)
        putInt(AccessibilityNodeInfo.EXTRA_DATA_TEXT_CHARACTER_LOCATION_ARG_LENGTH,1)
    }
    field.refreshWithExtraData(AccessibilityNodeInfo.EXTRA_DATA_TEXT_CHARACTER_LOCATION_KEY,args)
    @Suppress("DEPRECATION")
    val caret = field.extras.getParcelableArray(AccessibilityNodeInfo.EXTRA_DATA_TEXT_CHARACTER_LOCATION_KEY)?.firstOrNull() as? RectF
    val play=find { it.contentDescription?.toString() in setOf("Play","Pause") }
    val control=Rect(); play.getBoundsInScreen(control)
    val bounds=Rect(); field.getBoundsInScreen(bounds)
    val density=targetContext.resources.displayMetrics
    var cursorPixelsVisible = false
    // Some Compose/Android combinations omit character-location extras. Verify the
    // actual rendered caret inside the editor instead of treating absent extras as clipping.
    if (caret == null) repeat(3) {
        if (!cursorPixelsVisible) {
            val bitmap=uiAutomation.takeScreenshot().copy(android.graphics.Bitmap.Config.ARGB_8888,false)
            val pixels=IntArray(bitmap.width*bitmap.height)
            bitmap.getPixels(pixels,0,bitmap.width,0,0,bitmap.width,bitmap.height)
            for(x in bounds.left.coerceAtLeast(0) until bounds.right.coerceAtMost(bitmap.width)) {
                var vertical=0
                for(y in bounds.top.coerceAtLeast(0) until minOf(bounds.bottom,control.top,bitmap.height)) {
                    val color=pixels[y*bitmap.width+x]
                    val orange=kotlin.math.abs(android.graphics.Color.red(color)-240)<12 && kotlin.math.abs(android.graphics.Color.green(color)-161)<12 && kotlin.math.abs(android.graphics.Color.blue(color)-90)<12
                    vertical=if(orange) vertical+1 else 0
                    if(vertical>10*density.scaledDensity) cursorPixelsVisible=true
                }
            }
            java.io.File(targetContext.getExternalFilesDir(null),"long-note-ui.png").outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it) }
            bitmap.recycle()
            if(!cursorPixelsVisible) delay(350)
        }
    }
    check("The final typed line remains visibly above compact playback controls (caret=$caret, controls=$control)",
        caret?.let { it.top>=0 && it.bottom<=control.top+2 } ?: cursorPixelsVisible)
    check("Writing retains at least four visible lines instead of the previous two-line slot", bounds.height() >= 4*21*density.density*density.scaledDensity/density.density)
    check("Playback contracts stay available while the keyboard is open", control.height() <= 60*density.density &&
        all(uiAutomation.rootInActiveWindow).any { it.contentDescription?.toString()=="Episode position" })
}
