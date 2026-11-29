package com.ide.android

import android.annotation.SuppressLint
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.viewinterop.AndroidView

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun MarkdownPreview(markdown: String, modifier: Modifier = Modifier) {
    val background = MaterialTheme.colorScheme.surface.toArgb()
    val foreground = MaterialTheme.colorScheme.onSurface.toArgb()
    val accent = MaterialTheme.colorScheme.primary.toArgb()
    val html = markdownDocument(markdown, background, foreground, accent)

    AndroidView(
        modifier = modifier.fillMaxSize(),
        factory = { context ->
            WebView(context).apply {
                settings.javaScriptEnabled = false
                settings.domStorageEnabled = false
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                webViewClient = WebViewClient()
                setBackgroundColor(background)
            }
        },
        update = { webView ->
            webView.setBackgroundColor(background)
            webView.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
        }
    )
}

private fun markdownDocument(markdown: String, background: Int, foreground: Int, accent: Int): String {
    val body = StringBuilder()
    val lines = markdown.replace("\r\n", "\n").replace('\r', '\n').lines()
    var index = 0

    while (index < lines.size) {
        val line = lines[index]
        when {
            line.isBlank() -> index++
            line.trimStart().startsWith("```") -> {
                val code = mutableListOf<String>()
                index++
                while (index < lines.size && !lines[index].trimStart().startsWith("```")) {
                    code += lines[index]
                    index++
                }
                if (index < lines.size) index++
                body.append("<pre><code>").append(escapeHtml(code.joinToString("\n"))).append("</code></pre>")
            }
            line.trimStart().startsWith("#") -> {
                val heading = line.trimStart().takeWhile { it == '#' }.length.coerceIn(1, 6)
                val text = line.trimStart().dropWhile { it == '#' }.trim()
                body.append("<h$heading>").append(inlineMarkdown(text)).append("</h$heading>")
                index++
            }
            line.trimStart().startsWith(">") -> {
                val quote = mutableListOf<String>()
                while (index < lines.size && lines[index].trimStart().startsWith(">")) {
                    quote += lines[index].trimStart().removePrefix(">").trimStart()
                    index++
                }
                body.append("<blockquote>").append(inlineMarkdown(quote.joinToString(" "))).append("</blockquote>")
            }
            line.trimStart().matches(Regex("[-*+]\\s+.*")) -> {
                body.append("<ul>")
                while (index < lines.size && lines[index].trimStart().matches(Regex("[-*+]\\s+.*"))) {
                    val item = lines[index].trimStart().replaceFirst(Regex("^[-*+]\\s+"), "")
                    body.append("<li>").append(inlineMarkdown(item)).append("</li>")
                    index++
                }
                body.append("</ul>")
            }
            line.trimStart().matches(Regex("\\d+[.)]\\s+.*")) -> {
                body.append("<ol>")
                while (index < lines.size && lines[index].trimStart().matches(Regex("\\d+[.)]\\s+.*"))) {
                    val item = lines[index].trimStart().replaceFirst(Regex("^\\d+[.)]\\s+"), "")
                    body.append("<li>").append(inlineMarkdown(item)).append("</li>")
                    index++
                }
                body.append("</ol>")
            }
            line.trim() == "---" || line.trim() == "***" -> {
                body.append("<hr>")
                index++
            }
            else -> {
                val paragraph = mutableListOf(line.trim())
                index++
                while (index < lines.size && lines[index].isNotBlank() &&
                    !lines[index].trimStart().startsWith("#") &&
                    !lines[index].trimStart().startsWith("```") &&
                    !lines[index].trimStart().startsWith(">") &&
                    !lines[index].trimStart().matches(Regex("[-*+]\\s+.*")) &&
                    !lines[index].trimStart().matches(Regex("\\d+[.)]\\s+.*"))) {
                    paragraph += lines[index].trim()
                    index++
                }
                body.append("<p>").append(inlineMarkdown(paragraph.joinToString(" "))).append("</p>")
            }
        }
    }

    val bg = colorCss(background)
    val fg = colorCss(foreground)
    val link = colorCss(accent)
    return """<!doctype html><html><head><meta name="viewport" content="width=device-width, initial-scale=1">
<style>
:root { color-scheme: dark; }
body { background: $bg; color: $fg; font: 16px sans-serif; line-height: 1.55; padding: 12px; overflow-wrap: anywhere; }
h1,h2,h3,h4,h5,h6 { line-height: 1.25; margin: 1em 0 .5em; }
a { color: $link; } code { font-family: monospace; background: rgba(127,127,127,.2); padding: 2px 4px; border-radius: 4px; }
pre { overflow-x: auto; padding: 12px; border-radius: 8px; background: rgba(127,127,127,.16); }
pre code { padding: 0; background: transparent; } blockquote { margin-left: 0; padding-left: 12px; border-left: 3px solid $link; opacity: .85; }
img { max-width: 100%; } table { border-collapse: collapse; } td,th { border: 1px solid rgba(127,127,127,.5); padding: 6px; }
</style></head><body>$body</body></html>"""
}

private fun inlineMarkdown(text: String): String {
    val tokenPattern = Regex("\\*\\*[^*]+\\*\\*|`[^`]+`|\\*[^*]+\\*|\\[[^]]+\\]\\([^)]*\\)")
    return buildString {
        var cursor = 0
        tokenPattern.findAll(text).forEach { match ->
            append(escapeHtml(text.substring(cursor, match.range.first)))
            val token = match.value
            when {
                token.startsWith("**") -> append("<strong>").append(escapeHtml(token.substring(2, token.length - 2))).append("</strong>")
                token.startsWith('`') -> append("<code>").append(escapeHtml(token.substring(1, token.length - 1))).append("</code>")
                token.startsWith('*') -> append("<em>").append(escapeHtml(token.substring(1, token.length - 1))).append("</em>")
                token.startsWith('[') -> {
                    val label = token.substringAfter('[').substringBefore(']')
                    val rawUrl = token.substringAfter("](").dropLast(1)
                    val safeUrl = rawUrl.takeIf { it.startsWith("https://") || it.startsWith("http://") || it.startsWith("mailto:") }
                    if (safeUrl == null) append(escapeHtml(label))
                    else append("<a href=\"").append(escapeHtml(safeUrl)).append("\">").append(escapeHtml(label)).append("</a>")
                }
            }
            cursor = match.range.last + 1
        }
        append(escapeHtml(text.substring(cursor)))
    }
}

private fun escapeHtml(value: String): String = value
    .replace("&", "&amp;")
    .replace("<", "&lt;")
    .replace(">", "&gt;")
    .replace("\"", "&quot;")
    .replace("'", "&#39;")

private fun colorCss(color: Int): String = "#%06X".format(color and 0xFFFFFF)
