package com.ide.git.bridge

/** Thao tác Git bất đồng bộ, độc lập với UI framework. */
interface GitEngine {
    /** Commit nội dung đã stage, giữ nguyên các thay đổi chưa stage. */
    suspend fun commitStaged(message: String): GitOperationResult<String>

    /** Stage toàn bộ thay đổi rồi commit. */
    suspend fun commitAll(message: String): GitOperationResult<String>

    /** Tương thích với các client cũ; commit mặc định bao gồm mọi thay đổi. */
    suspend fun commit(message: String): GitOperationResult<String> = commitAll(message)

    suspend fun pull(): GitOperationResult<Unit>
    suspend fun pullRebase(): GitOperationResult<Unit>
    suspend fun push(): GitOperationResult<Unit>
    suspend fun fetch(): GitOperationResult<Unit>
    suspend fun checkout(branch: String): GitOperationResult<Unit>
    suspend fun checkoutRemote(remoteBranch: String): GitOperationResult<Unit>
    suspend fun createBranch(name: String, checkout: Boolean = true): GitOperationResult<Unit>
    suspend fun deleteBranch(name: String, force: Boolean = false): GitOperationResult<Unit>
    suspend fun listBranches(): GitOperationResult<List<GitBranch>>
    suspend fun currentBranch(): GitOperationResult<String>

    /** Thiết lập token dùng cho các thao tác remote. Token không được ghi ra log. */
    fun setGitHubToken(token: String?)
}

data class GitBranch(
    val name: String,
    val isRemote: Boolean,
    val isCurrent: Boolean,
    val upstream: String? = null
)

/** Điểm kết nối tổng hợp giữa IDE Core và Git Module. */
interface GitBridge {
    val engine: GitEngine
    val client: GitEngineClient
    fun attachHost(host: IdeGitHost)
    fun detachHost()
}
