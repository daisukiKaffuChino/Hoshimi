package io.github.daisukikaffuchino.hoshimi.settings

/**
 * Full-text search and target row locator over declarative [SettingRow] models.
 * Filters non-header items by keywords and resolves exact list positions for
 * `RecyclerView.smoothScrollToPosition()` + highlight animation.
 */
object SettingsSearchLocator {

    data class SearchHit(
        val rowId: String,
        val title: String,
        val summary: String,
        val positionInFullList: Int
    )

    fun search(allRows: List<SettingRow>, rawQuery: String): List<SearchHit> {
        val tokens = rawQuery.trim().lowercase()
            .split(Regex("\\s+"))
            .filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return emptyList()

        val hits = ArrayList<SearchHit>()
        allRows.forEachIndexed { index, row ->
            if (row is SettingRow.Header ||
                row is SettingRow.BrandHeroRow ||
                row is SettingRow.AdBlockStatsRow ||
                row is SettingRow.GleaningRow
            ) return@forEachIndexed
            val (title, summary) = extractText(row)
            val haystack = "$title $summary ${row.id}".lowercase()
            if (tokens.all { haystack.contains(it) }) {
                hits += SearchHit(
                    rowId = row.id,
                    title = title,
                    summary = summary,
                    positionInFullList = index
                )
            }
        }
        return hits
    }

    fun filterRowsForQuery(allRows: List<SettingRow>, rawQuery: String): List<SettingRow> {
        val query = rawQuery.trim()
        if (query.isEmpty()) return allRows
        val hitIds = search(allRows, query).mapTo(HashSet()) { it.rowId }
        return allRows.filter { it !is SettingRow.Header && it.id in hitIds }
    }

    fun findPositionById(allRows: List<SettingRow>, rowId: String): Int =
        allRows.indexOfFirst { it.id == rowId }

    private fun extractText(row: SettingRow): Pair<String, String> = when (row) {
        is SettingRow.Header -> row.title to ""
        is SettingRow.BrandHeroRow -> row.title to row.versionText
        is SettingRow.AdBlockStatsRow -> "" to ""
        is SettingRow.GleaningRow -> row.content to row.source
        is SettingRow.SwitchRow -> row.title to row.summary
        is SettingRow.ActionRow -> row.title to row.summary
        is SettingRow.SingleChoiceRow -> row.title to "${row.currentLabel} ${row.options.joinToString(" ")}"
        is SettingRow.SliderRow -> row.title to "${row.value}${row.unitSuffix}"
    }
}
