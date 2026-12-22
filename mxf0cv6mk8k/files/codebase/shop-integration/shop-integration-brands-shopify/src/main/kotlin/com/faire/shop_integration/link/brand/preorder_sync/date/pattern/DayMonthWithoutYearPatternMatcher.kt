package com.faire.shop_integration.link.brand.preorder_sync.date.pattern

import com.faire.shop_integration.link.brand.preorder_sync.date.FalseMonthNameDetector
import com.faire.shop_integration.link.brand.preorder_sync.date.MissingYearDateResolver

/**
 * "5 dec", "5 de diciembre" or "1er mars"; never when a four-digit number follows, with or without a filler word
 * ("1 march 2019", "1 de marzo de 2019"), and never a word that only looks like a month name ("10 may take 2 weeks").
 */
internal object DayMonthWithoutYearPatternMatcher : DatePatternMatcher {
    override fun matchAt(words: List<String>, index: Int, context: DatePatternContext): DatePatternMatch? {
        val day = words.getOrNull(index)?.let(DateWordParser::parseDay) ?: return null

        var monthIndex = index + 1
        if (DateWordParser.isFiller(words.getOrNull(monthIndex))) monthIndex++
        val month = words.getOrNull(monthIndex)?.let(DateWordParser::parseMonthName) ?: return null
        if (FalseMonthNameDetector.isFalseMonthNameAt(words, monthIndex)) return null

        var nextIndex = monthIndex + 1
        if (DateWordParser.isFiller(words.getOrNull(nextIndex))) nextIndex++
        if (DateWordParser.isFourDigitNumber(words.getOrNull(nextIndex))) return null

        val interval = MissingYearDateResolver.resolveDateForMonthAndDayWithoutYear(
            month = month,
            day = day,
            today = context.today,
        ) ?: return null
        return DatePatternMatch(
            matchedWordCount = monthIndex - index + 1,
            interval = interval,
            patternName = PreorderDatePatternName.DAY_MONTH_WITHOUT_YEAR,
            isYearInferred = true,
        )
    }
}
