package com.ide.android

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.weight
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

private enum class MarkdownEditorMode(val label: String) {
    SPLIT("Chia đôi"), PREVIEW("Preview"), CODE("Viết code")
}

@Composable
internal fun MarkdownEditorLayout(
    path: String,
    openFiles: List<String>,
    content: String,
    isDirty: Boolean,
    onSelectFile: (String) -> Unit,
    onCloseFile: (String) -> Unit,
    onContentChange: (String) -> Unit,
    onSave: () -> Unit
) {
    val isMarkdown = path.endsWith(".md", ignoreCase = true) || path.endsWith(".markdown", ignoreCase = true)
    var mode by remember(path) { mutableStateOf(MarkdownEditorMode.SPLIT) }

    if (!isMarkdown) {
        CodeEditor(path, openFiles, content, isDirty, onSelectFile, onCloseFile, onContentChange, onSave)
        return
    }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            MarkdownEditorMode.entries.forEach { option ->
                OutlinedButton(
                    onClick = { mode = option },
                    enabled = mode != option
                ) {
                    Text(option.label)
                }
            }
        }

        when (mode) {
            MarkdownEditorMode.CODE -> CodeEditor(
                path, openFiles, content, isDirty,
                onSelectFile, onCloseFile, onContentChange, onSave
            )

            MarkdownEditorMode.PREVIEW -> MarkdownPreview(
                markdown = content,
                modifier = Modifier.weight(1f).fillMaxWidth()
            )

            MarkdownEditorMode.SPLIT -> Column(
                Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    CodeEditor(
                        path, openFiles, content, isDirty,
                        onSelectFile, onCloseFile, onContentChange, onSave
                    )
                }
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    MarkdownPreview(markdown = content, modifier = Modifier.fillMaxSize())
                }
            }
        }
    }
}
