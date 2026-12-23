
import java.io.ByteArrayOutputStream
import java.util.Properties

// Only explicit delivery tasks can change a version or contact the Git remote.
class VersionEntrega(val name: String, val code: Int = codeFor(name)) {
    companion object {
        fun codeFor(name: String): Int {
            require(name.matches(Regex("(0|[1-9][0-9]*)[.](0|[1-9][0-9]?)[.](0|[1-9][0-9]?)"))) {
                "Versión inválida $name. Usa mayor.menor.parche con menor y parche de 0 a 99."
            }
            val (major, minor, patch) = name.split('.').map { it.toInt() }
            val result = major * 10_000L + minor * 100 + patch
            require(result in 1L..2_100_000_000L) { "Código Android fuera de rango para $name" }
            return result.toInt()
        }
    }
    private val expectedCode = codeFor(name)

    fun verify() {
        require(code == expectedCode) { "Para $name se exige versionCode=$expectedCode, recibido $code." }
    }

    fun next(base: String?, kind: String?): VersionEntrega {
        require(name == base) { "Indica -PbhmDesde=$name. Revisa si ya se incrementó." }
        if (kind == "codigo") {
            require(code in 1 until expectedCode) { "Solo se permite corregir un código inferior al calculado." }
            return VersionEntrega(name, expectedCode)
        }
        verify()
        val (major, minor, patch) = name.split('.').map { it.toInt() }
        val next = when (kind) {
            "patch" -> "$major.$minor.${patch + 1}"
            "minor" -> "$major.${minor + 1}.0"
            "major" -> "${major + 1}.0.0"
            else -> error("Indica -PbhmCambio=patch, minor o major")
        }
        return VersionEntrega(next).also { require(it.code > code) }
    }
}

val versionLocal = Properties().apply {
    load(providers.fileContents(layout.projectDirectory.file("version.properties")).asText.get().reader())
}
val actual = VersionEntrega(versionLocal.getProperty("versionName"), versionLocal.getProperty("versionCode").toInt())
val soloCorreccion = providers.gradleProperty("bhmCambio").orNull == "codigo" &&
    gradle.startParameter.taskNames == listOf(":app:prepararVersion")
if (!soloCorreccion) actual.verify()
providers.gradleProperty("bhmVersionName").orNull?.let { name ->
    val candidate = VersionEntrega(name, providers.gradleProperty("bhmVersionCode").get().toInt())
    candidate.verify()
    require(candidate.code > actual.code) { "La versión candidata debe ser posterior a ${actual.name}" }
}

tasks.register("verificarVersionado") {
    group = "verification"
    doLast {
        val v = VersionEntrega("6.11.13", 61113)
        for ((kind, expected) in mapOf("patch" to ("6.11.14" to 61114), "minor" to ("6.12.0" to 61200), "major" to ("7.0.0" to 70000))) {
            val next = v.next(v.name, kind)
            check(next.name == expected.first && next.code == expected.second)
            check(runCatching { next.next(v.name, kind) }.isFailure)
        }
        val old = VersionEntrega("6.11.14", 61113)
        check(runCatching { old.verify() }.isFailure)
        check(old.next(old.name, "codigo").code == 61114)
        check(runCatching { v.next(v.name, "codigo") }.isFailure)
        check(VersionEntrega("6.1.9").next("6.1.9", "patch").code == 60110)
        check(runCatching { VersionEntrega("6.11.99").next("6.11.99", "patch") }.isFailure)
        check(runCatching { VersionEntrega("6.99.0").next("6.99.0", "minor") }.isFailure)
        check(runCatching { v.next(v.name, "other") }.isFailure)
        check(runCatching { v.next(null, "patch") }.isFailure)
    }
}

tasks.register("prepararVersion") {
    group = "publishing"
    description = "Incrementa la versión desde una base explícita para la siguiente compilación."
    dependsOn("verificarVersionado")
    val versionFile = layout.projectDirectory.file("version.properties")
    val fromVersion = providers.gradleProperty("bhmDesde")
    val changeKind = providers.gradleProperty("bhmCambio")
    doLast {
        val file = versionFile.asFile
        val p = Properties().apply { file.reader().use { load(it) } }
        val current = VersionEntrega(p.getProperty("versionName"), p.getProperty("versionCode").toInt())
        val next = current.next(fromVersion.orNull, changeKind.orNull)
        val updated = file.readText()
            .replace("versionName=${current.name}", "versionName=${next.name}")
            .replace("versionCode=${current.code}", "versionCode=${next.code}")
        val parsed = Properties().apply { updated.reader().use { load(it) } }
        check(parsed.getProperty("versionName") == next.name && parsed.getProperty("versionCode") == next.code.toString())
        val temp = kotlin.io.path.createTempFile(file.parentFile.toPath(), "version-", ".tmp")
        try {
            java.nio.file.Files.writeString(temp, updated)
            java.nio.file.Files.move(temp, file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                java.nio.file.StandardCopyOption.ATOMIC_MOVE)
        } finally {
            java.nio.file.Files.deleteIfExists(temp)
        }
        logger.lifecycle("Versión preparada para la siguiente compilación: ${current.name} → ${next.name} (${next.code})")
    }
}

abstract class GitLocal : DefaultTask() {
    @get:Inject abstract val processes: ExecOperations
    @get:Internal abstract val root: DirectoryProperty

    protected fun gitBytes(dir: File, vararg args: String): ByteArray {
        val output = ByteArrayOutputStream()
        processes.exec {
            workingDir(dir)
            executable("git")
            args(*args)
            environment("GIT_TERMINAL_PROMPT", "0")
            standardOutput = output
        }
        return output.toByteArray()
    }

    protected fun git(dir: File, vararg args: String) = gitBytes(dir, *args).toString(Charsets.UTF_8).trim()

    protected fun report(work: File) {
        val summary = work.resolve("app/build/reports/entrega/git.txt")
        summary.parentFile.mkdirs()
        summary.writeText(listOf(
            git(work, "status", "--short", "--branch", "--untracked-files=all"),
            git(work, "log", "-2", "--format=%H %s"),
            git(work, "rev-parse", "@{upstream}"),
            git(work, "diff", "--stat", "HEAD", "--")
        ).joinToString("\n"))
    }
}

abstract class RevisionGit : GitLocal() {
    @TaskAction fun review() {
        val work = root.get().asFile
        report(work)
        work.resolve("app/build/reports/entrega/cambios.diff").writeBytes(
            gitBytes(work, "diff", "--no-ext-diff", "--no-textconv", "HEAD", "--", "app/src", "app/version.properties",
                "app/build.gradle.kts", "AGENTS.md", "build-logic/src", "docs", "scripts/nueva-version-gui.py")
        )
    }
}

tasks.register<RevisionGit>("revisarEntregaGit") {
    group = "verification"
    description = "Genera el estado y el diff local para revisar la entrega antes de confirmarla."
    root.set(rootProject.layout.projectDirectory)
}

abstract class ConfirmacionGit : GitLocal() {
    @get:Input abstract val base: Property<String>
    @get:Input abstract val branch: Property<String>
    @get:Input abstract val files: Property<String>
    @get:Input abstract val title: Property<String>

    @TaskAction fun commit() {
        val work = root.get().asFile
        require(git(work, "branch", "--show-current") == branch.get() && branch.get().isNotBlank())
        require(git(work, "rev-parse", "HEAD") == base.get()) { "La base cambió. Revisa la entrega." }
        val paths = files.get().split(',')
        val changed = gitBytes(work, "ls-files", "-z", "--modified", "--others", "--exclude-standard")
            .toString(Charsets.UTF_8).split('\u0000').filter(String::isNotEmpty).toSet()
        val staged = gitBytes(work, "diff", "--cached", "--name-only", "-z").toString(Charsets.UTF_8)
            .split('\u0000').filter(String::isNotEmpty).toSet()
        require(staged.isEmpty() || staged == paths.toSet()) { "Hay otros cambios preparados en el índice" }
        require(paths.isNotEmpty() && paths.all { it in changed || it in staged }) { "Revisa la lista de archivos de la entrega" }
        for (path in paths) {
            require(path == "AGENTS.md" || path == "app/version.properties" || path == "app/build.gradle.kts" ||
                path.startsWith("app/src/") || path.startsWith("build-logic/src/") ||
                path.startsWith("docs/") || path.startsWith("scripts/"))
            require(path.substringAfterLast('.') in setOf("md", "kt", "kts", "java", "xml", "py", "ps1") ||
                path == "app/version.properties")
            require(!java.nio.file.Files.isSymbolicLink(work.resolve(path).toPath()))
        }
        val message = title.get().replace('_', ' ')
        require(message.isNotBlank() && message.lines().size == 1)
        git(work, "--literal-pathspecs", "add", "--", *paths.toTypedArray())
        git(work, "diff", "--cached", "--check")
        git(work, "--literal-pathspecs", "commit", "--only", "-m", message, "--", *paths.toTypedArray())
        report(work)
    }
}

val checksEntrega = listOf("verificarVersionado", "assembleDevDebug", "assembleStagingDebug",
    "testDevDebugUnitTest", "testStagingDebugUnitTest", "assembleDevDebugAndroidTest", "assembleStagingDebugAndroidTest")

tasks.register<ConfirmacionGit>("confirmarCambioGit") {
    group = "publishing"
    description = "Confirma exclusivamente los archivos revisados sobre la rama y el SHA indicados."
    root.set(rootProject.layout.projectDirectory)
    base.set(providers.gradleProperty("bhmBaseGit"))
    branch.set(providers.gradleProperty("bhmRamaGit"))
    files.set(providers.gradleProperty("bhmArchivosGit"))
    title.set(providers.gradleProperty("bhmMensajeGit"))
    dependsOn(checksEntrega)
}

abstract class EntregaGit : GitLocal() {
    @get:Input abstract val simulate: Property<Boolean>
    @get:Input @get:Optional abstract val bundle: Property<String>
    @get:Input @get:Optional abstract val revision: Property<String>

    private fun verifyWorkspace(stage: File, work: File, sha: String) {
        val tree = "--work-tree=${work.absolutePath}"
        git(stage, tree, "read-tree", sha)
        val names = gitBytes(stage, tree, "diff", "--name-only", "--no-ext-diff", "-z", sha, "--")
        val changed = names.toString(Charsets.UTF_8).split('\u0000').filter { it.isNotEmpty() }
        // Git for Windows may report line-ending differences after loading a bare index.
        for (name in changed) {
            val file = work.resolve(name)
            require(file.isFile && !java.nio.file.Files.isSymbolicLink(file.toPath())) { "Revisa $name" }
            val saved = gitBytes(stage, "cat-file", "blob", "$sha:$name")
            val actual = file.readBytes()
            if (actual.contentEquals(saved)) continue
            fun text(bytes: ByteArray): String {
                val value = bytes.toString(Charsets.UTF_8)
                require('\u0000' !in value && value.toByteArray().contentEquals(bytes)) { "Binario distinto: $name" }
                return value.replace("\r\n", "\n")
            }
            require(text(actual) == text(saved)) { "El archivo probado difiere del commit: $name" }
        }
    }

    @TaskAction fun publish() {
        val work = root.get().asFile
        val remote = "https://github.com/CabgonDev/BlackHawkMaintenance.git"
        require(git(work, "remote", "get-url", "--push", "--all", "origin") == remote)
        val ref = git(work, "symbolic-ref", "HEAD")
        require(ref.startsWith("refs/heads/"))
        if (simulate.get()) {
            git(work, "push", "--dry-run", "--no-follow-tags", remote, "HEAD:$ref")
            logger.lifecycle("Git aceptó la simulación para $ref")
            return
        }
        val sha = revision.orNull ?: error("Indica el SHA completo mediante -PbhmGitCommit")
        require(sha.matches(Regex("[0-9a-f]{40}")))
        val source = if (bundle.isPresent) {
            // A verified bundle can be published without replacing a developer's branch or index.
            val name = bundle.get()
            require(name.matches(Regex("[a-zA-Z0-9_-][a-zA-Z0-9_.-]*[.]bundle"))) { "Nombre de archivo Git inválido" }
            val input = work.resolve("migration_artifacts/$name")
            require(input.isFile)
            val stage = kotlin.io.path.createTempDirectory(temporaryDir.toPath(), "publication-").toFile()
            git(work, "clone", "--bare", "--shared", "--single-branch", "--no-tags", "--quiet", ".", stage.absolutePath)
            git(stage, "bundle", "verify", input.absolutePath)
            git(stage, "fetch", "--no-tags", input.absolutePath, ref)
            require(git(stage, "rev-parse", "FETCH_HEAD") == sha)
            git(stage, "merge-base", "--is-ancestor", "HEAD", sha)
            // Compare every tracked file in the snapshot against the tree that was tested.
            verifyWorkspace(stage, work, sha)
            stage
        } else {
            require(git(work, "rev-parse", "HEAD") == sha)
            git(work, "diff", "--quiet", "HEAD", "--")
            work
        }
        val props = work.resolve("app/version.properties").readText().trim()
        require(git(source, "show", "$sha:app/version.properties").lines() == props.lines())
        val history = git(source, "show", "$sha:docs/REGISTRO_VERSIONES.md")
        val version = Properties().apply { props.reader().use { load(it) } }
        val name = version.getProperty("versionName")
        val code = version.getProperty("versionCode")
        val record = history.lineSequence().first { it.startsWith("| `$name` | `$code` |") }
        val previous = git(source, "rev-parse", "$sha^")
        require(record.contains("/commit/$previous)")) { "El registro debe enlazar el commit de la entrega" }
        if (source == work) {
            require(git(work, "status", "--porcelain", "--untracked-files=no").isEmpty())
            git(work, "push", "--no-follow-tags", "--set-upstream", "origin", "HEAD:$ref")
            check(git(work, "rev-parse", "@{upstream}") == sha)
            check(git(work, "rev-parse", "HEAD") == sha)
            git(work, "diff", "--quiet", "HEAD", "--")
            report(work)
        } else {
            git(source, "push", "--no-follow-tags", remote, "$sha:$ref")
        }
        val actual = git(source, "ls-remote", "--exit-code", "--heads", remote, ref)
        check(actual == "$sha\t$ref") { "No se pudo confirmar la publicación en $ref" }
        work.resolve("app/build/reports/entrega/remoto.txt").apply {
            parentFile.mkdirs()
            writeText(actual)
        }
        logger.lifecycle("Publicación verificada: $ref $sha")
        if (source != work) source.deleteRecursively()
    }
}

tasks.register<EntregaGit>("verificarAccesoGit") {
    group = "verification"
    description = "Comprueba el permiso de publicación con Git nativo sin enviar cambios."
    root.set(rootProject.layout.projectDirectory)
    simulate.set(true)
}

tasks.register<EntregaGit>("publicarCambioGit") {
    group = "publishing"
    description = "Prueba las variantes de depuración y publica el cambio registrado en la rama activa."
    root.set(rootProject.layout.projectDirectory)
    simulate.set(false)
    revision.set(providers.gradleProperty("bhmGitCommit"))
    bundle.set(providers.gradleProperty("bhmGitBundle"))
    dependsOn(checksEntrega)
}
