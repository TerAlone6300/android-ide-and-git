package com.ide.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.weight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import org.eclipse.jgit.transport.UsernamePasswordCredentialsProvider
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { AndroidIdeApp(File(filesDir, "workspace").apply { mkdirs() }) }
    }
}

private enum class Screen(val title: String) {
    Editor("Editor"), Files("Files"), Git("Git"), Terminal("Terminal")
}

@Composable
private fun AndroidIdeApp(workspace: File) {
    val scope = rememberCoroutineScope()
    var screen by remember { mutableStateOf(Screen.Editor) }
    var selectedPath by remember { mutableStateOf("Main.kt") }
    var content by remember { mutableStateOf("// Kotlin / Jetpack Compose\n\n@Composable\nfun Greeting() {\n    Text(\"Hello, Compose!\")\n}\n") }
    var repositoryUrl by remember { mutableStateOf("") }
    var destination by remember { mutableStateOf("project") }
    var token by remember { mutableStateOf("") }
    var commitMessage by remember { mutableStateOf("") }
    var command by remember { mutableStateOf("") }
    var terminalOutput by remember { mutableStateOf("Safe workspace console. Type help for commands.\n") }
    var status by remember { mutableStateOf("Workspace: ${workspace.name}") }
    var refresh by remember { mutableIntStateOf(0) }

    val files = remember(refresh) {
        workspace.walkTopDown()
            .filter { it.isFile && !it.toRelativeString(workspace).startsWith(".git/") }
            .take(300)
            .map { it.toRelativeString(workspace).replace('\\', '/') }
            .sorted()
            .toList()
    }

    LaunchedEffect(selectedPath, refresh) {
        val file = safeFile(workspace, selectedPath)
        if (file.isFile) content = runCatching { file.readText() }.getOrDefault("")
    }

    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Color(0xFFAAC7FF),
            background = Color(0xFF101318),
            surface = Color(0xFF191D24)
        )
    ) {
        Scaffold(
            topBar = {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text("ANDROID IDE", color = MaterialTheme.colorScheme.primary)
                    Text("${workspace.name} · Kotlin / Compose")
                    Text(status, style = MaterialTheme.typography.bodySmall)
                }
            },
            bottomBar = {
                NavigationBar {
                    Screen.entries.forEach { item ->
                        NavigationBarItem(
                            selected = screen == item,
                            onClick = { screen = item },
                            icon = { Text(item.title.take(1)) },
                            label = { Text(item.title) }
                        )
                    }
                }
            }
        ) { padding ->
            Column(
                Modifier.fillMaxSize().padding(padding).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                when (screen) {
                    Screen.Editor -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = selectedPath,
                                onValueChange = { selectedPath = it },
                                modifier = Modifier.weight(1f),
                                label = { Text("File path") },
                                singleLine = true
                            )
                            Button(onClick = {
                                runCatching {
                                    val file = safeFile(workspace, selectedPath)
                                    file.parentFile?.mkdirs()
                                    file.writeText(content)
                                    refresh++
                                    status = "Saved ${file.name}"
                                }.onFailure { status = it.message ?: "Save failed" }
                            }) { Text("Save") }
                        }

                        Text("Kotlin / Compose source")
                        Surface(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            color = Color(0xFF101318)
                        ) {
                            BasicTextField(
                                value = content,
                                onValueChange = { content = it },
                                modifier = Modifier.fillMaxSize()
                                    .padding(12.dp)
                                    .verticalScroll(rememberScrollState()),
                                textStyle = MaterialTheme.typography.bodyMedium.copy(
                                    color = Color(0xFFE2E2E9),
                                    fontFamily = FontFamily.Monospace
                                )
                            )
                        }
                    }

                    Screen.Files -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = selectedPath,
                                onValueChange = { selectedPath = it },
                                modifier = Modifier.weight(1f),
                                label = { Text("New file path") },
                                singleLine = true
                            )
                            Button(onClick = {
                                runCatching {
                                    val file = safeFile(workspace, selectedPath)
                                    file.parentFile?.mkdirs()
                                    if (!file.exists()) file.createNewFile()
                                    refresh++
                                    screen = Screen.Editor
                                }.onFailure { status = it.message ?: "Create failed" }
                            }) { Text("New") }
                        }

                        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                            if (files.isEmpty()) Text("Chưa có file trong workspace.")
                            files.forEach { path ->
                                Text(
                                    text = (if (path == selectedPath) "› " else "  ") + path,
                                    modifier = Modifier.fillMaxWidth()
                                        .clickable {
                                            selectedPath = path
                                            screen = Screen.Editor
                                        }
                                        .padding(10.dp),
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                        }
                    }

                    Screen.Git -> {
                        Text("Git")
                        OutlinedTextField(
                            value = repositoryUrl,
                            onValueChange = { repositoryUrl = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("HTTPS repository URL") },
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = destination,
                            onValueChange = { destination = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Clone destination folder") },
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = token,
                            onValueChange = { token = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("GitHub token (optional)") },
                            singleLine = true
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = {
                                scope.launch {
                                    status = "Cloning…"
                                    val result = withContext(Dispatchers.IO) {
                                        runCatching {
                                            require(repositoryUrl.startsWith("https://")) {
                                                "Hãy nhập URL HTTPS."
                                            }
                                            val target = safeFile(workspace, destination)
                                            require(!target.exists() || target.listFiles().isNullOrEmpty()) {
                                                "Thư mục đích không trống."
                                            }
                                            val command = Git.cloneRepository()
                                                .setURI(repositoryUrl.trim())
                                                .setDirectory(target)
                                            credentials(token)?.let(command::setCredentialsProvider)
                                            command.call().close()
                                            target.name
                                        }
                                    }
                                    status = result.fold(
                                        { "Clone xong: $it" },
                                        { "Clone lỗi: ${it.message}" }
                                    )
                                    refresh++
                                }
                            }) { Text("Clone") }

                            Button(onClick = {
                                scope.launch {
                                    status = gitOperation(workspace, token) { git ->
                                        val result = git.pull().apply {
                                            credentials(token)?.let(::setCredentialsProvider)
                                        }.call()
                                        if (result.isSuccessful) "Pull hoàn tất"
                                        else "Pull không thể tích hợp thay đổi"
                                    }
                                }
                            }) { Text("Pull") }

                            Button(onClick = {
                                scope.launch {
                                    status = gitOperation(workspace, token) { git ->
                                        val results = git.push().apply {
                                            credentials(token)?.let(::setCredentialsProvider)
                                        }.call()
                                        if (results.all { result ->
                                                result.remoteUpdates.all {
                                                    it.status.name == "OK" ||
                                                        it.status.name == "UP_TO_DATE"
                                                }
                                            }
                                        ) "Push hoàn tất" else "Remote từ chối push"
                                    }
                                }
                            }) { Text("Push") }
                        }

                        OutlinedTextField(
                            value = commitMessage,
                            onValueChange = { commitMessage = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Commit message") },
                            singleLine = true
                        )
                        Button(onClick = {
                            scope.launch {
                                status = gitOperation(workspace, token) { git ->
                                    git.add().addFilepattern(".").call()
                                    git.add().setUpdate(true).addFilepattern(".").call()
                                    val commit = git.commit()
                                        .setMessage(commitMessage)
                                        .call()
                                    "Commit ${commit.name.take(8)}"
                                }
                                refresh++
                            }
                        }) { Text("Commit") }
                    }

                    Screen.Terminal -> {
                        Text("Terminal · safe commands only")
                        Text(
                            "Không thực thi shell tùy ý. Hỗ trợ help, pwd, ls, cat và git status.",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Surface(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            color = Color(0xFF101318)
                        ) {
                            Text(
                                terminalOutput,
                                modifier = Modifier.padding(12.dp)
                                    .verticalScroll(rememberScrollState()),
                                fontFamily = FontFamily.Monospace
                            )
                        }
                        OutlinedTextField(
                            value = command,
                            onValueChange = { command = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Command") },
                            singleLine = true
                        )
                        Button(onClick = {
                            terminalOutput += "\n$ $command\n${runSafeCommand(workspace, command)}\n"
                            command = ""
                        }) { Text("Run") }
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
    require(target == base || target.path.startsWith(base.path + File.separator)) {
        "Đường dẫn nằm ngoài workspace."
    }
    return target
}

private fun credentials(token: String): UsernamePasswordCredentialsProvider? =
    token.takeIf { it.isNotBlank() }
        ?.let { UsernamePasswordCredentialsProvider("x-access-token", it) }

private suspend fun gitOperation(
    workspace: File,
    token: String,
    action: (Git) -> String
): String = withContext(Dispatchers.IO) {
    runCatching {
        Git.open(workspace).use(action)
    }.fold(
        onSuccess = { it },
        onFailure = { "Git lỗi: ${it.message}" }
    )
}

private fun runSafeCommand(workspace: File, rawCommand: String): String {
    val parts = rawCommand.trim().split(Regex("\\s+"), limit = 2)
    val argument = parts.getOrElse(1) { "" }

    return when (parts.firstOrNull()?.lowercase()) {
        null, "" -> ""
        "help" -> "Commands: help, pwd, ls [path], cat <file>, git status"
        "pwd" -> workspace.absolutePath
        "ls" -> runCatching {
            safeFile(workspace, argument.ifBlank { "." })
                .list()?.sorted()?.joinToString("\n") ?: "(empty)"
        }.getOrElse { it.message ?: "ls lỗi" }
        "cat" -> runCatching {
            safeFile(workspace, argument).takeIf { it.isFile }?.readText()
                ?: "Không tìm thấy file."
        }.getOrElse { it.message ?: "cat lỗi" }
        "git" -> if (argument == "status") {
            runCatching {
                Git.open(workspace).use { git ->
                    val result = git.status().call()
                    "Branch: ${git.repository.branch}\n" +
                        "Modified: ${result.modified.size}\n" +
                        "Untracked: ${result.untracked.size}\n" +
                        "Staged: ${result.added.size + result.changed.size}"
                }
            }.getOrElse { "Workspace chưa phải Git repository." }
        } else {
            "Chỉ hỗ trợ git status."
        }
        else -> "Lệnh không được hỗ trợ. Gõ help."
    }
}