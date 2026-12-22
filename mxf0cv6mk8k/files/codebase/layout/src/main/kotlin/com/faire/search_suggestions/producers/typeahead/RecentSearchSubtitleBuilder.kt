package com.faire.search_suggestions.producers.typeahead

import com.faire.common.DateTimes
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.RequestInformation
import com.faire.core.time.Clock
import com.faire.layout.LayoutSearchSuggestionSettings.SEARCH_SUGGESTIONS_RECENT_SEARCH_SUBTITLE_MAX_DAYS
import com.faire.localization.StringTranslator
import com.faire.proto.data.SearchSuggestionItemMetadata
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.Days
import org.joda.time.LocalDate

private const val DAYS_PER_WEEK = 7
private const val DAYS_PER_MONTH = 30

private const val KEY_SEARCHED_TODAY = "search_suggestions.subtitle.searched_today"
private const val KEY_SEARCHED_DAYS_AGO = "search_suggestions.subtitle.searched_days_ago"
private const val KEY_SEARCHED_WEEKS_AGO = "search_suggestions.subtitle.searched_weeks_ago"
private const val KEY_SEARCHED_MONTHS_AGO = "search_suggestions.subtitle.searched_months_ago"

/** Heterogeneous typeahead only. Counts calendar days in the retailer's time zone. */
@Singleton
internal class RecentSearchSubtitleBuilder @Inject constructor(
    private val stringTranslator: StringTranslator,
    private val settings: Settings,
    private val clock: Clock,
    private val requestInformationProvider: ActionScopedOptional<RequestInformation>,
) {
    fun buildMetadata(lastPerformedAtMillis: Long): SearchSuggestionItemMetadata? {
        if (lastPerformedAtMillis <= 0) return null
        val timeZone = DateTimes.forTimeZoneSafe(requestInformationProvider.getIfInScope()?.timeZone)
        val today = LocalDate(clock.currentTimeMillis(), timeZone)
        val searchedOn = LocalDate(lastPerformedAtMillis, timeZone)
        val daysAgo = Days.daysBetween(searchedOn, today).days.coerceAtLeast(0)
        if (daysAgo > settings.get(SEARCH_SUGGESTIONS_RECENT_SEARCH_SUBTITLE_MAX_DAYS)) return null
        return SuggestionSubtitleMetadataFactory.create(formatSearchedAgo(daysAgo), heterogeneous = true)
    }

    private fun formatSearchedAgo(daysAgo: Int): String {
        return when {
            daysAgo == 0 -> stringTranslator.get(KEY_SEARCHED_TODAY)
            daysAgo < DAYS_PER_WEEK -> stringTranslator.get(KEY_SEARCHED_DAYS_AGO, mapOf("count" to daysAgo))
            daysAgo < DAYS_PER_MONTH ->
                stringTranslator.get(KEY_SEARCHED_WEEKS_AGO, mapOf("count" to daysAgo / DAYS_PER_WEEK))
            else -> stringTranslator.get(KEY_SEARCHED_MONTHS_AGO, mapOf("count" to daysAgo / DAYS_PER_MONTH))
        }
    }
}
