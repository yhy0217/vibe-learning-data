package com.faire.shop_integration.link.brand.preorder_sync.date.pattern

import com.faire.shop_integration.link.brand.preorder_sync.date.DateInterval

/** A day, a month name and a year, each optionally after a filler word: "1 de marzo de 2027", "1st of march 2027". */
internal object DayMonthYearPatternMatcher : DatePatternMatcher {
    override fun matchAt(words: List<String>, index: Int, context: DatePatternContext): DatePatternMatch? {
        val day = words.getOrNull(index)?.let(DateWordParser::parseDay) ?: return null

        var monthIndex = index + 1
        if (DateWordParser.isFiller(words.getOrNull(monthIndex))) monthIndex++
        val month = words.getOrNull(monthIndex)?.let(DateWordParser::parseMonthName) ?: return null

        var yearIndex = monthIndex + 1
        if (DateWordParser.isFiller(words.getOrNull(yearIndex))) yearIndex++
        val year = words.getOrNull(yearIndex)?.let { DateWordParser.parseYear(it, context.acceptedYears) }
            ?: return null

        val interval = DateInterval.ofDayOrNull(year = year, month = month, day = day) ?: return null

        return DatePatternMatch(
            matchedWordCount = yearIndex - index + 1,
            interval = interval,
            patternName = PreorderDatePatternName.DAY_MONTH_YEAR,
        )
    }
}
