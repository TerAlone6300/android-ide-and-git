package com.ide.git.engine

import com.ide.git.bridge.GitBranch
import com.ide.git.bridge.GitEngine
import com.ide.git.bridge.GitOperationResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.eclipse.jgit.api.Git
import org.eclipse.jgit.api.ListBranchCommand
import org.eclipse.jgit.api.errors.GitAPIException
import org.eclipse.jgit.lib.Repository
import org.eclipse.jgit.transport.CredentialsProvider
import org.eclipse.jgit.transport.RefSpec
import org.eclipse.jgit.transport.RemoteRefUpdate
import org.eclipse.jgit.transport.UsernamePasswordCredentialsProvider
import java.io.File
import java.io.IOException

/** JGit-backed Git operations. All repository commands are serialized and run on IO. */
class JGitGitEngine(
    private val initialCredentialsProvider: CredentialsProvider? = null,
    private val remoteName: String = "origin",
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : GitEngine {
    private val mutex = Mutex()
    @Volatile private var repository: Repository? = null
    @Volatile private var githubToken: String? = null

    fun openRepository(rootPath: String): GitOperationResult<Unit> = try {
        val opened = Git.open(File(rootPath)).repository
        repository?.close()
        repository = opened
        GitOperationResult.Success(Unit)
    } catch (error: Exception) {
        GitOperationResult.Failure(error.message ?: "Unable to open Git repository", error, "REPOSITORY_OPEN_FAILED")
    }

    suspend fun openRepositoryAsync(rootPath: String): GitOperationResult<Unit> = mutex.withLock {
        withContext(ioDispatcher) {
            val result = openRepository(rootPath)
            if (result is GitOperationResult.Failure) result else result
        }
    }

    suspend fun closeRepository() = mutex.withLock {
        withContext(ioDispatcher) { repository?.close(); repository = null }
    }

    override fun setGitHubToken(token: String?) {
        githubToken = token?.trim()?.takeIf(String::isNotEmpty)
    }

    override suspend fun commit(message: String) = commitAll(message)

    override suspend fun commitStaged(message: String): GitOperationResult<String> = validateMessage(message) {
        commit().setMessage(message.trim()).call().name
    }

    override suspend fun commitAll(message: String): GitOperationResult<String> = validateMessage(message) {
        add().addFilepattern(".").call()
        add().setUpdate(true).addFilepattern(".").call()
        commit().setMessage(message.trim()).call().name
    }

    override suspend fun pull(): GitOperationResult<Unit> = execute { git ->
        val command = git.pull().setRemote(remoteName)
        credentials(command)
        val result = command.call()
        if (!result.isSuccessful) {
            val merge = result.mergeResult
            val code = if (merge?.mergeStatus?.name?.contains("CONFLICT", true) == true) "PULL_CONFLICT" else "PULL_FAILED"
            throw GitOperationFailure("Pull failed: ${merge?.mergeStatus ?: "remote changes could not be integrated"}", code)
        }
        Unit
    }

    override suspend fun pullRebase(): GitOperationResult<Unit> = execute { git ->
        val command = git.pull().setRemote(remoteName).setRebase(true)
        credentials(command)
        val result = command.call()
        if (!result.isSuccessful) {
            val rebase = result.rebaseResult
            val conflicts = rebase?.conflicts?.keys.orEmpty()
            val detail = when {
                conflicts.isNotEmpty() -> "Resolve conflicts in: ${conflicts.joinToString()}. Then continue or abort the rebase."
                rebase?.status?.name?.contains("CONFLICT", true) == true -> "Resolve the rebase conflicts, then continue or abort the rebase."
                else -> "Remote changes could not be rebased (${rebase?.status ?: "unknown status"})."
            }
            throw GitOperationFailure("Pull --rebase failed. $detail", if (conflicts.isNotEmpty() || rebase?.status?.name?.contains("CONFLICT", true) == true) "REBASE_CONFLICT" else "PULL_REBASE_FAILED")
        }
        Unit
    }

    override suspend fun push(): GitOperationResult<Unit> = execute { git ->
        val branch = git.repository.branch ?: throw GitOperationFailure("No current branch", "NO_CURRENT_BRANCH")
        val command = git.push().setRemote(remoteName).setRefSpecs(RefSpec("HEAD:refs/heads/$branch"))
        credentials(command)
        val updates = command.call().flatMap { it.remoteUpdates }
        val rejected = updates.filter { it.status !in setOf(RemoteRefUpdate.Status.OK, RemoteRefUpdate.Status.UP_TO_DATE) }
        if (rejected.isNotEmpty()) {
            val detail = rejected.joinToString { "${it.remoteName}: ${it.status}${it.message?.let { msg -> " ($msg)" }.orEmpty()}" }
            throw GitOperationFailure("Push rejected. $detail. Fetch/pull the remote changes and retry; do not force-push unless intended.", "PUSH_REJECTED")
        }
        Unit
    }

    override suspend fun fetch(): GitOperationResult<Unit> = execute { git ->
        val command = git.fetch().setRemote(remoteName)
        credentials(command)
        command.call()
        Unit
    }

    override suspend fun checkout(branch: String): GitOperationResult<Unit> = validateName(branch) {
        checkout().setName(branch.trim()).call(); Unit
    }

    override suspend fun checkoutRemote(remoteBranch: String): GitOperationResult<Unit> = validateName(remoteBranch) {
        val full = if (remoteBranch.startsWith("refs/remotes/")) remoteBranch else "refs/remotes/$remoteBranch"
        val ref = repository?.findRef(full) ?: throw GitOperationFailure("Remote branch '$remoteBranch' not found. Fetch first.", "REMOTE_BRANCH_NOT_FOUND")
        val localName = ref.name.removePrefix("refs/remotes/").substringAfter('/', ref.name.removePrefix("refs/remotes/"))
        checkout().setCreateBranch(true).setName(localName).setStartPoint(ref.name)
            .setUpstreamMode(org.eclipse.jgit.api.CreateBranchCommand.SetupUpstreamMode.TRACK).call()
        Unit
    }

    override suspend fun createBranch(name: String, checkout: Boolean): GitOperationResult<Unit> = validateName(name) {
        val command = branchCreate().setName(name.trim())
        if (checkout) command.setStartPoint(repository?.fullBranch ?: "HEAD")
        command.call()
        if (checkout) checkout().setName(name.trim()).call()
        Unit
    }

    override suspend fun deleteBranch(name: String, force: Boolean): GitOperationResult<Unit> = validateName(name) {
        val current = repository?.branch
        if (name.trim() == current) throw GitOperationFailure("Cannot delete the currently checked out branch", "DELETE_CURRENT_BRANCH")
        branchDelete().setBranchNames(name.trim()).setForce(force).call()
        Unit
    }

    override suspend fun listBranches(): GitOperationResult<List<GitBranch>> = execute { git ->
        val current = git.repository.branch
        git.branchList().setListMode(ListBranchCommand.ListMode.ALL).call().mapNotNull { ref ->
            val name = when {
                ref.name.startsWith("refs/heads/") -> ref.name.removePrefix("refs/heads/")
                ref.name.startsWith("refs/remotes/") && !ref.name.endsWith("/HEAD") -> ref.name.removePrefix("refs/remotes/")
                else -> return@mapNotNull null
            }
            val remote = ref.name.startsWith("refs/remotes/")
            GitBranch(name, remote, !remote && name == current, ref.objectId?.let { git.repository.config.getString("branch", name, "merge") })
        }.sortedWith(compareBy<GitBranch> { it.isRemote }.thenBy { it.name })
    }

    override suspend fun currentBranch(): GitOperationResult<String> = execute { git ->
        git.repository.branch ?: throw GitOperationFailure("Repository has no current branch (detached HEAD)", "NO_CURRENT_BRANCH")
    }

    private fun credentials(command: org.eclipse.jgit.api.TransportCommand<*, *>) {
        val token = githubToken
        if (token != null) command.setCredentialsProvider(UsernamePasswordCredentialsProvider("x-access-token", token))
        else initialCredentialsProvider?.let(command::setCredentialsProvider)
    }

    private suspend fun validateMessage(message: String, action: Git.() -> String): GitOperationResult<String> {
        if (message.isBlank()) return GitOperationResult.Failure("Commit message cannot be empty", code = "EMPTY_COMMIT_MESSAGE")
        return execute(action)
    }

    private suspend fun validateName(name: String, action: Git.() -> Unit): GitOperationResult<Unit> {
        if (name.isBlank()) return GitOperationResult.Failure("Branch name cannot be empty", code = "EMPTY_BRANCH_NAME")
        return execute {
            val trimmed = name.trim()
            if (trimmed.startsWith("-") || trimmed.contains("..") || trimmed.contains("//") || trimmed.any { it.isWhitespace() })
                throw GitOperationFailure("Invalid branch name", "INVALID_BRANCH_NAME")
            action(this)
        }
    }

    private suspend fun <T> execute(action: (Git) -> T): GitOperationResult<T> = mutex.withLock {
        withContext(ioDispatcher) {
            val repo = repository ?: return@withContext GitOperationResult.Failure("No Git repository is currently open", code = "REPOSITORY_NOT_OPEN")
            try {
                action(Git.wrap(repo)).let { GitOperationResult.Success(it) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: GitOperationFailure) {
                GitOperationResult.Failure(failure.message ?: "Git operation failed", failure, failure.code)
            } catch (failure: GitAPIException) {
                val msg = failure.message ?: "Git operation failed"
                val code = when {
                    msg.contains("conflict", true) -> "REBASE_CONFLICT"
                    msg.contains("reject", true) || msg.contains("non-fast-forward", true) -> "PUSH_REJECTED"
                    else -> "GIT_API_ERROR"
                }
                GitOperationResult.Failure(msg, failure, code)
            } catch (failure: IOException) {
                GitOperationResult.Failure(failure.message ?: "Git I/O operation failed", failure, "GIT_IO_ERROR")
            } catch (failure: Exception) {
                GitOperationResult.Failure(failure.message ?: "Unexpected Git operation failure", failure, "GIT_OPERATION_ERROR")
            }
        }
    }

    private class GitOperationFailure(message: String, val code: String) : RuntimeException(message)
}
