package com.ide.android

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp

@Composable
internal fun CodeEditor(
    path: String,
    openFiles: List<String>,
    content: String,
    isDirty: Boolean,
    onSelectFile: (String) -> Unit,
    onCloseFile: (String) -> Unit,
    onContentChange: (String) -> Unit,
    onSave: () -> Unit
) {
    val language = remember(path) { languageForFile(path) }
    val diagnostics = remember(content, language) {
        if (language in setOf("Kotlin", "Java", "JavaScript", "TypeScript", "Python", "C/C++", "C#", "Go", "Rust", "Swift", "JSON", "CSS", "HTML/XML")) {
            checkBasicSyntax(content, language)
        } else emptyList()
    }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            openFiles.forEach { tab ->
                TextButton(onClick = { onSelectFile(tab) }) {
                    Text(
                        text = (if (tab == path) "● " else "") + tab.substringAfterLast('/') +
                            (if (tab == path && isDirty) " *" else ""),
                        color = if (tab == path) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                    )
                }
                TextButton(onClick = { onCloseFile(tab) }) { Text("×") }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Column {
                Text(path, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(8.dp))
                Text(language, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 8.dp))
            }
            Button(onClick = onSave, enabled = isDirty) { Text("Save") }
        }
        Surface(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            color = Color(0xFF101318)
        ) {
            BasicTextField(
                value = content,
                onValueChange = onContentChange,
                modifier = Modifier.fillMaxSize().padding(12.dp).verticalScroll(rememberScrollState()),
                textStyle = MaterialTheme.typography.bodyMedium.copy(
                    color = Color(0xFFE2E2E9), fontFamily = FontFamily.Monospace
                ),
                visualTransformation = remember(language) { syntaxHighlighting(language) }
            )
        }
        Text(
            text = when {
                diagnostics.isEmpty() -> "$language · basic syntax check passed${if (isDirty) " · unsaved" else " · saved"}"
                else -> "$language · ${diagnostics.size} syntax issue(s) · first: ${diagnostics.first()}"
            },
            color = if (diagnostics.isEmpty()) MaterialTheme.colorScheme.primary else Color(0xFFFF6B6B),
            style = MaterialTheme.typography.bodySmall
        )
        diagnostics.drop(1).take(3).forEach { issue ->
            Text(issue, color = Color(0xFFFF6B6B), style = MaterialTheme.typography.bodySmall)
        }
    }
}

private fun languageForFile(path: String): String {
    val name = path.substringAfterLast('/').lowercase()
    return when {
        name.endsWith(".kt") || name.endsWith(".kts") -> "Kotlin"
        name.endsWith(".java") -> "Java"
        name.endsWith(".py") || name.endsWith(".pyw") -> "Python"
        name.endsWith(".js") || name.endsWith(".jsx") || name.endsWith(".mjs") || name.endsWith(".cjs") -> "JavaScript"
        name.endsWith(".ts") || name.endsWith(".tsx") -> "TypeScript"
        name.endsWith(".html") || name.endsWith(".htm") || name.endsWith(".xml") || name.endsWith(".svg") -> "HTML/XML"
        name.endsWith(".css") || name.endsWith(".scss") || name.endsWith(".sass") || name.endsWith(".less") -> "CSS"
        name.endsWith(".json") -> "JSON"
        name.endsWith(".c") || name.endsWith(".h") || name.endsWith(".cpp") || name.endsWith(".cc") || name.endsWith(".hpp") -> "C/C++"
        name.endsWith(".cs") -> "C#"
        name.endsWith(".go") -> "Go"
        name.endsWith(".rs") -> "Rust"
        name.endsWith(".swift") -> "Swift"
        name.endsWith(".sh") || name.endsWith(".bash") -> "Shell"
        name.endsWith(".sql") -> "SQL"
        name.endsWith(".yaml") || name.endsWith(".yml") -> "YAML"
        name.endsWith(".md") || name.endsWith(".markdown") -> "Markdown"
        name.endsWith(".gradle") || name.endsWith(".properties") || name.endsWith(".toml") || name.endsWith(".ini") -> "Config"
        else -> "Plain text"
    }
}

private fun syntaxHighlighting(language: String): VisualTransformation = VisualTransformation { text ->
    val source = text.text
    val builder = AnnotatedString.Builder(source)
    val commentPattern = when (language) {
        "Python", "Shell", "YAML", "Config", "Ruby", "Perl" -> Regex("#[^\\n]*|'''[\\s\\S]*?'''|\"\"\"[\\s\\S]*?\"\"\"")
        "HTML/XML" -> Regex("<!--[\\s\\S]*?-->")
        "SQL" -> Regex("--[^\\n]*|/\\*[\\s\\S]*?\\*/")
        "CSS" -> Regex("/\\*[\\s\\S]*?\\*/")
        else -> Regex("//[^\\n]*|/\\*[\\s\\S]*?\\*/")
    }
    val stringsPattern = Regex("\"(?:\\\\.|[^\"\\\\])*\"|'(?:\\\\.|[^'\\\\])*'|`(?:\\\\.|[^`\\\\])*`")
    val keywordSet = when (language) {
        "Kotlin" -> "as break class continue do else false for fun if in interface is null object package return super this throw true try typealias typeof val var when while suspend override private public protected internal open abstract data enum sealed companion import lateinit const inline operator infix tailrec vararg"
        "Java" -> "abstract assert boolean break byte case catch char class const continue default do double else enum extends final finally float for goto if implements import instanceof int interface long native new package private protected public return short static strictfp super switch synchronized this throw throws transient try void volatile while true false null"
        "JavaScript", "TypeScript" -> "async await break case catch class const continue debugger default delete do else export extends false finally for from function get if import in instanceof let new null of return set static super switch this throw true try typeof undefined var void while with yield interface type enum implements private protected public readonly declare namespace"
        "Python" -> "and as assert async await break class continue def del elif else except False finally for from global if import in is lambda None nonlocal not or pass raise return True try while with yield self"
        "C/C++" -> "alignas auto bool break case catch char class const constexpr continue default delete do double else enum extern false float for friend if inline int long namespace new nullptr operator private protected public return short signed sizeof static struct switch template this throw true try typedef typename union unsigned using virtual void volatile while"
        "C#" -> "abstract as async await bool break byte case catch char class const continue decimal default delegate do double else enum event false finally fixed float for foreach goto if in int interface internal is lock long namespace new null object out override params private protected public readonly ref return sbyte sealed short static string struct switch this throw true try uint ulong unsafe ushort using virtual void while"
        "Go" -> "break case chan const continue default defer else fallthrough for func go goto if import interface map package range return select struct switch type var true false nil"
        "Rust" -> "as async await break const continue crate else enum extern false fn for if impl in let loop match mod move mut pub ref return self Self static struct super trait true type unsafe use where while"
        "Swift" -> "as associatedtype break case class continue default defer do else enum extension fallthrough false for func guard if import in init inout internal let nil open operator private protocol public repeat return self Self static struct subscript super switch throw throws true try typealias var where while"
        "SQL" -> "add all alter and as asc begin between by case cast check column commit constraint create cross current_date current_timestamp database default delete desc distinct drop else end except exists foreign from full group having in index inner insert into is join key left like limit not null offset on or order outer primary references right rollback row select set table then transaction true union unique update values view when where"
        "HTML/XML" -> "doctype html head body title meta link script style div span p a img button input form label main section article header footer nav ul ol li table tr td th svg path xmlns class id href src type name value"
        "CSS" -> "important inherit initial unset auto none block flex grid absolute relative fixed sticky display position color background margin padding border width height font font-size font-weight content transform transition hover focus root media keyframes"
        "Shell" -> "if then else elif fi for while do done case esac function in local export readonly return exit echo printf cd pwd"
        "JSON" -> "true false null"
        "YAML" -> "true false null yes no on off"
        else -> ""
    }.split(' ').filter(String::isNotBlank).toSet()

    val covered = BooleanArray(source.length)
    commentPattern.findAll(source).forEach { match ->
        builder.addStyle(SpanStyle(color = Color(0xFF7F9F7F)), match.range.first, match.range.last + 1)
        for (i in match.range) covered[i] = true
    }
    stringsPattern.findAll(source).forEach { match ->
        if (match.range.none { covered[it] }) {
            builder.addStyle(SpanStyle(color = Color(0xFFCE9178)), match.range.first, match.range.last + 1)
            for (i in match.range) covered[i] = true
        }
    }

    val keywordPattern = Regex("\\b[A-Za-z_$][A-Za-z0-9_$]*\\b|\\b\\d+(?:\\.\\d+)?\\b|@[A-Za-z_][A-Za-z0-9_]*")
    keywordPattern.findAll(source).forEach { match ->
        if (match.range.any { covered[it] }) return@forEach
        val token = match.value
        val color = when {
            token.startsWith('@') -> Color(0xFFDCDCAA)
            token.firstOrNull()?.isDigit() == true -> Color(0xFFB5CEA8)
            token in keywordSet -> Color(0xFF569CD6)
            else -> null
        }
        if (color != null) builder.addStyle(SpanStyle(color = color), match.range.first, match.range.last + 1)
    }

    if (language == "HTML/XML") {
        Regex("</?[A-Za-z][A-Za-z0-9:-]*|/?>|[A-Za-z_:][-A-Za-z0-9_:.]*(?=\\s*=)").findAll(source).forEach { match ->
            if (match.range.none { covered[it] }) builder.addStyle(SpanStyle(color = Color(0xFF4EC9B0)), match.range.first, match.range.last + 1)
        }
        Regex("\\b[A-Za-z_:][-A-Za-z0-9_:.]*(?=\\s*=)").findAll(source).forEach { match ->
            builder.addStyle(SpanStyle(color = Color(0xFF9CDCFE)), match.range.first, match.range.last + 1)
        }
    }
    TransformedText(builder.toAnnotatedString(), OffsetMapping.Identity)
}

private fun checkBasicSyntax(source: String, language: String): List<String> {
    val issues = mutableListOf<String>()
    val stack = ArrayDeque<Pair<Char, Int>>()
    var line = 1
    var index = 0
    var quote: Char? = null
    var escaped = false
    var lineComment = false
    var blockComment = false
    val hashComments = language in setOf("Python", "Shell", "YAML", "Config")
    val html = language == "HTML/XML"

    while (index < source.length) {
        val ch = source[index]
        val next = source.getOrNull(index + 1)
        if (ch == '\n') { line++; lineComment = false; escaped = false; index++; continue }
        if (lineComment) { index++; continue }
        if (blockComment) {
            if (ch == '*' && next == '/') { blockComment = false; index += 2 } else index++
            continue
        }
        if (quote != null) {
            if (escaped) escaped = false
            else if (ch == '\\') escaped = true
            else if (ch == quote) quote = null
            index++
            continue
        }
        if (!hashComments && ch == '/' && next == '/') { lineComment = true; index += 2; continue }
        if (!hashComments && ch == '/' && next == '*') { blockComment = true; index += 2; continue }
        if (hashComments && ch == '#') { lineComment = true; index++; continue }
        if (ch == '"' || ch == '\'') { quote = ch; index++; continue }
        if (html && ch == '<' && source.startsWith("<!--", index)) { blockComment = true; index += 4; continue }
        if (!html && ch in "([{\u007b") stack.addLast(ch to line)
        if (!html && ch in ")]}") {
            val expected = when (ch) { ')' -> '('; ']' -> '['; else -> '{' }
            if (stack.isEmpty() || stack.last().first != expected) issues += "Line $line: unexpected '$ch'"
            else stack.removeLast()
        }
        index++
    }
    if (quote != null) issues += "Unclosed string literal"
    if (blockComment) issues += "Unclosed block comment"
    stack.forEach { (open, openLine) -> issues += "Line $openLine: '$open' is not closed" }
    return issues
}
