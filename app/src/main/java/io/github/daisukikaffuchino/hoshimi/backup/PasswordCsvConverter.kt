package io.github.daisukikaffuchino.hoshimi.backup

data class PlainPasswordRecord(
    val name: String,
    val url: String,
    val username: String,
    val password: String,
    val note: String = ""
)

/**
 * RFC-4180 standard password CSV (`name,url,username,password,note`) encoder/decoder
 * compatible with Chrome, Firefox, Bitwarden, and KeePass password CSV interop.
 */
object PasswordCsvConverter {

    private const val HEADER = "name,url,username,password,note"

    fun exportToCsv(records: List<PlainPasswordRecord>): String {
        val sb = StringBuilder()
        sb.appendLine(HEADER)
        for (record in records) {
            sb.append(escapeField(record.name)).append(',')
                .append(escapeField(record.url)).append(',')
                .append(escapeField(record.username)).append(',')
                .append(escapeField(record.password)).append(',')
                .append(escapeField(record.note))
                .appendLine()
        }
        return sb.toString()
    }

    fun parseFromCsv(rawCsv: String): List<PlainPasswordRecord> {
        val cleaned = rawCsv.removePrefix("\uFEFF")
        val rows = parseCsvRows(cleaned)
        if (rows.isEmpty()) return emptyList()

        val firstRowLower = rows.first().map { it.trim().lowercase() }
        val hasHeader = firstRowLower.contains("username") || firstRowLower.contains("password") || firstRowLower.contains("url")

        val nameIdx: Int
        val urlIdx: Int
        val userIdx: Int
        val passIdx: Int
        val noteIdx: Int
        val dataStart: Int

        if (hasHeader) {
            nameIdx = firstRowLower.indexOfFirst { it == "name" || it == "title" }
            urlIdx = firstRowLower.indexOfFirst { it == "url" || it == "origin" || it == "website" }
            userIdx = firstRowLower.indexOfFirst { it == "username" || it == "user" || it == "login" }
            passIdx = firstRowLower.indexOfFirst { it == "password" || it == "pass" }
            noteIdx = firstRowLower.indexOfFirst { it == "note" || it == "notes" }
            dataStart = 1
        } else {
            nameIdx = 0
            urlIdx = 1
            userIdx = 2
            passIdx = 3
            noteIdx = 4
            dataStart = 0
        }

        val out = ArrayList<PlainPasswordRecord>()
        for (i in dataStart until rows.size) {
            val row = rows[i]
            val url = row.getOrNull(urlIdx)?.trim().orEmpty()
            val username = row.getOrNull(userIdx)?.trim().orEmpty()
            val password = row.getOrNull(passIdx).orEmpty()
            if (url.isEmpty() || username.isEmpty() || password.isEmpty()) continue
            val name = row.getOrNull(nameIdx)?.trim().orEmpty().ifBlank { url }
            val note = row.getOrNull(noteIdx)?.trim().orEmpty()
            out += PlainPasswordRecord(
                name = name,
                url = url,
                username = username,
                password = password,
                note = note
            )
        }
        return out
    }

    private fun escapeField(value: String): String {
        val needsQuoting = value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }
        if (!needsQuoting) return value
        return "\"${value.replace("\"", "\"\"")}\""
    }

    private fun parseCsvRows(input: String): List<List<String>> {
        val rows = ArrayList<List<String>>()
        var currentRow = ArrayList<String>()
        val field = StringBuilder()
        var inQuotes = false
        var i = 0

        while (i < input.length) {
            val ch = input[i]
            if (inQuotes) {
                if (ch == '"') {
                    if (i + 1 < input.length && input[i + 1] == '"') {
                        field.append('"')
                        i += 2
                        continue
                    } else {
                        inQuotes = false
                    }
                } else {
                    field.append(ch)
                }
            } else {
                when (ch) {
                    '"' -> inQuotes = true
                    ',' -> {
                        currentRow.add(field.toString())
                        field.setLength(0)
                    }
                    '\r' -> {
                        if (i + 1 < input.length && input[i + 1] == '\n') i++
                        currentRow.add(field.toString())
                        field.setLength(0)
                        if (currentRow.any { it.isNotEmpty() }) rows.add(currentRow)
                        currentRow = ArrayList()
                    }
                    '\n' -> {
                        currentRow.add(field.toString())
                        field.setLength(0)
                        if (currentRow.any { it.isNotEmpty() }) rows.add(currentRow)
                        currentRow = ArrayList()
                    }
                    else -> field.append(ch)
                }
            }
            i++
        }
        if (field.isNotEmpty() || currentRow.isNotEmpty()) {
            currentRow.add(field.toString())
            if (currentRow.any { it.isNotEmpty() }) rows.add(currentRow)
        }
        return rows
    }
}
