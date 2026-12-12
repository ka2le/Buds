// Local podcast-note protocol v1. Keep this file mirrored in Buds and Sir Knote.
package dev.kalle.podcasts

import org.json.JSONArray
import org.json.JSONObject

internal object PodcastNotesWire {
    const val KIND = "podcast_notes"
    const val URI = "content://dev.kalle.aichat.podcasts/notes"
    const val OPEN_NOTE = "dev.kalle.aichat.OPEN_PODCAST_NOTE"
    const val OPEN_POSITION = "dev.kalle.podcasts.OPEN_POSITION"

    data class Position(val episodeId: String, val episodeTitle: String, val positionMs: Long,
        val episodeNumber: Int? = null, val seasonNumber: Int? = null, val published: Long = 0) {
        val episodeLabel get() = episodeNumber?.let { n -> seasonNumber?.let { (if (AppLanguage.swedish) "S$it · Avsn. $n" else "S$it · Ep. $n") } ?: (if (AppLanguage.swedish) "Avsn. $n" else "Ep. $n") } ?: episodeTitle
        val label get() = "$episodeLabel · ${clock(positionMs)}"
        fun json() = JSONObject().put("episodeId", episodeId).put("episodeTitle", episodeTitle)
            .put("positionMs", positionMs).put("episodeNumber", episodeNumber ?: JSONObject.NULL)
            .put("seasonNumber", seasonNumber ?: JSONObject.NULL).put("published", published)
    }
    data class Entry(val id: String, val text: String, val position: Position)
    fun position(j: JSONObject) = Position(j.getString("episodeId"), j.getString("episodeTitle"), j.getLong("positionMs"),
        (j.opt("episodeNumber") as? Number)?.toInt(), (j.opt("seasonNumber") as? Number)?.toInt(), j.optLong("published")).also {
        require(it.episodeId.isNotBlank() && it.episodeId.length <= 256 && it.episodeTitle.length <= 10_000 &&
            it.positionMs in 0..31_536_000_000L && (it.episodeNumber == null || it.episodeNumber >= 0) &&
            (it.seasonNumber == null || it.seasonNumber >= 0)) { uiText("Invalid podcast position", "Ogiltig position i podden") }
    }
    val order = compareBy<Entry> { it.position.published }.thenBy { it.position.seasonNumber ?: 0 }
        .thenBy { it.position.episodeNumber ?: 0 }.thenBy { it.position.episodeId }.thenBy { it.position.positionMs }
    fun encode(rows: List<Entry>) = JSONArray(rows.map { JSONObject().put("id", it.id).put("text", it.text)
        .put("position", it.position.json()) }).toString()
    fun decode(raw: String): List<Entry> {
        require(raw.length <= 200_000) { uiText("This podcast's notes are too large", "Poddens anteckningar är för stora") }
        val array = JSONArray(raw)
        return List(array.length()) { i -> array.getJSONObject(i).let {
            Entry(it.getString("id"), it.getString("text"), position(it.getJSONObject("position")))
        } }.also { rows -> require(rows.all { it.id.isNotBlank() && it.id.length <= 256 } && rows.map { it.id }.distinct().size == rows.size) { uiText("Invalid note identities", "Ogiltiga antecknings-ID:n") } }
    }
    // Apply just the changed text. Anchors are immutable; stale typing never revives a deleted note.
    fun merge(current: List<Entry>, before: List<Entry>, after: List<Entry>): List<Entry> {
        val old = before.associateBy { it.id }; val next = after.associateBy { it.id }
        val removed = old.keys - next.keys
        return (current.filterNot { it.id in removed }.map { row ->
            val b = old[row.id]; val a = next[row.id]
            if (b != null && a != null && b.text != a.text) row.copy(text = a.text) else row
        } + after.filter { it.id !in old && current.none { c -> c.id == it.id } }).sortedWith(order)
    }
    fun clock(milliseconds: Long): String {
        val seconds = milliseconds.coerceAtLeast(0) / 1000
        return if (seconds >= 3600) "%d:%02d:%02d".format(java.util.Locale.US, seconds / 3600, seconds / 60 % 60, seconds % 60)
            else "%d:%02d".format(java.util.Locale.US, seconds / 60, seconds % 60)
    }
}
