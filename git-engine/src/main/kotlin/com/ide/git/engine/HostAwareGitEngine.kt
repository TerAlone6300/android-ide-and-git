package com.ide.git.engine

import com.ide.git.bridge.GitBranch
import com.ide.git.bridge.GitEngine
import com.ide.git.bridge.GitOperationResult
import com.ide.git.bridge.IdeGitHost
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.eclipse.jgit.api.Git
import org.eclipse.jgit.diff.DiffFormatter
import org.eclipse.jgit.lib.ObjectId
import org.eclipse.jgit.revwalk.RevWalk
import org.eclipse.jgit.treewalk.CanonicalTreeParser
import org.eclipse.jgit.util.io.DisabledOutputStream
import java.io.File

internal class HostAwareGitEngine(
    private val delegate: GitEngine,
    private val projectRoot: () -> File?,
    private val host: () -> IdeGitHost?,
    private val operationMutex: Mutex,
    private val refreshStatuses: suspend () -> Unit
) : GitEngine {

    override suspend fun commitStaged(message: String) = runOperation("Commit staged", false) { delegate.commitStaged(message) }
    override suspend fun commitAll(message: String) = runOperation("Commit all", false) { delegate.commitAll(message) }
    override suspend fun commit(message: String) = commitAll(message)
    override suspend fun pull() = runOperation("Pull", true) { delegate.pull() }
    override suspend fun pullRebase() = runOperation("Pull rebase", true) { delegate.pullRebase() }
    override suspend fun push() = runOperation("Push", false) { delegate.push() }
    override suspend fun fetch() = runOperation("Fetch", false) { delegate.fetch() }
    override suspend fun checkout(branch: String) = runOperation("Checkout", true) { delegate.checkout(branch) }
    override suspend fun checkoutRemote(remoteBranch: String) = runOperation("Checkout remote", true) { delegate.checkoutRemote(remoteBranch) }
    override suspend fun createBranch(name: String, checkout: Boolean) = runOperation("Create branch", true) { delegate.createBranch(name, checkout) }
    override suspend fun deleteBranch(name: String, force: Boolean) = runOperation("Delete branch", false) { delegate.deleteBranch(name, force) }
    override suspend fun listBranches() = delegate.listBranches()
    override suspend fun currentBranch() = delegate.currentBranch()
    override fun setGitHubToken(token: String?) = delegate.setGitHubToken(token)

    private suspend fun <T> runOperation(title: String, reloadChangedFiles: Boolean, action: suspend () -> GitOperationResult<T>): GitOperationResult<T> = operationMutex.withLock {
        val previousHead = if (reloadChangedFiles) readHeadSafely() else null
        val result = try { action() } catch (failure: CancellationException) { throw failure } catch (failure: Exception) {
            GitOperationResult.Failure(failure.message ?: "$title failed", failure, "GIT_BRIDGE_OPERATION_FAILED")
        }

        when (result) {
            is GitOperationResult.Success -> {
                if (reloadChangedFiles) reloadChangedPaths(previousHead, title)
                refreshStatuses()
            }
            is GitOperationResult.Failure -> {
                val titleForError = when (result.code) {
                    "PUSH_REJECTED" -> "Push rejected"
                    "REBASE_CONFLICT", "PULL_CONFLICT" -> "Rebase/Merge conflict"
                    else -> title
                }
                host()?.showGitError(titleForError, result.message)
                refreshStatuses()
            }
            is GitOperationResult.Cancelled -> Unit
        }
        result
    }

    private suspend fun readHeadSafely(): ObjectId? = try { readHead() } catch (_: Exception) { null }

    private suspend fun readHead(): ObjectId? = withContext(Dispatchers.IO) {
        val root = projectRoot() ?: return@withContext null
        Git.open(root).use { it.repository.resolve("HEAD")?.copy() }
    }

    private suspend fun reloadChangedPaths(previousHead: ObjectId?, title: String) {
        for (path in changedPaths(previousHead)) {
            val reloaded = try { host()?.requestFileReload(path) ?: true } catch (failure: Exception) {
                host()?.showGitError("$title reload failed", "$path: ${failure.message ?: "Unable to reload file"}")
                false
            }
            if (!reloaded) host()?.showGitError("$title needs editor attention", "Unsaved content was kept for '$path'.")
        }
    }

    private suspend fun changedPaths(previousHead: ObjectId?): List<String> = withContext(Dispatchers.IO) {
        val root = projectRoot() ?: return@withContext emptyList()
        Git.open(root).use { git ->
            val repository = git.repository
            val newHeadId = repository.resolve("HEAD") ?: return@withContext emptyList()
            if (previousHead == null || previousHead == newHeadId) return@withContext emptyList()
            RevWalk(repository).use { revWalk ->
                val oldCommit = revWalk.parseCommit(previousHead)
                val newCommit = revWalk.parseCommit(newHeadId)
                val reader = repository.newObjectReader()
                reader.use {
                    val oldTree = CanonicalTreeParser().apply { reset(it, oldCommit.tree) }
                    val newTree = CanonicalTreeParser().apply { reset(it, newCommit.tree) }
                    DiffFormatter(DisabledOutputStream.INSTANCE).use { formatter ->
                        formatter.setRepository(repository)
                        formatter.scan(oldTree, newTree).flatMap { entry ->
                            listOf(entry.oldPath, entry.newPath).filter { it != org.eclipse.jgit.diff.DiffEntry.DEV_NULL }
                        }.distinct().sorted()
                    }
                }
            }
        }
    }
}
