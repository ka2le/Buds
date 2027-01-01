package dev.kalle.podcasts

import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

private class FeedWebpage : IllegalArgumentException(uiText(WEBPAGE_EN, WEBPAGE_SV))
internal const val WEBPAGE_EN = "This is a webpage. Paste the podcast’s RSS or Atom link."
internal const val WEBPAGE_SV = "Det här är en webbsida. Klistra in poddens RSS- eller Atom-länk."

object FeedParser {
    // Detect ordinary HTML before XML parsing (web pages often aren't well-formed XML).
    private val pageStart = Regex("""(?i)^<(?:!DOCTYPE\s+html|html)(?:\s|/?>)""")
    private fun Element.children(name: String): List<Element> = (0 until childNodes.length).mapNotNull { childNodes.item(it) as? Element }.filter { (it.localName ?: it.tagName.substringAfter(':')).equals(name, true) }
    private fun Element.first(vararg names: String): Element? = names.firstNotNullOfOrNull { children(it).firstOrNull() }
    private fun Element.text(vararg names: String) = first(*names)?.textContent?.trim().orEmpty()
    private fun resolve(base: String, value: String?): String? = value?.trim()?.takeIf { it.isNotBlank() }?.let { runCatching { URI(base).resolve(it).toString() }.getOrNull() }?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
    private fun artwork(el: Element, base: String): String? {
        val image = el.children("image").firstOrNull { it.hasAttribute("href") }?.getAttribute("href") ?: el.first("image")?.text("url") ?: el.text("logo", "icon")
        return resolve(base, image)
    }
    fun parse(bytes: ByteArray, baseUrl: String): ParsedFeed {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        }
        val source = bytes.toString(Charsets.UTF_8).replace("\u0000", "")
        if (pageStart.containsMatchIn(source.trimStart { it.isWhitespace() || it == '\uFEFF' })) throw FeedWebpage()
        require(!source.contains("<!DOCTYPE", true)) { uiText("Feeds with a document type are not supported.", "Flöden med dokumenttypsdeklaration stöds inte.") }
        val builder = factory.newDocumentBuilder().apply { setEntityResolver { _, _ -> org.xml.sax.InputSource(java.io.StringReader("")) } }
        val document = builder.parse(ByteArrayInputStream(bytes))
        require(document.doctype == null) { uiText("Feeds with a document type are not supported.", "Flöden med dokumenttypsdeklaration stöds inte.") }
        val root = document.documentElement
        if ((root.localName ?: root.tagName).equals("html", true)) throw FeedWebpage()
        val atom = (root.localName ?: root.tagName).equals("feed", true)
        val channel = if (atom) root else root.first("channel")
        require(channel != null && (atom || root.tagName.equals("rss", true))) { uiText("This URL is not an RSS or Atom feed.", "Adressen leder inte till ett RSS- eller Atomflöde.") }
        val title = cleanText(channel.text("title")).ifBlank { uiText("Untitled podcast", "Podd utan titel") }
        val entries = channel.children(if (atom) "entry" else "item")
        val episodes = entries.mapNotNull { entry ->
            val enclosure = if (atom) entry.children("link").firstOrNull { it.getAttribute("rel") == "enclosure" && (it.getAttribute("type").startsWith("audio/") || it.getAttribute("type").isBlank() || it.getAttribute("type") == "application/octet-stream") } else entry.children("enclosure").firstOrNull { it.getAttribute("type").startsWith("audio/") || it.getAttribute("type").isBlank() || it.getAttribute("type") == "application/octet-stream" }
            val audio = resolve(baseUrl, enclosure?.getAttribute(if (atom) "href" else "url")) ?: return@mapNotNull null
            val episodeTitle = cleanText(entry.text("title")).ifBlank { uiText("Untitled episode", "Avsnitt utan titel") }
            val published = parseDate(entry.text("pubDate", "published", "updated", "date"))
            val identity = entry.text("guid", "id").ifBlank { audio }
            ParsedEpisode(identity, episodeTitle, cleanText(entry.text("encoded", "description", "content", "summary")), audio, artwork(entry, baseUrl), published, parseDuration(entry.text("duration")), entry.text("episode").toIntOrNull()?.takeIf { it >= 0 }, entry.text("season").toIntOrNull()?.takeIf { it >= 0 })
        }
        return ParsedFeed(title, cleanText(channel.text("description", "subtitle")), artwork(channel, baseUrl), episodes)
    }
    fun parseDuration(value: String): Long? {
        val fields = value.trim().split(':')
        if (fields.size !in 1..3) return null
        val seconds = fields.map { it.toDoubleOrNull() ?: return null }.fold(0.0) { acc, n -> acc * 60 + n }
        return (seconds * 1000).toLong().takeIf { it > 0 }
    }
    fun parseDate(value: String): Long {
        if (value.isBlank()) return 0
        runCatching { return Instant.parse(value).toEpochMilli() }
        runCatching { return ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() }
        for (pattern in listOf("EEE, dd MMM yyyy HH:mm:ss Z", "dd MMM yyyy HH:mm:ss Z", "yyyy-MM-dd'T'HH:mm:ssZ", "yyyy-MM-dd")) {
            runCatching { SimpleDateFormat(pattern, Locale.US).parse(value)?.let { return it.time } }
        }
        return 0
    }
    fun cleanText(raw: String): String {
        val stripped = raw.replace(Regex("(?is)<(script|style)[^>]*>.*?</\\1>"), " ").replace(Regex("(?i)<br\\s*/?>|</p>|</div>"), "\n").replace(Regex("<[^>]+>"), "")
        return stripped.replace(Regex("&#(x[0-9a-fA-F]+|[0-9]+);")) { match -> runCatching { val code = match.groupValues[1]; String(Character.toChars(if (code.startsWith("x")) code.substring(1).toInt(16) else code.toInt())) }.getOrDefault(" ") }.replace("&nbsp;", " ").replace("&quot;", "\"").replace("&apos;", "'").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&").replace(Regex("[ \\t]+"), " ").replace(Regex("\\n\\s*\\n+"), "\n\n").trim()
    }
}

object FeedNetwork {
    const val MAX_FEED_BYTES = 8 * 1024 * 1024
    const val MAX_REDIRECTS = 20
    fun validatedUrl(raw: String): String {
        val uri = runCatching { URI(raw.trim()) }.getOrElse { throw IllegalArgumentException(uiText("Enter a complete http or https RSS URL.", "Ange en fullständig RSS-adress med http eller https.")) }
        require((uri.scheme.equals("https", true) || uri.scheme.equals("http", true)) && !uri.host.isNullOrBlank()) { uiText("Enter a complete http or https RSS URL.", "Ange en fullständig RSS-adress med http eller https.") }
        return uri.normalize().toString().substringBefore('#')
    }
    fun connection(url: String): HttpURLConnection {
        var current = validatedUrl(url)
        val visited = mutableSetOf<String>()
        repeat(MAX_REDIRECTS + 1) { redirect ->
            require(visited.add(current)) { uiText("The server returned a redirect loop.", "Servern omdirigerade i en slinga.") }
            val connection = (URL(current).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15000; readTimeout = 20000; instanceFollowRedirects = false
                setRequestProperty("User-Agent", "Buds/1.0.0 (Android RSS reader)")
            }
            val status = try { connection.responseCode } catch (e: Exception) { connection.disconnect(); throw e }
            if (status !in listOf(301, 302, 303, 307, 308)) return connection
            val location = connection.getHeaderField("Location")
            connection.disconnect()
            require(!location.isNullOrBlank()) { uiText("The server redirected without a destination URL.", "Servern omdirigerade utan att ange en ny adress.") }
            require(redirect < MAX_REDIRECTS) { (if (AppLanguage.swedish) "För många omdirigeringar (fler än $MAX_REDIRECTS)." else "Too many redirects (more than $MAX_REDIRECTS).") }
            current = validatedUrl(URI(current).resolve(location).toString())
        }
        error(uiText("Too many redirects.", "För många omdirigeringar."))
    }
    fun fetch(url: String): ParsedFeed {
        val connection = connection(url)
        try {
            require(connection.responseCode in 200..299) { (if (AppLanguage.swedish) "Flödets server svarade med HTTP ${connection.responseCode}." else "Feed server returned HTTP ${connection.responseCode}.") }
            require(connection.contentLengthLong <= MAX_FEED_BYTES) { uiText("This feed is larger than 8 MB.", "Flödet är större än 8 MB.") }
            val bytes = connection.inputStream.use { stream ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(16 * 1024)
                while (true) { val count = stream.read(buffer); if (count < 0) break; require(output.size() + count <= MAX_FEED_BYTES) { uiText("This feed is larger than 8 MB.", "Flödet är större än 8 MB.") }; output.write(buffer, 0, count) }
                output.toByteArray()
            }
            return try {
                FeedParser.parse(bytes, connection.url.toString())
            } catch (e: FeedWebpage) {
                throw e
            } catch (e: Exception) {
                throw IllegalArgumentException((if (AppLanguage.swedish) "Det gick inte att läsa RSS- eller Atomflödet. ${e.message?.take(120).orEmpty()}" else "Could not read this RSS or Atom feed. ${e.message?.take(120).orEmpty()}"), e)
            }
        } finally { connection.disconnect() }
    }
}
