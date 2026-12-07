package com.example.data

import com.example.model.AgentMessage
import com.example.model.AgentRole
import com.example.model.CodeEditProposal
import com.example.model.ContextMemoryItem
import com.example.model.ContextPacket
import com.example.model.DevProject
import com.example.model.InteractionMode
import com.example.model.PlatformType
import com.example.model.ProjectFile

object ContextMemoryEngine {

    private val WORD_SPLIT_REGEX = Regex("[^a-zA-Z0-9_]+")
    private val FILE_BLOCK_REGEX = Regex(
        "```([a-zA-Z0-9_+.-]*)\\s*\\n(?:(?://|#|<!--|/\\*)\\s*FILE:\\s*([^\\n*]+?)(?:\\s*(?:-->|\\*/))?\\s*\\n)([\\s\\S]*?)```",
        RegexOption.MULTILINE
    )

    fun estimateTokens(text: String): Long {
        if (text.isBlank()) return 0L
        return ((text.length + 3) / 4).toLong().coerceAtLeast(1L)
    }

    fun inferLanguageFromPath(path: String): String {
        val lower = path.lowercase()
        return when {
            lower.endsWith(".kt") || lower.endsWith(".kts") -> "kotlin"
            lower.endsWith(".html") || lower.endsWith(".htm") -> "html"
            lower.endsWith(".css") -> "css"
            lower.endsWith(".js") || lower.endsWith(".mjs") -> "javascript"
            lower.endsWith(".ts") || lower.endsWith(".tsx") -> "typescript"
            lower.endsWith(".json") -> "json"
            lower.endsWith(".yml") || lower.endsWith(".yaml") -> "yaml"
            lower.endsWith(".xml") -> "xml"
            lower.endsWith(".md") -> "markdown"
            lower.endsWith(".py") -> "python"
            lower.endsWith(".dart") -> "dart"
            else -> "text"
        }
    }

    fun generateHeuristicFileSummary(path: String, content: String): String {
        val lines = content.lines()
        val symbolPatterns = listOf(
            Regex("(?:class|interface|object|fun|function|const|export|def|@Composable)\\s+([A-Za-z0-9_]+)"),
            Regex("<title>([^<]+)</title>", RegexOption.IGNORE_CASE)
        )
        val symbols = mutableListOf<String>()
        for (line in lines) {
            for (pattern in symbolPatterns) {
                pattern.find(line)?.groupValues?.getOrNull(1)?.let { name ->
                    if (name.length in 2..36 && name !in symbols) {
                        symbols.add(name)
                    }
                }
            }
            if (symbols.size >= 6) break
        }
        val symbolPart = if (symbols.isNotEmpty()) {
            "Symbols: ${symbols.joinToString(", ")}"
        } else {
            "${lines.size} lines"
        }
        return "$path ($symbolPart)"
    }

    /**
     * Builds a token-optimized context packet instead of dumping the entire repository + chat history.
     * Injects compressed memory summary, relevant/pinned facts, compact 1-line file tree manifest,
     * and full source ONLY for the active file + directly referenced files.
     */
    fun buildContextPacket(
        project: DevProject,
        files: List<ProjectFile>,
        memories: List<ContextMemoryItem>,
        recentMessages: List<AgentMessage>,
        activeFile: ProjectFile?,
        userPrompt: String,
        agentRole: AgentRole,
        mode: InteractionMode
    ): ContextPacket {
        val promptKeywords = userPrompt.lowercase()
            .split(WORD_SPLIT_REGEX)
            .filter { it.length >= 3 }
            .toSet()

        // Calculate naive full-context baseline (all raw files + full chat history)
        val rawFilesTokens = files.sumOf {
            if (it.tokenEstimate > 0L) it.tokenEstimate else estimateTokens(it.content)
        }
        val rawHistoryTokens = recentMessages.sumOf { estimateTokens(it.content) }
        val fullBaselineTokens = (rawFilesTokens + rawHistoryTokens + 320L).coerceAtLeast(1L)

        // Select top memories: all pinned + top keyword-matched unpinned (max 8)
        val rankedMemories = memories.sortedByDescending { mem ->
            val text = "${mem.title} ${mem.fact}".lowercase()
            val keywordHits = promptKeywords.count { kw -> kw in text }
            (if (mem.pinned) 100 else 0) + keywordHits * 15
        }.take(8)

        // Select full files ONLY for activeFile + up to 1 explicitly referenced file
        val selectedFullFiles = linkedSetOf<ProjectFile>()
        if (activeFile != null) selectedFullFiles.add(activeFile)
        files.filter { file ->
            file.id != activeFile?.id && (
                userPrompt.contains(file.path, ignoreCase = true) ||
                    userPrompt.contains(file.path.substringAfterLast('/'), ignoreCase = true)
                )
        }.take(1).forEach { selectedFullFiles.add(it) }
        // If no file is selected and user asks to edit/build UI, include index.html if present
        if (selectedFullFiles.isEmpty()) {
            files.firstOrNull { it.path.equals("index.html", ignoreCase = true) }
                ?.let { selectedFullFiles.add(it) }
        }

        val sb = StringBuilder()
        sb.appendLine("You are VibeCode OS's ${agentRole.label} Agent (${agentRole.specialty}).")
        sb.appendLine("Current mode: ${mode.label} — ${mode.hint}.")
        sb.appendLine("Respond concisely in the user's language (English or Nepali supported).")
        sb.appendLine()
        sb.appendLine("### Project Metadata")
        sb.appendLine("Name: ${project.name} | Platform: ${project.platform.label} | Stack: ${project.techStack}")
        if (project.description.isNotBlank()) {
            sb.appendLine("Goal: ${project.description}")
        }
        if (project.memorySummary.isNotBlank()) {
            sb.appendLine()
            sb.appendLine("### Compressed Project Memory Digest")
            sb.appendLine(project.memorySummary)
        }
        if (project.architectureRules.isNotBlank()) {
            sb.appendLine()
            sb.appendLine("### Persistent Architecture Rules")
            sb.appendLine(project.architectureRules)
        }
        if (rankedMemories.isNotEmpty()) {
            sb.appendLine()
            sb.appendLine("### Relevant Context Memory Facts (${rankedMemories.size}/${memories.size})")
            rankedMemories.forEach { mem ->
                sb.appendLine("- [${mem.categoryEnum.label}] ${mem.title}: ${mem.fact}")
            }
        }
        if (files.isNotEmpty()) {
            sb.appendLine()
            sb.appendLine("### Indexed File Manifest (Summaries Only — Saves Tokens)")
            files.forEach { f ->
                val summary = f.summary.ifBlank { generateHeuristicFileSummary(f.path, f.content) }
                sb.appendLine("- ${f.path} [${f.language}]: $summary")
            }
        }
        if (selectedFullFiles.isNotEmpty()) {
            sb.appendLine()
            sb.appendLine("### Focused Source Files In Scope")
            selectedFullFiles.forEach { f ->
                sb.appendLine("```${f.language}")
                sb.appendLine("// FILE: ${f.path}")
                sb.appendLine(f.content.take(12000))
                sb.appendLine("```")
            }
        }
        sb.appendLine()
        sb.appendLine("### Output Protocol for Live IDE Apply")
        sb.appendLine(
            "Whenever you create or modify a file in AGENT or EDIT mode, format each file as a fenced code block " +
                "whose VERY FIRST LINE inside the fence is `// FILE: relative/path.ext` (or `<!-- FILE: index.html -->` / `# FILE: .github/workflows/android-build.yml`) " +
                "so the VibeCode OS mobile editor can apply it in one tap."
        )

        val systemPrompt = sb.toString()
        // Sliding window: only last 4 messages are re-sent
        val slidingWindowTokens = recentMessages.takeLast(4).sumOf { estimateTokens(it.content) }
        val sentTokens = estimateTokens(systemPrompt) + slidingWindowTokens + estimateTokens(userPrompt)
        val savedTokens = (fullBaselineTokens - sentTokens).coerceAtLeast(0L)
        val savingsPct = if (fullBaselineTokens > 0L) {
            ((savedTokens * 100L) / fullBaselineTokens).toInt().coerceIn(0, 95)
        } else 0

        return ContextPacket(
            systemPrompt = systemPrompt,
            fullRepoTokens = fullBaselineTokens,
            compressedTokens = sentTokens,
            tokensSaved = savedTokens,
            savingsPercent = savingsPct,
            includedFiles = selectedFullFiles.map { it.path },
            includedMemoriesCount = rankedMemories.size
        )
    }

    /**
     * Extracts ready-to-apply file blocks (`// FILE: path`) from Gemini responses.
     */
    fun extractCodeProposals(responseText: String): List<CodeEditProposal> {
        val proposals = mutableListOf<CodeEditProposal>()
        FILE_BLOCK_REGEX.findAll(responseText).forEach { match ->
            val rawLang = match.groupValues[1].trim()
            val rawPath = match.groupValues[2].trim().removePrefix("./")
            val body = match.groupValues[3].trimEnd()
            if (rawPath.isNotBlank() && body.isNotBlank()) {
                val lang = rawLang.ifBlank { inferLanguageFromPath(rawPath) }
                proposals.add(CodeEditProposal(path = rawPath, language = lang, content = body))
            }
        }
        return proposals
    }

    /**
     * Combines project HTML, CSS, and JS files into a single self-contained live mobile preview document
     * with an injected console/error bridge (`window.VibeConsole`) so runtime logs appear in the mobile IDE.
     */
    fun buildLivePreviewHtml(projectName: String, files: List<ProjectFile>): String {
        val htmlFile = files.firstOrNull {
            it.path.equals("index.html", ignoreCase = true) || it.path.endsWith(".html", ignoreCase = true)
        }
        val cssFiles = files.filter { it.path.endsWith(".css", ignoreCase = true) }
        val jsFiles = files.filter {
            it.path.endsWith(".js", ignoreCase = true) && !it.path.contains(".github/")
        }

        val consoleBridgeScript = """
            <script>
            (function() {
              const send = (level, args) => {
                try {
                  const msg = Array.from(args).map(a => typeof a === 'object' ? JSON.stringify(a) : String(a)).join(' ');
                  if (window.VibeBridge && window.VibeBridge.onConsole) {
                    window.VibeBridge.onConsole(level, msg);
                  }
                } catch (e) {}
              };
              const origLog = console.log;
              const origWarn = console.warn;
              const origErr = console.error;
              console.log = function() { send('LOG', arguments); origLog.apply(console, arguments); };
              console.warn = function() { send('WARN', arguments); origWarn.apply(console, arguments); };
              console.error = function() { send('ERROR', arguments); origErr.apply(console, arguments); };
              window.onerror = function(msg, src, line) {
                send('ERROR', [msg + ' (line ' + line + ')']);
                return false;
              };
            })();
            </script>
        """.trimIndent()

        if (htmlFile != null) {
            return runCatching {
                var html = htmlFile.content
                val combinedCss = cssFiles.joinToString("\n") { it.content }
                val combinedJs = jsFiles.joinToString("\n") { it.content }

                // Strip external local links that we inline directly
                html = html.replace(Regex("<link[^>]+href=[\"']\\.?/?styles?\\.css[\"'][^>]*>", RegexOption.IGNORE_CASE), "")
                html = html.replace(Regex("<script[^>]+src=[\"']\\.?/?app\\.js[\"'][^>]*>\\s*</script>", RegexOption.IGNORE_CASE), "")

                val fullBleedMobileReset = """
                    <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no, viewport-fit=cover" />
                    <style id="vibecode-edge-reset">
                      html, body {
                        margin: 0 !important;
                        width: 100% !important;
                        min-height: 100vh !important;
                        overflow-x: hidden !important;
                        box-sizing: border-box !important;
                      }
                    </style>
                """.trimIndent()

                val headInject = buildString {
                    if (!html.contains("name=\"viewport\"", ignoreCase = true) &&
                        !html.contains("name='viewport'", ignoreCase = true)
                    ) {
                        append(fullBleedMobileReset)
                        append("\n")
                    } else {
                        append("<style id=\"vibecode-edge-reset\">html,body{margin:0!important;width:100%!important;min-height:100vh!important;overflow-x:hidden!important;box-sizing:border-box!important;}</style>\n")
                    }
                    append(consoleBridgeScript)
                    if (combinedCss.isNotBlank()) {
                        append("\n<style>\n")
                        append(combinedCss)
                        append("\n</style>")
                    }
                }
                val headCloseIdx = html.indexOf("</head>", ignoreCase = true)
                html = if (headCloseIdx >= 0) {
                    html.substring(0, headCloseIdx) + headInject + "\n" + html.substring(headCloseIdx)
                } else {
                    "$headInject\n$html"
                }

                if (combinedJs.isNotBlank()) {
                    val scriptTag = "<script>\n$combinedJs\n</script>"
                    val bodyCloseIdx = html.indexOf("</body>", ignoreCase = true)
                    html = if (bodyCloseIdx >= 0) {
                        html.substring(0, bodyCloseIdx) + scriptTag + "\n" + html.substring(bodyCloseIdx)
                    } else {
                        "$html\n$scriptTag"
                    }
                }
                html
            }.getOrElse {
                "<!DOCTYPE html><html><body style='background:#0B111E;color:#E2E8F0;font-family:sans-serif;padding:24px'><h3>Preview Render Error</h3><p>${it.localizedMessage.orEmpty()}</p></body></html>"
            }
        }

        // Fallback preview card if project only has Kotlin/API files so preview is never blank
        val fileListHtml = files.joinToString("") { f ->
            "<div class='file'><span>${f.path}</span><small>${f.language}</small></div>"
        }
        return """
            <!DOCTYPE html>
            <html><head><meta name="viewport" content="width=device-width,initial-scale=1">
            $consoleBridgeScript
            <style>
              body{margin:0;padding:24px;font-family:system-ui,sans-serif;background:#0B111E;color:#E2E8F0}
              .card{background:#131C2E;border:1px solid #1E293B;border-radius:16px;padding:20px}
              h2{margin:0 0 8px;color:#22D3EE}
              p{color:#94A3B8;font-size:14px;line-height:1.5}
              .file{display:flex;justify-content:space-between;padding:10px 12px;margin-top:8px;background:#0F172A;border-radius:10px;font-size:13px}
              small{color:#34D399}
            </style></head>
            <body>
              <div class="card">
                <h2>$projectName</h2>
                <p>Add or generate an <code>index.html</code> file via Gemini Agent to run an interactive live mobile app preview here, or trigger GitHub Actions CI to build the native APK.</p>
                $fileListHtml
              </div>
            </body></html>
        """.trimIndent()
    }

    fun defaultAndroidWorkflowYaml(projectName: String): String = """
        name: Android APK Build (${projectName.replace("\"", "")})

        on:
          push:
            branches: [ "main", "master" ]
          workflow_dispatch:

        jobs:
          build-apk:
            runs-on: ubuntu-latest
            steps:
              - name: Checkout repository
                uses: actions/checkout@v4

              - name: Set up JDK 17
                uses: actions/setup-java@v4
                with:
                  java-version: '17'
                  distribution: 'temurin'

              - name: Setup Gradle
                uses: gradle/actions/setup-gradle@v4

              - name: Build Debug APK
                run: |
                  if [ -f "./gradlew" ]; then
                    chmod +x ./gradlew
                    ./gradlew assembleDebug
                  else
                    echo "Gradle wrapper ready to initialize"
                  fi

              - name: Upload Mobile APK Artifact
                uses: actions/upload-artifact@v4
                with:
                  name: ${projectName.lowercase().replace(Regex("[^a-z0-9]+"), "-")}-debug-apk
                  path: app/build/outputs/apk/debug/*.apk
                  if-no-files-found: warn
    """.trimIndent()

    fun starterTemplateFiles(
        projectName: String,
        description: String,
        platformType: PlatformType
    ): List<Triple<String, String, String>> {
        val safeTitle = projectName.replace("<", "").replace(">", "")
        val safeDesc = description.ifBlank { "Interactive mobile application built inside VibeCode OS." }
        val indexHtml = """
            <!DOCTYPE html>
            <html lang="en">
            <head>
              <meta charset="UTF-8" />
              <meta name="viewport" content="width=device-width, initial-scale=1.0" />
              <title>$safeTitle</title>
              <link rel="stylesheet" href="styles.css" />
            </head>
            <body>
              <main class="shell">
                <header class="hero">
                  <span class="pill">${platformType.label}</span>
                  <h1>$safeTitle</h1>
                  <p>$safeDesc</p>
                </header>
                <section class="card">
                  <label for="itemInput">Quick Action</label>
                  <div class="row">
                    <input id="itemInput" placeholder="Add an entry..." />
                    <button id="addBtn">Add</button>
                  </div>
                  <ul id="itemList" class="list"></ul>
                </section>
              </main>
              <script src="app.js"></script>
            </body>
            </html>
        """.trimIndent()

        val stylesCss = """
            * { box-sizing: border-box; }
            body {
              margin: 0; font-family: system-ui, -apple-system, sans-serif;
              background: linear-gradient(160deg, #0E1626 0%, #152136 100%);
              color: #F1F5F9; min-height: 100vh; width: 100%; padding: 14px;
            }
            .shell { width: 100%; max-width: 100%; margin: 0; display: flex; flex-direction: column; gap: 14px; }
            .pill {
              display: inline-block; padding: 4px 12px; border-radius: 999px;
              background: rgba(34, 211, 238, 0.14); color: #22D3EE; font-size: 12px; font-weight: 600;
            }
            h1 { margin: 10px 0 6px; font-size: 26px; }
            p { margin: 0; color: #94A3B8; font-size: 14px; line-height: 1.5; }
            .card {
              background: rgba(19, 28, 46, 0.92); border: 1px solid rgba(51, 65, 85, 0.7);
              border-radius: 18px; padding: 16px;
            }
            label { display: block; font-size: 12px; color: #94A3B8; margin-bottom: 8px; }
            .row { display: flex; gap: 8px; }
            input {
              flex: 1; background: #0B111E; border: 1px solid #334155; color: #F8FAFC;
              border-radius: 12px; padding: 12px; font-size: 14px;
            }
            button {
              background: #22D3EE; color: #0B111E; border: none; border-radius: 12px;
              padding: 0 18px; font-weight: 700; cursor: pointer;
            }
            .list { list-style: none; padding: 0; margin: 14px 0 0; display: flex; flex-direction: column; gap: 8px; }
            .list li {
              display: flex; justify-content: space-between; align-items: center;
              background: #0F172A; padding: 12px; border-radius: 12px; font-size: 14px;
            }
            .del { background: transparent; color: #FB7185; padding: 4px 8px; font-size: 12px; }
        """.trimIndent()

        val appJs = """
            const input = document.getElementById('itemInput');
            const addBtn = document.getElementById('addBtn');
            const list = document.getElementById('itemList');
            const items = ['Welcome to $safeTitle', 'Edit code live & preview instantly'];

            function render() {
              list.innerHTML = '';
              items.forEach((text, index) => {
                const li = document.createElement('li');
                li.innerHTML = '<span>' + text + '</span><button class="del">Remove</button>';
                li.querySelector('.del').onclick = () => {
                  items.splice(index, 1);
                  console.log('Removed item at index ' + index);
                  render();
                };
                list.appendChild(li);
              });
            }

            addBtn.onclick = () => {
              const val = input.value.trim();
              if (!val) return;
              items.unshift(val);
              input.value = '';
              console.log('Added item: ' + val);
              render();
            };

            render();
        """.trimIndent()

        val kotlinScreen = """
            package com.vibecode.generated

            import androidx.compose.foundation.layout.*
            import androidx.compose.material3.*
            import androidx.compose.runtime.*
            import androidx.compose.ui.Modifier
            import androidx.compose.ui.unit.dp

            @Composable
            fun MainAppScreen() {
                var count by remember { mutableIntStateOf(0) }
                Column(modifier = Modifier.fillMaxSize().padding(20.dp)) {
                    Text("$safeTitle", style = MaterialTheme.typography.headlineMedium)
                    Spacer(Modifier.height(8.dp))
                    Text("$safeDesc", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = { count++ }) {
                        Text("Actions triggered: ${'$'}count")
                    }
                }
            }
        """.trimIndent()

        return listOf(
            Triple("index.html", "html", indexHtml),
            Triple("styles.css", "css", stylesCss),
            Triple("app.js", "javascript", appJs),
            Triple("app/src/main/java/MainAppScreen.kt", "kotlin", kotlinScreen),
            Triple(".github/workflows/android-build.yml", "yaml", defaultAndroidWorkflowYaml(safeTitle))
        )
    }
}
