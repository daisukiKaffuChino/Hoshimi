package io.github.daisukikaffuchino.hoshimi.settings

import androidx.annotation.DrawableRes

/**
 * Declarative row model powering Hoshimi's self-built settings UI (`RecyclerView` + `ListAdapter`).
 * Zero `androidx.preference` dependency.
 */
sealed interface SettingRow {
    val id: String
    val title: String

    data class Header(
        override val id: String,
        override val title: String
    ) : SettingRow

    data class BrandHeroRow(
        override val id: String,
        override val title: String,
        val subtitle: String,
        val versionText: String
    ) : SettingRow

    data class AdBlockStatsRow(
        override val id: String,
        val totalBlocked: Long,
        val savedBytesLabel: String,
        val networkRuleCount: Int,
        val cosmeticRuleCount: Int,
        val exceptionRuleCount: Int,
        val sessionBlockedCount: Int
    ) : SettingRow {
        override val title: String get() = ""
    }

    data class GleaningRow(
        override val id: String,
        val content: String,
        val source: String,
        val onClick: () -> Unit
    ) : SettingRow {
        override val title: String get() = content

        override fun equals(other: Any?): Boolean =
            other is GleaningRow && id == other.id && content == other.content && source == other.source

        override fun hashCode(): Int {
            var r = id.hashCode()
            r = 31 * r + content.hashCode()
            r = 31 * r + source.hashCode()
            return r
        }
    }

    data class SwitchRow(
        override val id: String,
        override val title: String,
        val summary: String = "",
        val checked: Boolean,
        val onToggle: (Boolean) -> Unit,
        val enabled: Boolean = true,
        val onRowClick: (() -> Unit)? = null,
        val onLongClick: (() -> Unit)? = null
    ) : SettingRow {
        override fun equals(other: Any?): Boolean =
            other is SwitchRow && id == other.id && title == other.title &&
                summary == other.summary && checked == other.checked && enabled == other.enabled &&
                (onRowClick != null) == (other.onRowClick != null) &&
                (onLongClick != null) == (other.onLongClick != null)

        override fun hashCode(): Int {
            var r = id.hashCode()
            r = 31 * r + title.hashCode()
            r = 31 * r + summary.hashCode()
            r = 31 * r + checked.hashCode()
            r = 31 * r + enabled.hashCode()
            r = 31 * r + (if (onRowClick != null) 1 else 0)
            r = 31 * r + (if (onLongClick != null) 1 else 0)
            return r
        }
    }

    data class ActionRow(
        override val id: String,
        override val title: String,
        val summary: String = "",
        val onClick: () -> Unit,
        @param:DrawableRes val iconRes: Int? = null,
        val showChevron: Boolean = false,
        val tintIcon: Boolean = true,
        val isAvatarIcon: Boolean = false,
        val trailingSwatchColor: Int? = null,
        val clickable: Boolean = true,
        val enabled: Boolean = true,
        val summaryMaxLines: Int = 3,
        val summaryMonospace: Boolean = false
    ) : SettingRow {
        override fun equals(other: Any?): Boolean =
            other is ActionRow && id == other.id && title == other.title &&
                summary == other.summary && iconRes == other.iconRes &&
                showChevron == other.showChevron && tintIcon == other.tintIcon &&
                isAvatarIcon == other.isAvatarIcon &&
                trailingSwatchColor == other.trailingSwatchColor &&
                clickable == other.clickable &&
                enabled == other.enabled &&
                summaryMaxLines == other.summaryMaxLines &&
                summaryMonospace == other.summaryMonospace

        override fun hashCode(): Int {
            var r = id.hashCode()
            r = 31 * r + title.hashCode()
            r = 31 * r + summary.hashCode()
            r = 31 * r + (iconRes ?: 0)
            r = 31 * r + showChevron.hashCode()
            r = 31 * r + tintIcon.hashCode()
            r = 31 * r + isAvatarIcon.hashCode()
            r = 31 * r + (trailingSwatchColor ?: 0)
            r = 31 * r + clickable.hashCode()
            r = 31 * r + enabled.hashCode()
            r = 31 * r + summaryMaxLines
            r = 31 * r + summaryMonospace.hashCode()
            return r
        }
    }

    data class SingleChoiceRow(
        override val id: String,
        override val title: String,
        val currentLabel: String,
        val options: List<String>,
        val selectedIndex: Int,
        val onSelected: (Int) -> Unit,
        val enabled: Boolean = true
    ) : SettingRow {
        override fun equals(other: Any?): Boolean =
            other is SingleChoiceRow && id == other.id && title == other.title &&
                currentLabel == other.currentLabel && options == other.options &&
                selectedIndex == other.selectedIndex && enabled == other.enabled

        override fun hashCode(): Int {
            var r = id.hashCode()
            r = 31 * r + title.hashCode()
            r = 31 * r + currentLabel.hashCode()
            r = 31 * r + options.hashCode()
            r = 31 * r + selectedIndex
            r = 31 * r + enabled.hashCode()
            return r
        }
    }

    data class SliderRow(
        override val id: String,
        override val title: String,
        val value: Int,
        val min: Int,
        val max: Int,
        val step: Int = 5,
        val unitSuffix: String = "%",
        val onCommitted: (Int) -> Unit,
        val enabled: Boolean = true
    ) : SettingRow {
        override fun equals(other: Any?): Boolean =
            other is SliderRow && id == other.id && title == other.title &&
                value == other.value && min == other.min && max == other.max &&
                step == other.step && unitSuffix == other.unitSuffix && enabled == other.enabled

        override fun hashCode(): Int {
            var r = id.hashCode()
            r = 31 * r + title.hashCode()
            r = 31 * r + value
            r = 31 * r + min
            r = 31 * r + max
            r = 31 * r + step
            r = 31 * r + unitSuffix.hashCode()
            r = 31 * r + enabled.hashCode()
            return r
        }
    }
}
