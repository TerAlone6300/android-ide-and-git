package com.ide.android

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.eclipse.jgit.api.Git
import java.io.File

private const val PROJECT_PREFS = "project_manager"
private const val PROJECT_PATHS_KEY = "project_paths"

@Composable
fun ProjectManager(onOpenProject: (File) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val projects = remember { mutableStateListOf<File>() }
    val internalBase = remember { File(context.filesDir, "projects") }
    val externalBase = remember(context) { context.getExternalFilesDir("projects") }
    var projectName by remember { mutableStateOf("") }
    var existingPath by remember { mutableStateOf("") }
    var useExternal by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var showFolderPicker by remember { mutableStateOf(false) }
    var browseDirectory by remember { mutableStateOf(internalBase) }
    var pickerError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(context) {
        val paths = context.getSharedPreferences(PROJECT_PREFS, Context.MODE_PRIVATE)
            .getStringSet(PROJECT_PATHS_KEY, emptySet())
            .orEmpty()
        projects.clear()
        projects.addAll(paths.map(::File).filter { it.isDirectory }.distinctBy { it.canonicalPath })
    }

    fun rememberProject(file: File) {
        val canonical = file.canonicalFile
        if (projects.none { runCatching { it.canonicalPath == canonical.path }.getOrDefault(false) }) {
            projects.add(0, canonical)
        }
        context.getSharedPreferences(PROJECT_PREFS, Context.MODE_PRIVATE)
            .edit()
            .putStringSet(PROJECT_PATHS_KEY, projects.map { it.absolutePath }.toSet())
            .apply()
    }

    fun launchProject(file: File, initializeIfNeeded: Boolean) {
        if (busy) return
        scope.launch {
            busy = true
            message = "Opening project…"
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val directory = file.canonicalFile
                    require(directory.isDirectory) { "Project folder does not exist." }
                    if (initializeIfNeeded) {
                        if (File(directory, ".git").exists()) {
                            Git.open(directory).close()
                        } else {
                            Git.init().setDirectory(directory).call().close()
                        }
                    } else {
                        Git.open(directory).close()
                    }
                    directory
                }
            }
            busy = false
            result.fold(
                onSuccess = { directory ->
                    rememberProject(directory)
                    message = "Project ready: ${directory.name}"
                    onOpenProject(directory)
                },
                onFailure = { error -> message = error.message ?: "Unable to open project" }
            )
        }
    }

    if (showFolderPicker) {
        val roots = listOfNotNull(internalBase, externalBase).distinctBy { it.absolutePath }
        val current = runCatching { browseDirectory.canonicalFile }.getOrDefault(browseDirectory)
        val folders = runCatching {
            current.listFiles()
                .orEmpty()
                .filter { it.isDirectory && it.name != ".git" }
                .sortedBy { it.name.lowercase() }
        }.getOrDefault(emptyList())

        AlertDialog(
            onDismissRequest = { showFolderPicker = false },
            title = { Text("Choose project folder") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Choose a folder from app storage.", style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        roots.forEachIndexed { index, root ->
                            TextButton(onClick = {
                                root.mkdirs()
                                browseDirectory = root
                                pickerError = null
                            }) { Text(if (index == 0) "Internal" else "External") }
                        }
                    }
                    Text(current.absolutePath, style = MaterialTheme.typography.bodySmall)
                    Column(
                        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        val root = roots.firstOrNull { candidate ->
                            runCatching { current.canonicalPath.startsWith(candidate.canonicalPath) }
                                .getOrDefault(false)
                        }
                        if (root != null && current.canonicalPath != root.canonicalPath) {
                            TextButton(onClick = {
                                current.parentFile?.let { parent ->
                                    if (parent.canonicalPath == root.canonicalPath ||
                                        parent.canonicalPath.startsWith(root.canonicalPath + File.separator)
                                    ) browseDirectory = parent
                                }
                            }) { Text("..  Parent folder") }
                        }
                        if (folders.isEmpty()) Text("No subfolders.", modifier = Modifier.padding(8.dp))
                        folders.forEach { folder ->
                            Text(
                                text = "📁  ${folder.name}",
                                modifier = Modifier.fillMaxWidth().clickable {
                                    browseDirectory = folder
                                    pickerError = null
                                }.padding(10.dp)
                            )
                        }
                    }
                    pickerError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val selected = runCatching { current.canonicalFile }.getOrNull()
                    if (selected == null || !selected.isDirectory) {
                        pickerError = "Select a valid folder."
                    } else {
                        existingPath = selected.absolutePath
                        showFolderPicker = false
                        pickerError = null
                    }
                }) { Text("Use this folder") }
            },
            dismissButton = {
                TextButton(onClick = { showFolderPicker = false }) { Text("Cancel") }
            }
        )
    }

    MaterialTheme {
        Scaffold { padding ->
            Column(
                modifier = Modifier.fillMaxSize().padding(padding).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("ANDROID IDE", style = MaterialTheme.typography.headlineMedium)
                Text("Create a Git project or continue with a saved project.")

                Card(Modifier.fillMaxWidth()) {
                    Column(
                        Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("Create project", style = MaterialTheme.typography.titleLarge)
                        OutlinedTextField(
                            value = projectName,
                            onValueChange = { projectName = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Project name") },
                            singleLine = true
                        )
                        Text("Location: ${if (useExternal && externalBase != null) "External app storage" else "Application storage"}")
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { useExternal = false }) { Text("Internal") }
                            Button(
                                onClick = {
                                    if (externalBase != null) useExternal = true
                                    else message = "External storage is unavailable on this device."
                                }
                            ) { Text("External") }
                            Button(
                                enabled = !busy,
                                onClick = {
                                    val name = projectName.trim()
                                    if (name.isBlank() || name == "." || name == ".." ||
                                        name.contains('/') || name.contains('\\')
                                    ) {
                                        message = "Enter a valid project name."
                                    } else {
                                        val base = if (useExternal) externalBase else internalBase
                                        if (base == null) {
                                            message = "External storage is unavailable on this device."
                                        } else {
                                            val target = File(base, name)
                                            if (target.exists() && !target.isDirectory) {
                                                message = "A file with that name already exists."
                                            } else {
                                                target.mkdirs()
                                                launchProject(target, initializeIfNeeded = true)
                                            }
                                        }
                                    }
                                }
                            ) { Text("Create / Initialize") }
                        }
                        Text(
                            "A Git repository is initialized when the folder does not already contain .git.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }

                Card(Modifier.fillMaxWidth()) {
                    Column(
                        Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("Add existing folder", style = MaterialTheme.typography.titleMedium)
                        OutlinedTextField(
                            value = existingPath,
                            onValueChange = { existingPath = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Folder path") },
                            placeholder = { Text("Choose a folder or enter an app-accessible path") },
                            singleLine = true
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                enabled = !busy,
                                onClick = {
                                    browseDirectory = internalBase.apply { mkdirs() }
                                    pickerError = null
                                    showFolderPicker = true
                                }
                            ) { Text("Browse folders") }
                            Button(
                                enabled = !busy,
                                onClick = {
                                    if (existingPath.isBlank()) {
                                        message = "Choose or enter an existing project folder."
                                    } else {
                                        launchProject(File(existingPath.trim()), initializeIfNeeded = true)
                                    }
                                }
                            ) { Text("Use folder / initialize Git") }
                        }
                    }
                }

                Text("Recent projects", style = MaterialTheme.typography.titleLarge)
                Column(
                    Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (projects.isEmpty()) Text("No saved projects yet.")
                    projects.forEach { project ->
                        Card(
                            Modifier.fillMaxWidth().clickable {
                                launchProject(project, initializeIfNeeded = false)
                            }
                        ) {
                            Column(
                                Modifier.fillMaxWidth().padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(project.name, style = MaterialTheme.typography.titleMedium)
                                Text(project.absolutePath, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
                if (message.isNotBlank()) Text(message, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
