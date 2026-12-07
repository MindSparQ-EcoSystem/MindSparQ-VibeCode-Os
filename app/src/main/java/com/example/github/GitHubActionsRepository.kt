package com.example.github

import android.util.Base64
import android.util.Log
import com.example.model.GitHubArtifactItem
import com.example.model.GitHubRepoSummary
import com.example.model.GitHubUserProfile
import com.example.model.GitHubWorkflowRunItem
import com.example.model.ProjectFile
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.CancellationException
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.util.concurrent.TimeUnit

private const val TAG = "GitHubActionsRepo"

class GitHubActionsRepository(
    private val preferencesStore: GitHubPreferencesStore
) {
    private val api: GitHubApiService by lazy {
        val client = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(25, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val req = chain.request().newBuilder()
                    .header("Accept", "application/vnd.github+json")
                    .header("X-GitHub-Api-Version", "2022-11-28")
                    .header("User-Agent", "VibeCode-OS-Android")
                    .build()
                chain.proceed(req)
            }
            .build()

        val moshi = Moshi.Builder()
            .addLast(KotlinJsonAdapterFactory())
            .build()

        Retrofit.Builder()
            .baseUrl("https://api.github.com/")
            .client(client)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(GitHubApiService::class.java)
    }

    private fun bearer(token: String): String = "Bearer ${token.trim()}"

    suspend fun getSavedToken(): String = preferencesStore.getToken()

    suspend fun saveAndVerifyToken(token: String): Result<GitHubUserProfile> = try {
        val trimmed = token.trim()
        require(trimmed.isNotBlank()) { "Please enter a valid GitHub Personal Access Token." }
        val resp = api.getAuthenticatedUser(bearer(trimmed))
        if (resp.isSuccessful && resp.body() != null) {
            preferencesStore.saveToken(trimmed)
            val dto = resp.body()!!
            Result.success(GitHubUserProfile(dto.login, dto.name, dto.avatarUrl))
        } else {
            Result.failure(
                IllegalStateException("GitHub authentication failed (HTTP ${resp.code()}). Check token scopes: repo, workflow.")
            )
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.e(TAG, "Failed to verify GitHub token", e)
        Result.failure(e)
    }

    suspend fun disconnectGitHub() {
        preferencesStore.clearToken()
    }

    suspend fun fetchUserRepos(): Result<List<GitHubRepoSummary>> = try {
        val token = preferencesStore.getToken()
        require(token.isNotBlank()) { "Connect GitHub first with a Personal Access Token." }
        val resp = api.listUserRepos(bearer(token))
        if (resp.isSuccessful && resp.body() != null) {
            Result.success(
                resp.body()!!.map { dto ->
                    GitHubRepoSummary(
                        id = dto.id,
                        name = dto.name,
                        fullName = dto.fullName,
                        ownerLogin = dto.owner.login,
                        defaultBranch = dto.defaultBranch,
                        isPrivate = dto.isPrivate,
                        htmlUrl = dto.htmlUrl
                    )
                }
            )
        } else {
            Result.failure(IllegalStateException("Could not load repositories (HTTP ${resp.code()})."))
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.e(TAG, "Failed to list repos", e)
        Result.failure(e)
    }

    suspend fun pushFilesToRepo(
        owner: String,
        repo: String,
        branch: String,
        files: List<ProjectFile>,
        commitMessage: String
    ): Result<Int> = try {
        val token = preferencesStore.getToken()
        require(token.isNotBlank()) { "Connect GitHub first with a Personal Access Token." }
        require(owner.isNotBlank() && repo.isNotBlank()) { "Link a GitHub repository first." }

        val auth = bearer(token)
        var pushedCount = 0
        for (file in files) {
            val cleanPath = file.path.trim().removePrefix("/")
            if (cleanPath.isBlank()) continue
            val existingResp = api.getFileContent(auth, owner, repo, cleanPath, branch)
            val existingSha = if (existingResp.isSuccessful) existingResp.body()?.sha else null
            val encodedContent = Base64.encodeToString(
                file.content.toByteArray(Charsets.UTF_8),
                Base64.NO_WRAP
            )
            val upsertResp = api.upsertFileContent(
                authHeader = auth,
                owner = owner,
                repo = repo,
                path = cleanPath,
                body = GitHubUpsertFileRequest(
                    message = "$commitMessage ($cleanPath)",
                    content = encodedContent,
                    branch = branch,
                    sha = existingSha
                )
            )
            if (upsertResp.isSuccessful) {
                pushedCount++
            } else {
                return Result.failure(
                    IllegalStateException(
                        "Failed pushing $cleanPath (HTTP ${upsertResp.code()}). Ensure token has 'repo' and 'workflow' scopes."
                    )
                )
            }
        }
        Result.success(pushedCount)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.e(TAG, "Failed pushing project files", e)
        Result.failure(e)
    }

    suspend fun triggerAndroidBuildWorkflow(
        owner: String,
        repo: String,
        branch: String,
        workflowFileName: String = "android-build.yml"
    ): Result<Unit> = try {
        val token = preferencesStore.getToken()
        require(token.isNotBlank()) { "Connect GitHub first with a Personal Access Token." }
        val resp = api.triggerWorkflowDispatch(
            authHeader = bearer(token),
            owner = owner,
            repo = repo,
            workflowId = workflowFileName,
            body = GitHubWorkflowDispatchRequest(ref = branch)
        )
        if (resp.isSuccessful || resp.code() == 204) {
            Result.success(Unit)
        } else {
            Result.failure(
                IllegalStateException(
                    "Workflow dispatch failed (HTTP ${resp.code()}). Push .github/workflows/$workflowFileName to '$branch' first."
                )
            )
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.e(TAG, "Failed triggering workflow", e)
        Result.failure(e)
    }

    suspend fun fetchWorkflowRunsAndArtifacts(
        owner: String,
        repo: String
    ): Result<Pair<List<GitHubWorkflowRunItem>, List<GitHubArtifactItem>>> = try {
        val token = preferencesStore.getToken()
        require(token.isNotBlank()) { "Connect GitHub first with a Personal Access Token." }
        val auth = bearer(token)
        val runsResp = api.listWorkflowRuns(auth, owner, repo)
        if (!runsResp.isSuccessful || runsResp.body() == null) {
            return Result.failure(
                IllegalStateException("Failed loading Actions runs (HTTP ${runsResp.code()}).")
            )
        }

        val runs = runsResp.body()!!.workflowRuns.map { dto ->
            GitHubWorkflowRunItem(
                id = dto.id,
                name = dto.name ?: "Workflow Run #${dto.id}",
                status = dto.status ?: "unknown",
                conclusion = dto.conclusion,
                branch = dto.headBranch ?: "main",
                commitSha = dto.headSha?.take(7) ?: "",
                htmlUrl = dto.htmlUrl ?: "https://github.com/$owner/$repo/actions/runs/${dto.id}",
                updatedAt = dto.updatedAt ?: ""
            )
        }

        val artifacts = mutableListOf<GitHubArtifactItem>()
        runs.take(3).forEach { run ->
            val artResp = api.listRunArtifacts(auth, owner, repo, run.id)
            if (artResp.isSuccessful && artResp.body() != null) {
                artResp.body()!!.artifacts.forEach { a ->
                    artifacts.add(
                        GitHubArtifactItem(
                            id = a.id,
                            name = a.name,
                            sizeInBytes = a.sizeInBytes,
                            expired = a.expired,
                            runHtmlUrl = run.htmlUrl
                        )
                    )
                }
            }
        }

        Result.success(runs to artifacts)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.e(TAG, "Failed fetching workflow runs", e)
        Result.failure(e)
    }
}
