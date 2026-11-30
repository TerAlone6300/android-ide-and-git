package com.ide.android

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.eclipse.jgit.api.Git
import org.eclipse.jgit.api.ListBranchCommand
import org.eclipse.jgit.lib.Constants
import org.eclipse.jgit.transport.RefSpec
import org.eclipse.jgit.transport.UsernamePasswordCredentialsProvider
import java.io.File

private enum class Screen(val title: String) {
    Editor("Editor"), Files("Files"), Git("Git"), Terminal("Terminal"), Status("Status")
}

private data class GitFileEntry(val path: String, val state: String, val needsAttention: Boolean)
private data class BranchInfo(val name: String, val remote: Boolean)

@Composable
fun AndroidIdeApp(workspace: File, onExitProject: () -> Unit) {
    val scope = rememberCoroutineScope()
    var screen by remember { mutableStateOf(Screen.Editor) }
    var selectedPath by remember { mutableStateOf("Main.kt") }
    val openFiles = remember { mutableStateListOf("Main.kt") }
    val buffers = remember { mutableStateMapOf<String, String>() }
    val savedBuffers = remember { mutableStateMapOf<String, String>() }
    var repositoryUrl by remember { mutableStateOf("") }
    var destination by remember { mutableStateOf("project") }
    var token by remember { mutableStateOf("") }
    var commitMessage by remember { mutableStateOf("") }
    var command by remember { mutableStateOf("") }
    var terminalOutput by remember { mutableStateOf("Safe workspace console. Type help for commands.\n") }
    var status by remember { mutableStateOf("Workspace: ${workspace.name}") }
    var refresh by remember { mutableIntStateOf(0) }
    var currentDirectory by remember { mutableStateOf("") }
    var newFileName by remember { mutableStateOf("") }
    var menuExpanded by remember { mutableStateOf(false) }
    var fileActionsPath by remember { mutableStateOf<String?>(null) }
    var gitEntries by remember { mutableStateOf<List<GitFileEntry>>(emptyList()) }
    var gitStatusError by remember { mutableStateOf<String?>(null) }
    var untrackedPaths by remember { mutableStateOf<Set<String>>(emptySet()) }
    var changedPaths by remember { mutableStateOf<Set<String>>(emptySet()) }
    var currentBranch by remember { mutableStateOf("") }
    var branches by remember { mutableStateOf<List<BranchInfo>>(emptyList()) }
    var branchName by remember { mutableStateOf("") }
    var selectedBranch by remember { mutableStateOf<String?>(null) }
    var branchMenuExpanded by remember { mutableStateOf(false) }

    val directoryEntries = remember(refresh, currentDirectory) {
        runCatching {
            safeFile(workspace, currentDirectory.ifBlank { "." }).listFiles().orEmpty()
                .filterNot { currentDirectory.isBlank() && it.name == ".git" }
                .sortedWith(compareBy<File> { it.isFile }.thenBy { it.name.lowercase() })
        }.getOrDefault(emptyList())
    }

    fun refreshGitInfo() {
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    Git.open(workspace).use { git ->
                        val gitStatus = git.status().call()
                        val branchList = git.branchList().setListMode(ListBranchCommand.ListMode.ALL).call()
                            .mapNotNull { ref ->
                                val fullName = ref.name
                                when {
                                    fullName.startsWith(Constants.R_HEADS) -> BranchInfo(fullName.removePrefix(Constants.R_HEADS), false)
                                    fullName.startsWith(Constants.R_REMOTES) && !fullName.endsWith("/HEAD") ->
                                        BranchInfo(fullName.removePrefix(Constants.R_REMOTES), true)
                                    else -> null
                                }
                            }.distinctBy { it.name to it.remote }.sortedWith(compareBy<BranchInfo> { it.remote }.thenBy { it.name })
                        Triple(git.repository.branch, branchList,
                            (gitStatus.untracked + gitStatus.modified + gitStatus.missing + gitStatus.conflicting +
                                gitStatus.added + gitStatus.changed + gitStatus.removed).toSet() to gitStatus.untracked.toSet())
                    }
                }
            }
            result.onSuccess { (branch, list, paths) ->
                currentBranch = branch
                branches = list
                changedPaths = paths.first
                untrackedPaths = paths.second
            }.onFailure { status = "Git status unavailable: ${it.message}" }
        }
    }

    LaunchedEffect(refresh, workspace) { refreshGitInfo() }

    LaunchedEffect(selectedPath, workspace) {
        if (selectedPath !in buffers) {
            val loaded = withContext(Dispatchers.IO) {
                runCatching {
                    val file = safeFile(workspace, selectedPath)
                    if (file.isFile) file.readText() else ""
                }.getOrDefault("")
            }
            buffers[selectedPath] = loaded
            savedBuffers[selectedPath] = loaded
        }
    }

    fun saveFile(path: String = selectedPath) {
        val text = buffers[path] ?: return
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val file = safeFile(workspace, path)
                    file.parentFile?.mkdirs()
                    file.writeText(text)
                }
            }
            result.fold(
                onSuccess = { savedBuffers[path] = text; status = "Saved ${File(path).name}"; refresh++ },
                onFailure = { status = "Save failed: ${it.message}" }
            )
        }
    }

    fun openFile(path: String) {
        if (path !in openFiles) openFiles.add(path)
        selectedPath = path
        screen = Screen.Editor
    }

    fun closeFile(path: String) {
        val text = buffers[path]
        if (text != null && text != savedBuffers[path]) runCatching {
            val file = safeFile(workspace, path)
            file.parentFile?.mkdirs()
            file.writeText(text)
        }.onSuccess { savedBuffers[path] = text }
        openFiles.remove(path)
        buffers.remove(path)
        savedBuffers.remove(path)
        if (selectedPath == path) selectedPath = openFiles.firstOrNull() ?: "Main.kt"
    }

    fun stageFile(path: String) {
        scope.launch {
            status = "Adding $path to Git index…"
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    require(safeFile(workspace, path).isFile) { "Select a file to add to track." }
                    Git.open(workspace).use { it.add().addFilepattern(path.replace('\\', '/')).call() }
                }
            }
            result.fold({ status = "Added $path to track (staged)"; refresh++ }, { status = "Unable to add $path: ${it.message}" })
        }
    }

    fun openGitStatus() {
        scope.launch {
            status = "Loading Git status…"
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    Git.open(workspace).use { git ->
                        val s = git.status().call()
                        buildList {
                            s.conflicting.forEach { add(GitFileEntry(it, "Conflict", true)) }
                            s.modified.forEach { add(GitFileEntry(it, "Modified", true)) }
                            s.untracked.forEach { add(GitFileEntry(it, "Untracked", true)) }
                            s.missing.forEach { add(GitFileEntry(it, "Deleted", true)) }
                            s.added.forEach { add(GitFileEntry(it, "Staged addition", false)) }
                            s.changed.forEach { add(GitFileEntry(it, "Staged change", false)) }
                            s.removed.forEach { add(GitFileEntry(it, "Staged removal", false)) }
                        }.distinctBy { it.path to it.state }.sortedBy { it.path.lowercase() }
                    }
                }
            }
            result.fold(
                onSuccess = { gitEntries = it; gitStatusError = null; status = if (it.isEmpty()) "Git working tree clean" else "${it.size} Git change(s)" },
                onFailure = { gitEntries = emptyList(); gitStatusError = it.message ?: "Unable to read Git status"; status = "Git status unavailable" }
            )
            screen = Screen.Status
        }
    }

    fun runGitAction(label: String, action: (Git) -> String) {
        scope.launch {
            status = "$label…"
            status = withContext(Dispatchers.IO) {
                runCatching { Git.open(workspace).use(action) }
                    .fold({ it }, { "$label failed: ${it.message ?: "Git error"}" })
            }
            refresh++
        }
    }

    fun checkoutBranch(branch: BranchInfo) = runGitAction("Switching to ${branch.name}") { git ->
        if (branch.remote) {
            val localName = branch.name.substringAfterLast('/')
            git.checkout().setCreateBranch(true).setName(localName).setStartPoint("refs/remotes/${branch.name}")
                .setUpstreamMode(org.eclipse.jgit.api.CreateBranchCommand.SetupUpstreamMode.TRACK).call()
            "Switched to $localName tracking ${branch.name}"
        } else {
            git.checkout().setName(branch.name).call()
            "Switched to ${branch.name}"
        }
    }

    MaterialTheme(colorScheme = darkColorScheme(
        primary = Color(0xFFAAC7FF), background = Color(0xFF101318), surface = Color(0xFF191D24)
    )) {
        Scaffold(
            topBar = {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column {
                            Text("ANDROID IDE", color = MaterialTheme.colorScheme.primary)
                            Text("${workspace.name} · Kotlin / Compose")
                        }
                        androidx.compose.material3.IconButton(onClick = { menuExpanded = true }) { Text("⋮", style = MaterialTheme.typography.headlineSmall) }
                        DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                            DropdownMenuItem(text = { Text("Status") }, onClick = { menuExpanded = false; openGitStatus() })
                            DropdownMenuItem(text = { Text("Git Actions · Add file to track") }, onClick = { menuExpanded = false; stageFile(selectedPath) })
                            DropdownMenuItem(text = { Text("Manage files") }, onClick = { menuExpanded = false; screen = Screen.Files })
                            DropdownMenuItem(text = { Text("Projects / Home") }, onClick = { menuExpanded = false; onExitProject() })
                        }
                    }
                    Text(status, style = MaterialTheme.typography.bodySmall)
                }
            },
            bottomBar = {
                NavigationBar {
                    listOf(Screen.Editor, Screen.Files, Screen.Git, Screen.Terminal).forEach { item ->
                        NavigationBarItem(selected = screen == item, onClick = { screen = item }, icon = { Text(item.title.take(1)) }, label = { Text(item.title) })
                    }
                }
            }
        ) { padding ->
            Column(Modifier.fillMaxSize().padding(padding).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when (screen) {
                    Screen.Editor -> CodeEditor(
                        path = selectedPath, openFiles = openFiles.toList(), content = buffers[selectedPath].orEmpty(),
                        isDirty = buffers[selectedPath] != savedBuffers[selectedPath], onSelectFile = { selectedPath = it },
                        onCloseFile = ::closeFile, onContentChange = { buffers[selectedPath] = it }, onSave = { saveFile() }
                    )
                    Screen.Files -> {
                        Text("Material File Manager", style = MaterialTheme.typography.titleLarge)
                        Text("${workspace.name}/${currentDirectory.trimStart('/')}", style = MaterialTheme.typography.bodySmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (currentDirectory.isNotBlank()) Button(onClick = { currentDirectory = currentDirectory.substringBeforeLast('/', "") }) { Text("Up") }
                            OutlinedTextField(value = newFileName, onValueChange = { newFileName = it }, modifier = Modifier.weight(1f), label = { Text("New file name") }, singleLine = true)
                            Button(onClick = {
                                runCatching {
                                    val name = newFileName.trim(); require(name.isNotEmpty()) { "Enter a file name." }
                                    val path = listOf(currentDirectory, name).filter(String::isNotBlank).joinToString("/")
                                    val file = safeFile(workspace, path); require(!file.exists()) { "That file already exists." }
                                    file.parentFile?.mkdirs(); file.createNewFile(); newFileName = ""; refresh++; openFile(path)
                                }.onFailure { status = it.message ?: "Unable to create file" }
                            }) { Text("New") }
                        }
                        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (directoryEntries.isEmpty()) Text("This folder is empty.", modifier = Modifier.padding(12.dp))
                            directoryEntries.forEach { entry ->
                                val relativePath = entry.toRelativeString(workspace).replace('\\', '/')
                                val fileUntracked = entry.isFile && relativePath in untrackedPaths
                                val folderHasUntracked = entry.isDirectory && untrackedPaths.any { it.startsWith("$relativePath/") }
                                val color = when { fileUntracked || (entry.isFile && relativePath in changedPaths) -> Color(0xFFFF6B6B); folderHasUntracked -> Color(0xFFB97878); else -> MaterialTheme.colorScheme.onSurface }
                                Card(Modifier.fillMaxWidth().clickable { if (entry.isDirectory) currentDirectory = relativePath else openFile(relativePath) }) {
                                    Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text((if (entry.isDirectory) "📁  " else "📄  ") + entry.name, modifier = Modifier.weight(1f), color = color)
                                        if (entry.isFile) Text("${entry.length()} B", style = MaterialTheme.typography.bodySmall)
                                        androidx.compose.material3.IconButton(onClick = { fileActionsPath = relativePath }) { Text("⋮") }
                                        DropdownMenu(expanded = fileActionsPath == relativePath, onDismissRequest = { fileActionsPath = null }) {
                                            DropdownMenuItem(text = { Text("Git Actions") }, onClick = { fileActionsPath = null })
                                            DropdownMenuItem(text = { Text("Add file to track") }, enabled = entry.isFile, onClick = { fileActionsPath = null; stageFile(relativePath) })
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Screen.Git -> {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Git · $currentBranch", style = MaterialTheme.typography.titleLarge)
                            TextButton(onClick = { refreshGitInfo() }) { Text("Refresh") }
                        }
                        Text("Branches", style = MaterialTheme.typography.titleMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(value = branchName, onValueChange = { branchName = it }, modifier = Modifier.weight(1f), label = { Text("New branch name") }, singleLine = true)
                            Button(enabled = branchName.isNotBlank(), onClick = {
                                val name = branchName.trim()
                                runGitAction("Creating branch $name") { git ->
                                    require(name.matches(Regex("[A-Za-z0-9._/-]+")) && !name.startsWith("-") && !name.contains("..")) { "Invalid branch name." }
                                    git.checkout().setCreateBranch(true).setName(name).call()
                                    "Created and switched to $name"
                                }
                                branchName = ""
                            }) { Text("Create") }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { branchMenuExpanded = true }) { Text(selectedBranch ?: "Select branch") }
                            DropdownMenu(expanded = branchMenuExpanded, onDismissRequest = { branchMenuExpanded = false }) {
                                branches.forEach { branch ->
                                    DropdownMenuItem(text = { Text((if (branch.remote) "remote/" else "") + branch.name) }, onClick = { selectedBranch = (if (branch.remote) "origin/" else "") + branch.name; branchMenuExpanded = false })
                                }
                            }
                            Button(enabled = selectedBranch != null, onClick = {
                                val value = selectedBranch ?: return@Button
                                val remote = value.startsWith("origin/")
                                checkoutBranch(BranchInfo(if (remote) value else value, remote))
                                selectedBranch = null
                            }) { Text("Switch") }
                            Button(enabled = selectedBranch != null && selectedBranch != currentBranch && selectedBranch?.startsWith("origin/") != true, onClick = {
                                val name = selectedBranch ?: return@Button
                                runGitAction("Deleting branch $name") { git -> git.branchDelete().setBranchNames(name).call(); "Deleted branch $name" }
                                selectedBranch = null
                            }) { Text("Delete") }
                        }
                        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Local and remote branches", style = MaterialTheme.typography.bodySmall)
                            branches.forEach { branch ->
                                Card(Modifier.fillMaxWidth().clickable { selectedBranch = (if (branch.remote) "origin/" else "") + branch.name }) {
                                    Row(Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text((if (branch.remote) "☁  " else "⑂  ") + branch.name, color = if (!branch.remote && branch.name == currentBranch) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                                        if (!branch.remote && branch.name == currentBranch) Text("Current", color = MaterialTheme.colorScheme.primary)
                                    }
                                }
                            }
                        }
                        OutlinedTextField(value = repositoryUrl, onValueChange = { repositoryUrl = it }, modifier = Modifier.fillMaxWidth(), label = { Text("HTTPS repository URL (clone)") }, singleLine = true)
                        OutlinedTextField(value = destination, onValueChange = { destination = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Clone destination folder") }, singleLine = true)
                        OutlinedTextField(value = token, onValueChange = { token = it }, modifier = Modifier.fillMaxWidth(), label = { Text("GitHub token (optional)") }, singleLine = true)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { runGitAction("Pull") { git -> val cmd = git.pull(); credentials(token)?.let(cmd::setCredentialsProvider); val result = cmd.call(); if (result.isSuccessful) "Pull completed" else "Pull did not complete: ${result.rebaseResult?.status ?: result.mergeResult?.mergeStatus}" } }) { Text("Pull") }
                            Button(onClick = { runGitAction("Pull --rebase") { git -> val cmd = git.pull().setRebase(true); credentials(token)?.let(cmd::setCredentialsProvider); val result = cmd.call(); if (result.isSuccessful) "Pull --rebase completed" else "Pull --rebase stopped: ${result.rebaseResult?.status ?: result.mergeResult?.mergeStatus}" } }) { Text("Pull rebase") }
                            Button(onClick = { runGitAction("Fetch") { git -> val cmd = git.fetch(); credentials(token)?.let(cmd::setCredentialsProvider); cmd.call(); "Fetch completed" } }) { Text("Fetch") }
                            Button(onClick = { runGitAction("Push") { git ->
                                val cmd = git.push().setRefSpecs(RefSpec("HEAD:refs/heads/${git.repository.branch}"))
                                credentials(token)?.let(cmd::setCredentialsProvider)
                                val results = cmd.call().toList()
                                val rejected = results.flatMap { it.remoteUpdates }.filter { it.status !in setOf(org.eclipse.jgit.transport.RemoteRefUpdate.Status.OK, org.eclipse.jgit.transport.RemoteRefUpdate.Status.UP_TO_DATE) }
                                if (rejected.isEmpty()) "Push completed" else "Push rejected: ${rejected.joinToString { "${it.remoteName}: ${it.status}" }}"
                            } }) { Text("Push") }
                        }
                        OutlinedTextField(value = commitMessage, onValueChange = { commitMessage = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Commit message") }, singleLine = true)
                        Button(enabled = commitMessage.isNotBlank(), onClick = {
                            val message = commitMessage.trim()
                            runGitAction("Commit") { git ->
                                git.add().addFilepattern(".").call()
                                git.add().setUpdate(true).addFilepattern(".").call()
                                val commit = git.commit().setMessage(message).call()
                                "Created commit ${commit.name.take(8)}"
                            }
                            commitMessage = ""
                        }) { Text("Stage all and commit") }
                    }
                    Screen.Status -> {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Git Status", style = MaterialTheme.typography.titleLarge)
                            TextButton(onClick = { openGitStatus() }) { Text("Refresh") }
                        }
                        gitStatusError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                            ?: if (gitEntries.isEmpty()) Text("Working tree clean — no modified or untracked files.")
                            else Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                gitEntries.forEach { entry ->
                                    Card(Modifier.fillMaxWidth()) {
                                        Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text(entry.path, modifier = Modifier.weight(1f), color = if (entry.needsAttention) Color(0xFFFF6B6B) else MaterialTheme.colorScheme.onSurface)
                                            Text(entry.state, color = if (entry.needsAttention) Color(0xFFFF6B6B) else MaterialTheme.colorScheme.primary)
                                        }
                                    }
                                }
                            }
                    }
                    Screen.Terminal -> {
                        Text("Terminal · safe commands only")
                        Text("Supported: help, pwd, ls, cat, git status, git add <file>.", style = MaterialTheme.typography.bodySmall)
                        Surface(Modifier.weight(1f).fillMaxWidth(), color = Color(0xFF101318)) {
                            Text(terminalOutput, Modifier.padding(12.dp).verticalScroll(rememberScrollState()), fontFamily = FontFamily.Monospace)
                        }
                        OutlinedTextField(value = command, onValueChange = { command = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Command") }, singleLine = true)
                        Button(onClick = { terminalOutput += "\n$ $command\n${runSafeCommand(workspace, command)}\n"; command = ""; refresh++ }) { Text("Run") }
                    }
                }
            }
        }
    }
}

private fun safeFile(root: File, path: String): File {
    require(path.isNotBlank()) { "Đường dẫn không được để trống." }
    val base = root.canonicalFile
    val target = File(base, path).canonicalFile
    require(target == base || target.path.startsWith(base.path + File.separator)) { "Đường dẫn nằm ngoài workspace." }
    return target
}

private fun credentials(token: String): UsernamePasswordCredentialsProvider? =
    token.takeIf { it.isNotBlank() }?.let { UsernamePasswordCredentialsProvider("x-access-token", it) }

private fun runSafeCommand(workspace: File, rawCommand: String): String {
    val parts = rawCommand.trim().split(Regex("\\s+"), limit = 2)
    val argument = parts.getOrElse(1) { "" }
    return when (parts.firstOrNull()?.lowercase()) {
        null, "" -> ""
        "help" -> "Commands: help, pwd, ls [path], cat <file>, git status, git add <file>"
        "pwd" -> workspace.absolutePath
        "ls" -> runCatching { safeFile(workspace, argument.ifBlank { "." }).list()?.sorted()?.joinToString("\n") ?: "(empty)" }.getOrElse { it.message ?: "ls lỗi" }
        "cat" -> runCatching { safeFile(workspace, argument).takeIf { it.isFile }?.readText() ?: "Không tìm thấy file." }.getOrElse { it.message ?: "cat lỗi" }
        "git" -> when {
            argument == "status" -> runCatching { Git.open(workspace).use { git -> val s = git.status().call(); "Branch: ${git.repository.branch}\nModified: ${s.modified.size}\nUntracked: ${s.untracked.size}\nStaged: ${s.added.size + s.changed.size}" } }.getOrElse { "Workspace chưa phải Git repository." }
            argument.startsWith("add ") -> runCatching {
                val path = argument.removePrefix("add ").trim()
                require(safeFile(workspace, path).isFile) { "Chỉ hỗ trợ add một file." }
                Git.open(workspace).use { it.add().addFilepattern(path.replace('\\', '/')).call() }
                "Added $path to track (staged)."
            }.getOrElse { "git add lỗi: ${it.message}" }
            else -> "Chỉ hỗ trợ git status và git add <file>."
        }
        else -> "Lệnh không được hỗ trợ. Gõ help."
    }
}
