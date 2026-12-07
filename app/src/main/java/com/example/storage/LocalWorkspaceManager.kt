package com.example.storage

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.util.Log
import androidx.core.content.FileProvider
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.example.MainActivity
import com.example.R
import com.example.data.ContextMemoryEngine
import com.example.model.DevProject
import com.example.model.ProjectFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

private const val TAG = "LocalWorkspaceManager"

data class LocalProjectLocation(
    val slug: String,
    val appPrivatePath: String,
    val publicDocumentsPath: String,
    val fileCount: Int,
    val lastSyncedMs: Long
)

/**
 * Syncs generated VibeCode OS projects to real on-device directories, exports ZIP archives
 * and public Documents copies using zero-permission scoped storage / MediaStore APIs,
 * opens project folders in the system file manager, and installs generated apps to the
 * Android home screen via ShortcutManagerCompat.
 */
class LocalWorkspaceManager(private val context: Context) {

    companion object {
        const val EXTRA_LAUNCH_PROJECT_ID = "com.example.extra.LAUNCH_PROJECT_ID"
        const val EXTRA_STANDALONE_MODE = "com.example.extra.STANDALONE_MODE"
        private const val ROOT_FOLDER_NAME = "VibeCodeProjects"
    }

    private val authority: String
        get() = "${context.packageName}.fileprovider"

    fun slugify(name: String, projectId: String): String {
        val base = name.lowercase()
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
            .take(28)
            .ifBlank { "app" }
        val shortId = projectId.take(6).lowercase().replace(Regex("[^a-z0-9]"), "")
        return if (shortId.isNotBlank()) "${base}-${shortId}" else base
    }

    fun getProjectsRootDir(): File {
        val base = context.getExternalFilesDir(ROOT_FOLDER_NAME)
            ?: File(context.filesDir, ROOT_FOLDER_NAME)
        if (!base.exists()) base.mkdirs()
        return base
    }

    fun getProjectDir(project: DevProject): File {
        val dir = File(getProjectsRootDir(), slugify(project.name, project.id))
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun getDisplayLocation(project: DevProject): LocalProjectLocation {
        val slug = slugify(project.name, project.id)
        val dir = File(getProjectsRootDir(), slug)
        val count = if (dir.exists()) dir.walkTopDown().count { it.isFile } else project.fileCount.toInt()
        return LocalProjectLocation(
            slug = slug,
            appPrivatePath = dir.absolutePath,
            publicDocumentsPath = "Documents/$ROOT_FOLDER_NAME/$slug",
            fileCount = count,
            lastSyncedMs = if (dir.exists()) dir.lastModified() else 0L
        )
    }

    /**
     * Writes all workspace files + PWA manifest + standalone launchable HTML to local device storage.
     */
    suspend fun syncProjectToDevice(
        project: DevProject,
        files: List<ProjectFile>
    ): Result<LocalProjectLocation> = withContext(Dispatchers.IO) {
        runCatching {
            val dir = getProjectDir(project)
            files.forEach { pf ->
                val safeRelative = pf.path.trimStart('/').replace("..", "")
                if (safeRelative.isBlank()) return@forEach
                val target = File(dir, safeRelative)
                target.parentFile?.mkdirs()
                target.writeText(pf.content, Charsets.UTF_8)
            }

            // Generate PWA manifest.webmanifest & standalone bundle so app can be opened directly
            val manifestFile = File(dir, "manifest.webmanifest")
            manifestFile.writeText(
                """
                {
                  "name": "${project.name.replace("\"", "")}",
                  "short_name": "${project.name.replace("\"", "").take(14)}",
                  "start_url": "./standalone-app.html",
                  "display": "standalone",
                  "background_color": "#0A0E17",
                  "theme_color": "#38BDF8"
                }
                """.trimIndent(),
                Charsets.UTF_8
            )

            val standaloneHtml = ContextMemoryEngine.buildLivePreviewHtml(project.name, files)
            File(dir, "standalone-app.html").writeText(standaloneHtml, Charsets.UTF_8)

            val readmeFile = File(dir, "README.md")
            if (!readmeFile.exists()) {
                readmeFile.writeText(
                    buildString {
                        appendLine("# ${project.name}")
                        appendLine()
                        appendLine(project.description)
                        appendLine()
                        appendLine("- Platform: ${project.platform.label}")
                        appendLine("- Tech Stack: ${project.techStack}")
                        if (project.hasGithubLink) {
                            appendLine("- GitHub Repo: https://github.com/${project.githubOwner}/${project.githubRepo}")
                        }
                        appendLine("- Exported by VibeCode OS")
                    },
                    Charsets.UTF_8
                )
            }

            getDisplayLocation(project)
        }
    }

    /**
     * Exports all project files into public Documents/VibeCodeProjects/<slug>/ using
     * zero-permission MediaStore on Android 10+ (API 29+) so any File Manager or Desktop USB
     * connection can browse the folder directly.
     */
    suspend fun exportToPublicDocuments(
        project: DevProject,
        files: List<ProjectFile>
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            syncProjectToDevice(project, files).getOrThrow()
            val slug = slugify(project.name, project.id)
            val relativeRoot = "${Environment.DIRECTORY_DOCUMENTS}/$ROOT_FOLDER_NAME/$slug"

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                val allExports = files.map { it.path.trimStart('/').replace("..", "") to it.content } + listOf(
                    "standalone-app.html" to ContextMemoryEngine.buildLivePreviewHtml(project.name, files)
                )
                allExports.forEach { (relPath, content) ->
                    if (relPath.isBlank()) return@forEach
                    val subDir = relPath.substringBeforeLast('/', "")
                    val fileName = relPath.substringAfterLast('/')
                    val fullRelDir = if (subDir.isBlank()) relativeRoot else "$relativeRoot/$subDir"
                    val mime = when (fileName.substringAfterLast('.', "").lowercase()) {
                        "html" -> "text/html"
                        "css" -> "text/css"
                        "js" -> "application/javascript"
                        "json", "webmanifest" -> "application/json"
                        "kt", "java", "yml", "yaml", "md" -> "text/plain"
                        else -> "text/plain"
                    }

                    // Remove existing entry with same path/name if present so export stays clean
                    val selection = "${MediaStore.MediaColumns.RELATIVE_PATH}=? AND ${MediaStore.MediaColumns.DISPLAY_NAME}=?"
                    val args = arrayOf("$fullRelDir/", fileName)
                    runCatching {
                        resolver.delete(MediaStore.Files.getContentUri("external"), selection, args)
                    }

                    val values = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                        put(MediaStore.MediaColumns.MIME_TYPE, mime)
                        put(MediaStore.MediaColumns.RELATIVE_PATH, fullRelDir)
                    }
                    val uri = resolver.insert(MediaStore.Files.getContentUri("external"), values)
                    if (uri != null) {
                        resolver.openOutputStream(uri)?.use { out ->
                            out.write(content.toByteArray(Charsets.UTF_8))
                        }
                    }
                }
                "Documents/$ROOT_FOLDER_NAME/$slug"
            } else {
                // Pre-Android 10: app-scoped external folder is directly accessible via Files/USB
                getProjectDir(project).absolutePath
            }
        }
    }

    /**
     * Packages the entire project into a clean .zip file and returns a shareable FileProvider Uri.
     */
    suspend fun buildProjectZipUri(
        project: DevProject,
        files: List<ProjectFile>
    ): Result<Uri> = withContext(Dispatchers.IO) {
        runCatching {
            syncProjectToDevice(project, files).getOrThrow()
            val dir = getProjectDir(project)
            val exportsDir = File(context.cacheDir, "exports").apply { mkdirs() }
            val zipFile = File(exportsDir, "${slugify(project.name, project.id)}.zip")

            ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
                dir.walkTopDown().filter { it.isFile }.forEach { file ->
                    val entryName = file.relativeTo(dir).path.replace('\\', '/')
                    zos.putNextEntry(ZipEntry(entryName))
                    file.inputStream().use { input -> input.copyTo(zos) }
                    zos.closeEntry()
                }
            }
            FileProvider.getUriForFile(context, authority, zipFile)
        }
    }

    /**
     * Launches Android's system Files app directly at Documents/VibeCodeProjects/<slug>,
     * falling back gracefully to opening the exported project archive/folder chooser.
     */
    fun openProjectFolderInFiles(project: DevProject): Result<String> {
        val slug = slugify(project.name, project.id)
        val docUri = Uri.parse(
            "content://com.android.externalstorage.documents/document/primary%3ADocuments%2F$ROOT_FOLDER_NAME%2F$slug"
        )
        val rootDocUri = Uri.parse(
            "content://com.android.externalstorage.documents/document/primary%3ADocuments%2F$ROOT_FOLDER_NAME"
        )

        val candidates = listOf(
            Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(docUri, DocumentsContract.Document.MIME_TYPE_DIR)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            },
            Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(rootDocUri, DocumentsContract.Document.MIME_TYPE_DIR)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            },
            Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    putExtra(DocumentsContract.EXTRA_INITIAL_URI, docUri)
                }
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        )

        for (intent in candidates) {
            try {
                context.startActivity(intent)
                return Result.success("Opened folder Documents/$ROOT_FOLDER_NAME/$slug")
            } catch (e: Exception) {
                Log.d(TAG, "Folder intent fallback: ${e.message}")
            }
        }
        return Result.failure(
            IllegalStateException("Saved to Documents/$ROOT_FOLDER_NAME/$slug — open your phone's Files app to browse it.")
        )
    }

    /**
     * Opens the generated app's self-contained standalone HTML5/PWA file in Chrome/Browser or Share sheet.
     */
    suspend fun openStandaloneWebApp(
        project: DevProject,
        files: List<ProjectFile>
    ): Result<String> {
        val synced = syncProjectToDevice(project, files)
        if (synced.isFailure) return Result.failure(synced.exceptionOrNull()!!)
        return runCatching {
            val htmlFile = File(getProjectDir(project), "standalone-app.html")
            val uri = FileProvider.getUriForFile(context, authority, htmlFile)
            val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "text/html")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val chooser = Intent.createChooser(viewIntent, "Open ${project.name} in Browser").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            "Opened ${project.name} standalone web app"
        }
    }

    /**
     * Shares the complete project ZIP archive (for Desktop IDE, GitHub, Telegram, Drive, etc.).
     */
    suspend fun shareProjectZip(
        project: DevProject,
        files: List<ProjectFile>
    ): Result<String> {
        val uriResult = buildProjectZipUri(project, files)
        if (uriResult.isFailure) return Result.failure(uriResult.exceptionOrNull()!!)
        val uri = uriResult.getOrThrow()
        return runCatching {
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "application/zip"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "${project.name} — VibeCode OS Project")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val chooser = Intent.createChooser(shareIntent, "Export ${project.name}.zip").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            "Exported ${slugify(project.name, project.id)}.zip"
        }
    }

    /**
     * Installs the generated mobile app directly onto the user's Android Home Screen as a
     * standalone pinned launcher app icon! Tapping the installed icon launches this exact
     * project in full-screen standalone app mode.
     */
    fun installAppToHomeScreen(project: DevProject): Result<String> {
        if (!ShortcutManagerCompat.isRequestPinShortcutSupported(context)) {
            return Result.failure(
                IllegalStateException("Your launcher doesn't support pinned home shortcuts. Use Export ZIP or GitHub APK Build.")
            )
        }
        return runCatching {
            val launchIntent = Intent(context, MainActivity::class.java).apply {
                action = Intent.ACTION_VIEW
                putExtra(EXTRA_LAUNCH_PROJECT_ID, project.id)
                putExtra(EXTRA_STANDALONE_MODE, true)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val shortcutInfo = ShortcutInfoCompat.Builder(context, "vibecode_app_${project.id}")
                .setShortLabel(project.name.take(18).ifBlank { "My App" })
                .setLongLabel("${project.name.take(28)} (VibeCode App)")
                .setIcon(IconCompat.createWithResource(context, R.mipmap.ic_launcher))
                .setIntent(launchIntent)
                .build()

            val requested = ShortcutManagerCompat.requestPinShortcut(context, shortcutInfo, null)
            if (requested) {
                "Home screen install requested for '${project.name}'! Tap 'Add' to install on your phone."
            } else {
                throw IllegalStateException("Could not request Home Screen shortcut.")
            }
        }
    }
}
