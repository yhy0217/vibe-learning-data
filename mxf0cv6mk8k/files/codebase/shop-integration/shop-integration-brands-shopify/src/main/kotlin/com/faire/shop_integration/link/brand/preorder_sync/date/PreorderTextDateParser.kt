package com.faire.shop_integration.link.brand.preorder_sync.date

import com.faire.shop_integration.link.brand.preorder_sync.KeywordMatch
import com.faire.shop_integration.link.brand.preorder_sync.PreorderKeywordMatcher
import com.faire.shop_integration.link.brand.preorder_sync.PreorderTextNormalizer
import com.faire.shop_integration.link.brand.preorder_sync.date.pattern.DatePatternIssue
import java.time.LocalDate

/** The ship window and order deadline read from one field, and why every other date in it was not used. */
internal data class ParsedTextDates(
    val shipWindow: ParsedPreorderShipWindow?,
    val orderDeadline: ParsedPreorderDeadlineDate?,
    val skippedDates: List<SkippedPreorderDate>,
) {
    companion object {
        val NONE = ParsedTextDates(
            shipWindow = null,
            orderDeadline = null,
            skippedDates = listOf(),
        )
    }
}

internal object PreorderTextDateParser {
    private const val MAX_WORDS_BETWEEN_KEYWORD_AND_DATE = 3

    /**
     * Reads at most one ship window and one order deadline out of one field of Shopify product text.
     *
     * Rule 1: the text must match one of the
     * [com.faire.shop_integration.link.brand.preorder_sync.date.pattern.DatePatternMatcher] implementations, tried in the
     * order listed in [PreorderTextDateCandidateFinder]. The first pattern that matches decides the date.
     *
     * Rule 2: a date only counts when a date keyword comes right before it, with no more than
     * [MAX_WORDS_BETWEEN_KEYWORD_AND_DATE] other words in between. A range counts as one date, so only its start needs
     * the keyword.
     * Examples (assuming "pre-order" is one of the date keywords):
     * - "Pre-order March 2027" is eligible
     * - "Pre-order now, expected March 2027" is eligible: two words in between is fine
     * - "March 2027" is NOT eligible because no date keyword comes before it
     * - "Pre-order now and expected to arrive March 2027" is NOT eligible because five words sit between the keyword
     *   and the date
     *
     * Rule 3: the keyword decides what the date is. A ship date keyword (the defaults for every supported language plus
     * the brand's own preorder keywords) makes it a ship date; an order deadline keyword makes it a deadline, using the
     * last day of the date. When both kinds come before the date, the closer one wins, and a tie goes to the deadline.
     * Examples:
     * - "Ships Feb 1, 2027" is a ship date
     * - "Order by Jan 1, 2027" is an order deadline
     * - "Pre-order: order by Jan 1, 2027" is an order deadline because "order by" is closer to the date than
     *   "pre-order"
     * - "Order by Jan 1, 2027, ships Feb 1, 2027" gives both: a deadline and a ship date
     *
     * Rule 4: keywords and text are compared ignoring case, accents and punctuation.
     * Examples:
     * - "PRE ORDER March 2027", "Pre-Order March 2027" and "Précommande mars 2027" are all eligible
     *
     * Rule 5: one field gives at most one ship date and one deadline. Two different ship dates in the same field cancel
     * each other out, and so do two different deadlines.
     * Examples:
     * - "Ships March 2027. Ships March 2027." is eligible: the same date twice is fine
     * - "Ships March 2027 or April 2027" is NOT eligible because the field names two different ship dates
     *
     * Every date that matches a pattern but is not used is reported with a reason, so the parser's rules can be
     * loosened later from data.
     */
    fun parse(
        text: String?,
        source: PreorderDateSource,
        dateKeywords: PreorderDateKeywords,
        numericDateOrder: NumericDateOrder,
        today: LocalDate,
    ): ParsedTextDates {
        if (text.isNullOrBlank()) return ParsedTextDates.NONE

        val candidateDates = PreorderTextDateCandidateFinder.find(
            words = PreorderTextNormalizer.words(text),
            today = today,
            numericDateOrder = numericDateOrder,
            maxPrecedingWordsToCapture = maxPrecedingWordsToCheckForKeyword(dateKeywords),
        )
        if (candidateDates.isEmpty()) return ParsedTextDates.NONE

        val shipWindows = mutableListOf<ParsedPreorderShipWindow>()
        val orderDeadlines = mutableListOf<ParsedPreorderDeadlineDate>()
        val skippedDates = mutableListOf<SkippedPreorderDate>()

        for (candidate in candidateDates) {
            val dateKeywordMatch = closestKeywordToCandidateDate(
                shipDateKeywordMatch = PreorderKeywordMatcher.lastKeywordMatch(
                    words = candidate.precedingWords,
                    keywords = dateKeywords.shipDateKeywords,
                ),
                orderDeadlineKeywordMatch = PreorderKeywordMatcher.lastKeywordMatch(
                    words = candidate.precedingWords,
                    keywords = dateKeywords.orderDeadlineKeywords,
                ),
            )
            val interval = candidate.interval
            if (dateKeywordMatch == null) {
                skippedDates += SkippedPreorderDate(
                    source = source,
                    dateType = null,
                    reason = PreorderDateSkipReason.NO_DATE_KEYWORD,
                    candidate = interval,
                )
                continue
            }
            if (interval == null) {
                if (candidate.issue != null) {
                    skippedDates += SkippedPreorderDate(
                        source = source,
                        dateType = dateKeywordMatch.type.toPreorderDateType(),
                        reason = candidate.issue.toSkipReason(),
                    )
                }
                continue
            }
            val textMatch = PreorderDateTextMatch(
                patternName = candidate.patternName,
                compactKeyword = dateKeywordMatch.compactKeyword,
                keywordOrigin = dateKeywords.originOf(dateKeywordMatch.compactKeyword),
            )
            when (dateKeywordMatch.type) {
                PreorderDateKeywordType.SHIP_DATE -> shipWindows += ParsedPreorderShipWindow(
                    source = source,
                    interval = interval,
                    textMatch = textMatch,
                )
                PreorderDateKeywordType.ORDER_DEADLINE -> orderDeadlines += ParsedPreorderDeadlineDate(
                    source = source,
                    date = interval.end,
                    textMatch = textMatch,
                )
            }
        }

        val distinctShipWindows = shipWindows.distinctBy { it.interval }
        val distinctOrderDeadlines = orderDeadlines.distinctBy { it.date }
        if (distinctShipWindows.size > 1) {
            skippedDates += SkippedPreorderDate(
                source = source,
                dateType = PreorderDateType.SHIP_WINDOW,
                reason = PreorderDateSkipReason.CONFLICTING_DATES,
            )
        }
        if (distinctOrderDeadlines.size > 1) {
            skippedDates += SkippedPreorderDate(
                source = source,
                dateType = PreorderDateType.ORDER_DEADLINE,
                reason = PreorderDateSkipReason.CONFLICTING_DATES,
            )
        }

        return ParsedTextDates(
            shipWindow = distinctShipWindows.singleOrNull(),
            orderDeadline = distinctOrderDeadlines.singleOrNull(),
            skippedDates = skippedDates,
        )
    }

    /** How many words before a date to keep, so that any keyword ending within reach of the date is seen whole. */
    private fun maxPrecedingWordsToCheckForKeyword(dateKeywords: PreorderDateKeywords): Int {
        val longestKeywordLength = maxOf(
            dateKeywords.shipDateKeywords.maxKeywordLength,
            dateKeywords.orderDeadlineKeywords.maxKeywordLength,
        )
        return MAX_WORDS_BETWEEN_KEYWORD_AND_DATE + longestKeywordLength
    }

    /**
     * Whether the date is a ship date or an order deadline, and the keyword that decided it: the closest keyword within
     * reach, the deadline keyword on a tie.
     */
    private fun closestKeywordToCandidateDate(
        shipDateKeywordMatch: KeywordMatch?,
        orderDeadlineKeywordMatch: KeywordMatch?,
    ): DateKeywordMatch? {
        val shipDateKeyword = shipDateKeywordMatch?.takeIf { it.wordsAfterMatch <= MAX_WORDS_BETWEEN_KEYWORD_AND_DATE }
        val orderDeadlineKeyword = orderDeadlineKeywordMatch
            ?.takeIf { it.wordsAfterMatch <= MAX_WORDS_BETWEEN_KEYWORD_AND_DATE }
        return when {
            orderDeadlineKeyword != null &&
                (shipDateKeyword == null || orderDeadlineKeyword.wordsAfterMatch <= shipDateKeyword.wordsAfterMatch) ->
                DateKeywordMatch(PreorderDateKeywordType.ORDER_DEADLINE, orderDeadlineKeyword.compactKeyword)
            shipDateKeyword != null -> DateKeywordMatch(PreorderDateKeywordType.SHIP_DATE, shipDateKeyword.compactKeyword)
            else -> null
        }
    }

    private data class DateKeywordMatch(val type: PreorderDateKeywordType, val compactKeyword: String)

    private fun PreorderDateKeywordType.toPreorderDateType(): PreorderDateType = when (this) {
        PreorderDateKeywordType.SHIP_DATE -> PreorderDateType.SHIP_WINDOW
        PreorderDateKeywordType.ORDER_DEADLINE -> PreorderDateType.ORDER_DEADLINE
    }

    private fun DatePatternIssue.toSkipReason(): PreorderDateSkipReason = when (this) {
        DatePatternIssue.RANGE_END_BEFORE_START -> PreorderDateSkipReason.RANGE_END_BEFORE_START
    }
}
