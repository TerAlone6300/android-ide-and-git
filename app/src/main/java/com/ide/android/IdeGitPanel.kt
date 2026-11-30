package com.ide.android

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import java.io.File

// The main IDE now delegates Git UI to the dedicated Git panel.
@Composable
fun IdeGitPanel(workspace: File, modifier: Modifier = Modifier) = GitPanel(workspace, modifier)
