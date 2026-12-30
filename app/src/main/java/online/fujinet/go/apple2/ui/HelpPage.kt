package online.fujinet.go.apple2.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp

/*
 * The Help: assets/help.md, the Markdown that GitHub shows too. A "# " heading
 * is a topic, "## " a section of one; the rest is paragraphs, "- " and "1. "
 * lists and pipe tables.
 */
data class HelpBlock(val kind: Kind, val text: String) {
    enum class Kind { H1, H2, PARA, BULLET, NUMBER, TABLE }
}
data class HelpTopic(val title: String, val blocks: List<HelpBlock>) {
    val slug get() = slugOf(title)
}

fun slugOf(heading: String) = heading.lowercase().filter { it.isLetterOrDigit() || it == ' ' || it == '-' }.replace(' ', '-')

fun parseHelp(source: String): List<HelpTopic> {
    val topics = ArrayList<HelpTopic>()
    var blocks = ArrayList<HelpBlock>()
    var kind: HelpBlock.Kind? = null
    val text = StringBuilder()
    fun flush() { kind?.let { blocks += HelpBlock(it, text.toString().trim()) }; kind = null; text.clear() }
    fun start(k: HelpBlock.Kind, s: String) { flush(); kind = k; text.append(s) }
    for (line in source.lines()) when {
        line.startsWith("# ") -> { flush(); blocks = ArrayList(); topics += HelpTopic(line.drop(2).trim(), blocks) }
        line.startsWith("## ") -> { start(HelpBlock.Kind.H2, line.drop(3)); flush() }
        line.isBlank() -> flush()
        line.startsWith("- ") -> start(HelpBlock.Kind.BULLET, line.drop(2))
        Regex("""^\d+\. .*""").matches(line) -> start(HelpBlock.Kind.NUMBER, line)
        line.startsWith("|") -> if (!line.startsWith("|---")) { start(HelpBlock.Kind.TABLE, line.trim('|', ' ')); flush() }
        kind == null -> start(HelpBlock.Kind.PARA, line)
        else -> text.append(' ').append(line.trim())
    }
    flush()
    return topics
}

/** Sections that hold every word typed: topic index, block index, its text. */
fun searchHelp(topics: List<HelpTopic>, query: String): List<Triple<Int, Int, String>> {
    val words = query.lowercase().split(' ').filter { it.isNotBlank() }
    if (words.isEmpty()) return emptyList()
    val found = ArrayList<Triple<Int, Int, String>>()
    topics.forEachIndexed { t, topic ->
        var from = 0
        while (from <= topic.blocks.lastIndex.coerceAtLeast(0)) {
            val to = (from + 1..topic.blocks.lastIndex).firstOrNull { topic.blocks[it].kind == HelpBlock.Kind.H2 } ?: topic.blocks.size
            val heading = topic.blocks.getOrNull(from)?.takeIf { it.kind == HelpBlock.Kind.H2 }?.text
            val all = (topic.title + " " + topic.blocks.subList(from, to).joinToString(" ") { it.text }).lowercase()
            if (words.all { it in all }) found += Triple(t, from, if (heading == null) topic.title else "${topic.title}: $heading")
            from = to
        }
    }
    return found
}

private val INLINE = Regex("""\*\*(.+?)\*\*|`(.+?)`|<kbd>(.+?)</kbd>|\[(.+?)]\((.+?)\)|\*(.+?)\*""")

fun inline(s: String, onLink: (String) -> Unit): AnnotatedString = buildAnnotatedString {
    var at = 0
    for (m in INLINE.findAll(s)) {
        append(s.substring(at, m.range.first))
        at = m.range.last + 1
        val (bold, code, kbd, link, url, italic) = m.destructured
        when {
            bold.isNotEmpty() -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(inline(bold, onLink)) }
            code.isNotEmpty() -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) { append(code) }
            kbd.isNotEmpty() -> withStyle(SpanStyle(fontWeight = FontWeight.Bold, background = Color(0xFF3A342E))) { append(" $kbd ") }
            link.isNotEmpty() -> withLink(LinkAnnotation.Clickable(url, TextLinkStyles(SpanStyle(color = Accent))) { onLink(url) }) { append(link) }
            else -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(italic) }
        }
    }
    append(s.substring(at))
}

private fun Context.helpText() = assets.open("help.md").bufferedReader().use { it.readText() }

@Composable
fun HelpPage(ui: Ui) = Page(ui, "Help", wide = true, scroll = false) {
    val context = LocalContext.current
    val topics = remember { parseHelp(context.helpText()) }
    var query by remember { mutableStateOf("") }
    var topic by remember { mutableStateOf<Int?>(null) }
    var jump by remember { mutableStateOf(0) }

    fun go(slug: String): Boolean {
        topics.forEachIndexed { t, one ->
            if (one.slug == slug) { topic = t; jump = 0; return true }
            val b = one.blocks.indexOfFirst { it.kind == HelpBlock.Kind.H2 && slugOf(it.text) == slug }
            if (b >= 0) { topic = t; jump = b; return true }
        }
        return false
    }
    LaunchedEffect(ui.helpTopic) { if (ui.helpTopic.isNotEmpty()) go(ui.helpTopic) }
    val open: (String) -> Unit = { url ->
        if (url.startsWith("#")) go(url.drop(1))
        else runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    }

    val t = topic
    if (t == null) {
        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(8.dp), singleLine = true, label = { Text("Search the Help") })
        val found = searchHelp(topics, query)
        LazyColumn(Modifier.fillMaxSize()) {
            if (query.isBlank()) itemsIndexed(topics) { i, one -> Item(one.title, first = i == 0) { topic = i; jump = 0 } }
            else if (found.isEmpty()) item { Text("Nothing has all of those words.", Modifier.padding(14.dp), color = Dim) }
            else itemsIndexed(found) { _, (i, block, title) -> Item(title) { topic = i; jump = block } }
        }
        return@Page
    }
    val list = rememberLazyListState()
    LaunchedEffect(t, jump) { list.scrollToItem(if (jump == 0) 0 else jump + 1) }
    Item("‹ All topics", first = true) { topic = null; ui.helpTopic = "" }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 14.dp), list) {
        item { Text(topics[t].title, Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.headlineSmall, color = Accent) }
        itemsIndexed(topics[t].blocks) { _, b -> Block(b, open) }
    }
}

@Composable
private fun Block(b: HelpBlock, open: (String) -> Unit) {
    val text = remember(b) { inline(b.text, open) }
    when (b.kind) {
        HelpBlock.Kind.H1, HelpBlock.Kind.H2 -> Text(text, Modifier.padding(top = 16.dp, bottom = 4.dp), style = MaterialTheme.typography.titleMedium, color = Accent)
        HelpBlock.Kind.PARA -> Text(text, Modifier.padding(vertical = 5.dp))
        HelpBlock.Kind.BULLET -> Row(Modifier.padding(vertical = 3.dp)) { Text("•", Modifier.width(18.dp)); Text(text) }
        HelpBlock.Kind.NUMBER -> Row(Modifier.padding(vertical = 3.dp)) {
            Text(b.text.substringBefore(' '), Modifier.width(24.dp))
            Text(inline(b.text.substringAfter(' '), open))
        }
        HelpBlock.Kind.TABLE -> Row(Modifier.fillMaxWidth().padding(vertical = 1.dp).background(Color(0xFF211D1A), RoundedCornerShape(4.dp)).padding(8.dp)) {
            for (cell in b.text.split('|')) Text(inline(cell.trim(), open), Modifier.weight(1f).padding(end = 6.dp))
        }
    }
}
