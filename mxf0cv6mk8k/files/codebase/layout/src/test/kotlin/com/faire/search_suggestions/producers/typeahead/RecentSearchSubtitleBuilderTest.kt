package com.faire.search_suggestions.producers.typeahead

import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.time.TestClock
import com.faire.layout.LayoutSearchSuggestionSettings.SEARCH_SUGGESTIONS_RECENT_SEARCH_SUBTITLE_MAX_DAYS
import com.faire.localization.StringTranslator
import com.faire.proto.data.SearchSuggestionItemMetadata
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.util.TimeZone

private const val KEY_SEARCHED_TODAY = "search_suggestions.subtitle.searched_today"
private const val KEY_SEARCHED_DAYS_AGO = "search_suggestions.subtitle.searched_days_ago"
private const val KEY_SEARCHED_WEEKS_AGO = "search_suggestions.subtitle.searched_weeks_ago"
private const val KEY_SEARCHED_MONTHS_AGO = "search_suggestions.subtitle.searched_months_ago"
private const val RETAILER_TIME_ZONE = "America/New_York"

@TagProductArea(ProductArea.SEARCH_SUGGESTIONS)
internal class RecentSearchSubtitleBuilderTest {
    private val retailerZone = DateTimeZone.forID(RETAILER_TIME_ZONE)
    private val now = DateTime(2026, 6, 15, 9, 0, retailerZone)

    private val stringTranslator = mockk<StringTranslator>()
    private val settings = mockk<Settings>()
    private val requestInformation = mockk<RequestInformation>()
    private val requestInformationProvider = mockk<ActionScopedOptional<RequestInformation>>()
    private val builder = RecentSearchSubtitleBuilder(
        stringTranslator,
        settings,
        TestClock(now),
        requestInformationProvider,
    )

    @BeforeEach
    fun setUp() {
        every { settings.get(SEARCH_SUGGESTIONS_RECENT_SEARCH_SUBTITLE_MAX_DAYS) } returns 90
        every { requestInformationProvider.getIfInScope() } returns requestInformation
        every { requestInformation.timeZone } returns TimeZone.getTimeZone(RETAILER_TIME_ZONE)
        every { stringTranslator.get(KEY_SEARCHED_TODAY) } returns "Searched today"
        stubPlural(KEY_SEARCHED_DAYS_AGO, "day")
        stubPlural(KEY_SEARCHED_WEEKS_AGO, "week")
        stubPlural(KEY_SEARCHED_MONTHS_AGO, "month")
    }

    @ParameterizedTest
    @CsvSource(
        "0, Searched today",
        "1, Searched 1 day ago",
        "6, Searched 6 days ago",
        "7, Searched 1 week ago",
        "13, Searched 1 week ago",
        "14, Searched 2 weeks ago",
        "29, Searched 4 weeks ago",
        "30, Searched 1 month ago",
        "59, Searched 1 month ago",
        "60, Searched 2 months ago",
        "90, Searched 3 months ago",
        "91,",
    )
    fun `formats calendar days ago rounded down to weeks and months`(daysAgo: Int, expected: String?) {
        val result = builder.buildMetadata(now.minusDays(daysAgo).millis)

        assertThat(result.subtitleContent()).isEqualTo(expected)
    }

    @Test
    fun `respects a lowered max days cutoff`() {
        every { settings.get(SEARCH_SUGGESTIONS_RECENT_SEARCH_SUBTITLE_MAX_DAYS) } returns 30

        assertThat(builder.buildMetadata(now.minusDays(30).millis)).isNotNull()
        assertThat(builder.buildMetadata(now.minusDays(31).millis)).isNull()
    }

    @Test
    fun `omits subtitle when timestamp is missing`() {
        val result = builder.buildMetadata(0L)

        assertThat(result).isNull()
    }

    @Test
    fun `counts calendar days in the retailer time zone`() {
        // Same UTC day as now, but the previous day in New York.
        val lateLastEvening = DateTime(2026, 6, 14, 23, 30, retailerZone)

        val result = builder.buildMetadata(lateLastEvening.millis)

        assertThat(result.subtitleContent()).isEqualTo("Searched 1 day ago")
    }

    @Test
    fun `treats a timestamp slightly in the future as today`() {
        val result = builder.buildMetadata(now.plusMinutes(5).millis)

        assertThat(result.subtitleContent()).isEqualTo("Searched today")
    }

    @Test
    fun `inlines subtitle on desktop`() {
        val result = builder.buildMetadata(now.minusDays(1).millis)

        assertThat(result?.inlineSubtitleOnDesktop).isTrue()
    }

    private fun stubPlural(key: String, unit: String) {
        every { stringTranslator.get(key, any<Map<String, Any>>()) } answers {
            val count = secondArg<Map<String, Any>>()["count"] as Int
            if (count == 1) "Searched 1 $unit ago" else "Searched $count ${unit}s ago"
        }
    }

    private fun SearchSuggestionItemMetadata?.subtitleContent(): String? =
        this?.subtitle?.slateTextSegments?.joinToString("") { it.content.orEmpty() }
}
