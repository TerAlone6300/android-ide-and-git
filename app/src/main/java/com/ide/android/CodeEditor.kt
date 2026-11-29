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
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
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
    val diagnostics = remember(content, path) {
        if (path.endsWith(".kt") || path.endsWith(".kts")) checkKotlinSyntax(content) else emptyList()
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
            Text(path, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(8.dp))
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
                visualTransformation = KotlinSyntaxHighlighting
            )
        }
        Text(
            text = when {
                diagnostics.isEmpty() -> "Syntax check: no basic delimiter errors${if (isDirty) " · unsaved" else " · saved"}"
                else -> "${diagnostics.size} syntax issue(s) · first: ${diagnostics.first()}"
            },
            color = if (diagnostics.isEmpty()) MaterialTheme.colorScheme.primary else Color(0xFFFF6B6B),
            style = MaterialTheme.typography.bodySmall
        )
        diagnostics.drop(1).take(3).forEach { issue ->
            Text(issue, color = Color(0xFFFF6B6B), style = MaterialTheme.typography.bodySmall)
        }
    }
}

private val KotlinSyntaxHighlighting = androidx.compose.ui.text.input.VisualTransformation { text ->
    val source = text.text
    val builder = androidx.compose.ui.text.AnnotatedString.Builder(source)
    val tokenPattern = Regex(
        "//[^\\n]*|/\\*[\\s\\S]*?\\*/|\"(?:\\\\.|[^\"\\\\])*\"|'(?:\\\\.|[^'\\\\])*'|@[A-Za-z_]\\w*|\\b(?:fun|val|var|class|object|interface|enum|data|sealed|return|if|else|when|for|while|do|try|catch|finally|throw|import|package|as|is|in|this|super|null|true|false|suspend|private|protected|public|internal|override|open|abstract|const|lateinit|companion|inline|noinline|crossinline|reified|typealias|where|by|init|constructor|break|continue)\\b|\\b\\d+(?:\\.\\d+)?\\b"
    )
    tokenPattern.findAll(source).forEach { match ->
        val token = match.value
        val color = when {
            token.startsWith("//") || token.startsWith("/*") -> Color(0xFF7F9F7F)
            token.startsWith('"') || token.startsWith('\'') -> Color(0xFFCE9178)
            token.startsWith('@') -> Color(0xFFDCDCAA)
            token.firstOrNull()?.isDigit() == true -> Color(0xFFB5CEA8)
            else -> Color(0xFF569CD6)
        }
        builder.addStyle(
            androidx.compose.ui.text.SpanStyle(color = color),
            match.range.first,
            match.range.last + 1
        )
    }
    androidx.compose.ui.text.input.TransformedText(
        builder.toAnnotatedString(),
        androidx.compose.ui.text.input.OffsetMapping.Identity
    )
}

private fun checkKotlinSyntax(source: String): List<String> {
    val stack = ArrayDeque<Pair<Char, Int>>()
    val issues = mutableListOf<String>()
    var inString = false
    var inChar = false
    var inLineComment = false
    var inBlockComment = false
    var escaped = false
    var line = 1
    var index = 0

    while (index < source.length) {
        val ch = source[index]
        val next = source.getOrNull(index + 1)
        if (ch == '\n') {
            line++
            inLineComment = false
            if (inString && !escaped) {
                issues += "Line $line: string may be missing a closing quote"
                inString = false
            }
            if (inChar && !escaped) {
                issues += "Line $line: character literal may be missing a closing quote"
                inChar = false
            }
            escaped = false
            index++
            continue
        }
        if (inLineComment) { index++; continue }
        if (inBlockComment) {
            if (ch == '*' && next == '/') { inBlockComment = false; index += 2 } else index++
            continue
        }
        if (inString || inChar) {
            if (escaped) escaped = false
            else if (ch == '\\') escaped = true
            else if ((inString && ch == '"') || (inChar && ch == '\'')) {
                inString = false
                inChar = false
            }
            index++
            continue
        }
        if (ch == '/' && next == '/') { inLineComment = true; index += 2; continue }
        if (ch == '/' && next == '*') { inBlockComment = true; index += 2; continue }
        if (ch == '"') { inString = true; index++; continue }
        if (ch == '\'') { inChar = true; index++; continue }
        if (ch == '(' || ch == '[' || ch == '{') stack.addLast(ch to line)
        if (ch == ')' || ch == ']' || ch == '}') {
            val expected = when (ch) { ')' -> '('; ']' -> '['; else -> '{' }
            if (stack.isEmpty() || stack.last().first != expected) {
                issues += "Line $line: unexpected '$ch'"
            } else stack.removeLast()
        }
        index++
    }

    if (inBlockComment) issues += "Unclosed block comment"
    if (inString) issues += "Unclosed string literal"
    if (inChar) issues += "Unclosed character literal"
    stack.forEach { (open, openLine) -> issues += "Line $openLine: '$open' is not closed" }
    return issues
}
