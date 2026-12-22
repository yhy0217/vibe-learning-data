package com.faire.shop_integration.link.brand.preorder_sync.date

import com.faire.localization.LocaleKey
import com.faire.shop_integration.link.brand.preorder_sync.PreorderTextNormalizer
import java.time.Month
import java.time.format.TextStyle

internal object PreorderMonthNames {
    private val MONTH_TEXT_STYLES = listOf(
        TextStyle.FULL,
        TextStyle.FULL_STANDALONE,
        TextStyle.SHORT,
        TextStyle.SHORT_STANDALONE,
    )

    /**
     * Month names in every supported language in compact form, meaning lowercased, without accents, and with no spaces
     * or punctuation: "march", "mar", "marz" (März), "marzo", "marca" → MARCH.
     */
    private val monthByCompactName: Map<String, Month> = buildMonthByCompactName()

    fun monthOf(word: String): Month? = monthByCompactName[word]

    private fun buildMonthByCompactName(): Map<String, Month> {
        val monthsByCompactName = mutableMapOf<String, MutableSet<Month>>()
        for (locale in LocaleKey.ALL_LOCALES.map { it.toJavaLocale() }) {
            for (month in Month.entries) {
                for (style in MONTH_TEXT_STYLES) {
                    val compactName = PreorderTextNormalizer.compact(month.getDisplayName(style, locale))
                    if (compactName.isEmpty() || compactName.any { it.isDigit() }) continue
                    monthsByCompactName.getOrPut(compactName) { mutableSetOf() } += month
                }
            }
        }
        return monthsByCompactName
            .filterValues { months -> months.size == 1 }
            .mapValues { (_, months) -> months.single() }
    }
}
