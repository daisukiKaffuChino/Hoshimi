package io.github.daisukikaffuchino.hoshimi.userscript

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.daisukikaffuchino.hoshimi.data.db.entity.ScriptVariableEntity
import io.github.daisukikaffuchino.hoshimi.util.sha256Hex
import io.github.daisukikaffuchino.hoshimi.util.writeAtomicBytes
import io.github.daisukikaffuchino.hoshimi.util.writeAtomicUtf8
import java.io.File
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
        val target = File(scriptsDir, "${sanitize(scriptId)}.user.js")
        target.writeAtomicUtf8(source)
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
            spillFile.writeAtomicUtf8(value)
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
        val target = dependencyFile(url)
        target.writeAtomicBytes(bytes)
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
        File(varsDir, "${"$scriptId\u0000$name".sha256Hex()}.val")

    private fun dependencyFile(url: String): File =
        File(depsDir, url.sha256Hex())

    private fun sanitize(value: String): String =
        value.replace(Regex("[^a-zA-Z0-9_-]"), "_")
}
