import java.io.ByteArrayOutputStream
import java.util.Properties
import javax.inject.Inject
import org.gradle.process.ExecOperations

// Only explicit delivery tasks can change a version or contact the Git remote.
class VersionEntrega(val name: String, val code: Int) {
    fun next(base: String?, kind: String?): VersionEntrega {
        require(name == base) { "Indica -PbhmDesde=$name. Revisa si ya se incrementó." }
        val parts = name.split('.').map { it.toInt() }
        require(parts.size == 3 && parts.all { it >= 0 } && code > 0)
        val (major, minor, patch) = parts
        val next = when (kind) {
            "patch" -> "$major.$minor.${Math.incrementExact(patch)}"
            "minor" -> "$major.${Math.incrementExact(minor)}.0"
            "major" -> "${Math.incrementExact(major)}.0.0"
            else -> error("Indica -PbhmCambio=patch, minor o major")
        }
        return VersionEntrega(next, Math.incrementExact(code))
    }
}

tasks.register("verificarVersionado") {
    group = "verification"
    doLast {
        val v = VersionEntrega("6.11.5", 6115)
        for ((kind, expected) in mapOf("patch" to "6.11.6", "minor" to "6.12.0", "major" to "7.0.0")) {
            val next = v.next(v.name, kind)
            check(next.name == expected && next.code == v.code + 1)
            check(runCatching { next.next(v.name, kind) }.isFailure)
        }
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

abstract class EntregaGit @Inject constructor(private val processes: ExecOperations) : DefaultTask() {
    @get:Internal abstract val root: DirectoryProperty
    @get:Input abstract val simulate: Property<Boolean>
    @get:Input @get:Optional abstract val bundle: Property<String>
    @get:Input @get:Optional abstract val revision: Property<String>

    private fun gitBytes(dir: File, vararg args: String): ByteArray {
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

    private fun git(dir: File, vararg args: String) = gitBytes(dir, *args).toString(Charsets.UTF_8).trim()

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
        git(source, "push", "--no-follow-tags", remote, "$sha:$ref")
        val actual = git(source, "ls-remote", "--exit-code", "--heads", remote, ref)
        check(actual == "$sha\t$ref") { "No se pudo confirmar la publicación en $ref" }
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
    dependsOn("verificarVersionado", "assembleDevDebug", "assembleStagingDebug", "testDevDebugUnitTest", "testStagingDebugUnitTest",
        "assembleDevDebugAndroidTest", "assembleStagingDebugAndroidTest")
}
