package io.github.daisukikaffuchino.hoshimi.userscript

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.daisukikaffuchino.hoshimi.data.db.entity.ScriptVariableEntity
import java.io.File
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Private file storage for UserScript source files (`files/scripts/<script_id>.user.js`),
 * >64 KB `GM_setValue` payloads (`files/script_vars/<hash>.val`), and cached `@require`/`@resource`
 * payloads (`files/script_deps/<hash>`). Keeps Room rows strictly below SQLite's 2 MB CursorWindow limit.
 */
@Singleton
class UserScriptStorage @Inject constructor(
    @ApplicationContext context: Context
) {
    private val scriptsDir = File(context.filesDir, "scripts")
    private val varsDir = File(context.filesDir, "script_vars")
    private val depsDir = File(context.filesDir, "script_deps")

    fun writeScriptSource(scriptId: String, source: String): String {
        if (!scriptsDir.exists()) scriptsDir.mkdirs()
        val target = File(scriptsDir, "${sanitize(scriptId)}.user.js")
        writeAtomicText(target, source)
        return target.absolutePath
    }

    fun readScriptSource(contentPath: String): String {
        val file = File(contentPath)
        return if (file.isFile) runCatching { file.readText(Charsets.UTF_8) }.getOrDefault("") else ""
    }

    fun deleteScriptSource(contentPath: String?) {
        if (!contentPath.isNullOrBlank()) {
            runCatching { File(contentPath).delete() }
        }
    }

    /**
     * Splits a script variable value according to the 64 KB Room inline limit:
     * - `<= 64 KB` -> `(inlineValue, null)` (and deletes any stale spill file)
     * - `> 64 KB` -> `(null, filePath)`
     */
    fun prepareVariableForDb(scriptId: String, name: String, value: String): Pair<String?, String?> {
        val spillFile = variableSpillFile(scriptId, name)
        val byteLen = value.toByteArray(Charsets.UTF_8).size
        return if (byteLen <= ScriptVariableEntity.INLINE_VALUE_LIMIT_BYTES) {
            if (spillFile.exists()) runCatching { spillFile.delete() }
            value to null
        } else {
            if (!varsDir.exists()) varsDir.mkdirs()
            writeAtomicText(spillFile, value)
            null to spillFile.absolutePath
        }
    }

    fun readVariableValue(entity: ScriptVariableEntity): String? {
        if (entity.value != null) return entity.value
        val path = entity.valueFilePath ?: return null
        val file = File(path)
        return if (file.isFile) runCatching { file.readText(Charsets.UTF_8) }.getOrNull() else null
    }

    fun deleteVariableFile(scriptId: String, name: String) {
        runCatching { variableSpillFile(scriptId, name).delete() }
    }

    fun deleteAllVariableFiles(paths: List<String?>) {
        paths.forEach { path ->
            if (!path.isNullOrBlank()) runCatching { File(path).delete() }
        }
    }

    fun writeCachedDependency(url: String, bytes: ByteArray): File {
        if (!depsDir.exists()) depsDir.mkdirs()
        val target = dependencyFile(url)
        val tmp = File(depsDir, "${target.name}.tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
        return target
    }

    fun readCachedDependencyText(url: String): String? {
        val file = dependencyFile(url)
        return if (file.isFile) runCatching { file.readText(Charsets.UTF_8) }.getOrNull() else null
    }

    fun readCachedDependencyBytes(url: String): ByteArray? {
        val file = dependencyFile(url)
        return if (file.isFile) runCatching { file.readBytes() }.getOrNull() else null
    }

    private fun variableSpillFile(scriptId: String, name: String): File =
        File(varsDir, "${sha256("$scriptId\u0000$name")}.val")

    private fun dependencyFile(url: String): File =
        File(depsDir, sha256(url))

    private fun writeAtomicText(target: File, text: String) {
        val tmp = File(target.parentFile, "${target.name}.tmp")
        tmp.writeText(text, Charsets.UTF_8)
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
    }

    private fun sanitize(value: String): String =
        value.replace(Regex("[^a-zA-Z0-9_-]"), "_")

    private fun sha256(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(digest.size * 2)
        for (b in digest) sb.append("%02x".format(b.toInt() and 0xFF))
        return sb.toString()
    }
}
