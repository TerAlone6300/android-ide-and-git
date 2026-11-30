package com.ide.android

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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

private enum class GitScreen(val title: String) { Actions("Actions"), Status("Status"), Branches("Branches") }
private data class GitFileEntry(val path: String, val state: String, val needsAttention: Boolean)
private data class BranchInfo(val name: String, val remote: Boolean)

/** Git controls embedded into the existing IDE screen. */
@Composable
fun GitPanel(workspace: File, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    var selectedScreen by remember { mutableStateOf(GitScreen.Actions) }
    var status by remember { mutableStateOf("Workspace ready") }
    var currentBranch by remember { mutableStateOf("") }
    var branches by remember { mutableStateOf<List<BranchInfo>>(emptyList()) }
    var entries by remember { mutableStateOf<List<GitFileEntry>>(emptyList()) }
    var commitMessage by remember { mutableStateOf("") }
    var branchName by remember { mutableStateOf("") }
    var selectedBranch by remember { mutableStateOf<BranchInfo?>(null) }
    var token by remember { mutableStateOf("") }
    var refresh by remember { mutableIntStateOf(0) }

    fun credentials(): UsernamePasswordCredentialsProvider? = token.trim().takeIf(String::isNotEmpty)
        ?.let { UsernamePasswordCredentialsProvider("x-access-token", it) }

    fun refreshAll() {
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    Git.open(workspace).use { git ->
                        val s = git.status().call()
                        val branch = git.repository.branch
                        val list = git.branchList().setListMode(ListBranchCommand.ListMode.ALL).call().mapNotNull { ref ->
                            when {
                                ref.name.startsWith(Constants.R_HEADS) -> BranchInfo(ref.name.removePrefix(Constants.R_HEADS), false)
                                ref.name.startsWith(Constants.R_REMOTES) && !ref.name.endsWith("/HEAD") -> BranchInfo(ref.name.removePrefix(Constants.R_REMOTES), true)
                                else -> null
                            }
                        }.distinctBy { it.name to it.remote }.sortedWith(compareBy<BranchInfo> { it.remote }.thenBy { it.name })
                        val files = buildList {
                            s.conflicting.forEach { add(GitFileEntry(it, "Conflict", true)) }
                            s.modified.forEach { add(GitFileEntry(it, "Modified", true)) }
                            s.untracked.forEach { add(GitFileEntry(it, "Untracked", true)) }
                            s.missing.forEach { add(GitFileEntry(it, "Deleted", true)) }
                            s.added.forEach { add(GitFileEntry(it, "Staged addition", false)) }
                            s.changed.forEach { add(GitFileEntry(it, "Staged change", false)) }
                            s.removed.forEach { add(GitFileEntry(it, "Staged removal", false)) }
                        }.distinctBy { it.path to it.state }.sortedBy { it.path.lowercase() }
                        Triple(branch, list, files)
                    }
                }
            }
            result.fold(
                onSuccess = { (branch, list, files) -> currentBranch = branch; branches = list; entries = files },
                onFailure = { status = "Unable to read Git status: ${it.message}" }
            )
        }
    }

    LaunchedEffect(workspace, refresh) { refreshAll() }

    fun runAction(label: String, action: (Git) -> String) {
        scope.launch {
            status = "$label…"
            val result = withContext(Dispatchers.IO) {
                runCatching { Git.open(workspace).use(action) }
            }
            result.fold(
                onSuccess = { status = it },
                onFailure = { error ->
                    val msg = error.message ?: "Git operation failed"
                    status = when {
                        msg.contains("conflict", true) || msg.contains("rebase", true) -> "REBASE/MERGE CONFLICT — $msg Resolve conflicts, stage files, then continue outside this panel."
                        msg.contains("reject", true) || msg.contains("non-fast-forward", true) -> "PUSH REJECTED — $msg Fetch and pull/rebase before retrying."
                        else -> "$label failed — $msg"
                    }
                }
            )
            refresh++
        }
    }

    fun pull(rebase: Boolean) = runAction(if (rebase) "Pull --rebase" else "Pull") { git ->
        val cmd = git.pull().setRebase(rebase)
        credentials()?.let(cmd::setCredentialsProvider)
        val result = cmd.call()
        val statusText = result.mergeResult?.mergeStatus?.name ?: result.rebaseResult?.status?.name
        if (!result.isSuccessful) {
            throw IllegalStateException(statusText?.let { "Conflict or integration failure: $it" } ?: "Remote changes could not be integrated")
        }
        if (rebase) "Pull --rebase completed" else "Pull completed"
    }

    fun push() = runAction("Push") { git ->
        val branch = git.repository.branch
        require(!branch.isNullOrBlank()) { "No current branch" }
        val cmd = git.push().setRemote("origin").setRefSpecs(RefSpec("HEAD:refs/heads/$branch"))
        credentials()?.let(cmd::setCredentialsProvider)
        val rejected = cmd.call().flatMap { it.remoteUpdates }.filter {
            it.status !in setOf(org.eclipse.jgit.transport.RemoteRefUpdate.Status.OK, org.eclipse.jgit.transport.RemoteRefUpdate.Status.UP_TO_DATE)
        }
        if (rejected.isNotEmpty()) throw IllegalStateException("Rejected ${rejected.joinToString { "${it.remoteName}: ${it.status}" }}")
        "Pushed $branch to origin"
    }

    Column(modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Git · ${currentBranch.ifBlank { "unknown" }}", style = MaterialTheme.typography.titleLarge)
            TextButton(onClick = { refresh++ }) { Text("Refresh") }
        }
        Text(status, color = when {
            status.startsWith("PUSH REJECTED") || status.startsWith("REBASE/MERGE CONFLICT") -> MaterialTheme.colorScheme.error
            else -> MaterialTheme.colorScheme.onSurface
        })
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GitScreen.entries.forEach { item -> FilterChip(selected = selectedScreen == item, onClick = { selectedScreen = item }, label = { Text(item.title) }) }
        }

        when (selectedScreen) {
            GitScreen.Actions -> Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = token, onValueChange = { token = it }, Modifier.fillMaxWidth(), label = { Text("GitHub token") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { pull(false) }) { Text("Pull") }
                    Button(onClick = { pull(true) }) { Text("Pull rebase") }
                    Button(onClick = { push() }) { Text("Push") }
                    Button(onClick = { runAction("Fetch") { git -> credentials()?.let { c -> git.fetch().setRemote("origin").setCredentialsProvider(c).call() } ?: git.fetch().setRemote("origin").call(); "Fetch completed" } }) { Text("Fetch") }
                }
                OutlinedTextField(value = commitMessage, onValueChange = { commitMessage = it }, Modifier.fillMaxWidth(), label = { Text("Commit message") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = commitMessage.isNotBlank(), onClick = {
                        val message = commitMessage.trim()
                        runAction("Commit staged") { git ->
                            val commit = git.commit().setMessage(message).call()
                            "Commit staged: ${commit.name.take(8)}"
                        }
                        commitMessage = ""
                    }) { Text("Commit staged") }
                    Button(enabled = commitMessage.isNotBlank(), onClick = {
                        val message = commitMessage.trim()
                        runAction("Commit all") { git ->
                            git.add().addFilepattern(".").call()
                            git.add().setUpdate(true).addFilepattern(".").call()
                            val commit = git.commit().setMessage(message).call()
                            "Commit all: ${commit.name.take(8)}"
                        }
                        commitMessage = ""
                    }) { Text("Commit all") }
                }
            }
            GitScreen.Status -> Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (entries.isEmpty()) Text("Working tree clean")
                entries.forEach { entry -> Card(Modifier.fillMaxWidth()) { Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(entry.path, Modifier.weight(1f), color = if (entry.needsAttention) Color(0xFFFF6B6B) else MaterialTheme.colorScheme.onSurface)
                    Text(entry.state)
                } } }
            }
            GitScreen.Branches -> Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = branchName, onValueChange = { branchName = it }, Modifier.weight(1f), label = { Text("New branch") }, singleLine = true)
                    Button(enabled = branchName.isNotBlank(), onClick = {
                        val name = branchName.trim()
                        runAction("Create branch") { git ->
                            require(name.matches(Regex("[A-Za-z0-9._/-]+")) && !name.startsWith("-") && !name.contains("..")) { "Invalid branch name" }
                            git.checkout().setCreateBranch(true).setName(name).call()
                            "Created and switched to $name"
                        }
                        branchName = ""
                    }) { Text("Create") }
                }
                Text("Local and remote branches")
                branches.forEach { branch -> Card(Modifier.fillMaxWidth(), onClick = { selectedBranch = branch }) {
                    Row(Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text((if (branch.remote) "remote/" else "local/") + branch.name)
                        if (!branch.remote && branch.name == currentBranch) Text("Current", color = MaterialTheme.colorScheme.primary)
                    }
                } }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = selectedBranch != null, onClick = {
                        val branch = selectedBranch ?: return@Button
                        runAction("Switch branch") { git ->
                            if (branch.remote) {
                                val localName = branch.name.substringAfterLast('/')
                                git.checkout().setCreateBranch(true).setName(localName).setStartPoint("refs/remotes/${branch.name}")
                                    .setUpstreamMode(org.eclipse.jgit.api.CreateBranchCommand.SetupUpstreamMode.TRACK).call()
                                "Switched to $localName tracking remote/${branch.name}"
                            } else {
                                git.checkout().setName(branch.name).call()
                                "Switched to ${branch.name}"
                            }
                        }
                        selectedBranch = null
                    }) { Text("Switch/Checkout") }
                    Button(enabled = selectedBranch != null && selectedBranch?.remote == false && selectedBranch?.name != currentBranch, onClick = {
                        val name = selectedBranch?.name ?: return@Button
                        runAction("Delete branch") { git -> git.branchDelete().setBranchNames(name).call(); "Deleted branch $name" }
                        selectedBranch = null
                    }) { Text("Delete") }
                    Button(onClick = { runAction("Fetch") { git -> credentials()?.let { c -> git.fetch().setRemote("origin").setCredentialsProvider(c).call() } ?: git.fetch().setRemote("origin").call(); "Fetch completed" } }) { Text("Fetch remote") }
                }
            }
        }
    }
}
