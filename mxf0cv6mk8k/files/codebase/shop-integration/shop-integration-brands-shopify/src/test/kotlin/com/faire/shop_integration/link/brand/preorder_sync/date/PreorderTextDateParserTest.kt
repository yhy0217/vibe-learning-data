package com.faire.shop_integration.link.brand.preorder_sync.date

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.link.brand.preorder_sync.PreorderKeywords
import com.faire.shop_integration.link.brand.preorder_sync.date.pattern.PreorderDatePatternName
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import org.junit.jupiter.params.provider.ValueSource
import java.time.LocalDate
import java.time.Month
import java.time.YearMonth

private val MID_JANUARY_2027 = LocalDate.of(2027, 1, 15)
private val DECEMBER_3_2026 = LocalDate.of(2026, 12, 3)
private val DECEMBER_7_2026 = LocalDate.of(2026, 12, 7)
private val SHIP_DATE_KEYWORDS = listOf("ships", "pre-order", "versand", "expédition", "envío", "wysyłka")
private val ORDER_DEADLINE_KEYWORDS = listOf("order by", "closes")
private val MARCH_1_2027 = DateInterval.ofDay(LocalDate.of(2027, 3, 1))
private val MARCH_4_2027 = DateInterval.ofDay(LocalDate.of(2027, 3, 4))
private val APRIL_3_2027 = DateInterval.ofDay(LocalDate.of(2027, 4, 3))
private val MARCH_2027 = DateInterval.ofMonth(YearMonth.of(2027, Month.MARCH))
private val MAY_2027 = DateInterval.ofMonth(YearMonth.of(2027, Month.MAY))
private val JANUARY_1_2027 = LocalDate.of(2027, 1, 1)

@TagProductArea(ProductArea.PREORDERS)
internal class PreorderTextDateParserTest {
    @ParameterizedTest
    @MethodSource("shipWindowsRead")
    fun `reads a ship window after a ship date keyword`(text: String, shipWindow: DateInterval) {
        assertThat(parse(text)).isEqualTo(parsed(shipWindow = shipWindow))
    }

    @ParameterizedTest
    @MethodSource("orderDeadlinesRead")
    fun `reads an order deadline after an order deadline keyword`(text: String, orderDeadline: LocalDate) {
        assertThat(parse(text)).isEqualTo(parsed(orderDeadline = orderDeadline))
    }

    @Test
    fun `reads an order deadline when the deadline keyword is closer than the ship date keyword`() {
        assertThat(parse("Pre-order: order by Jan 1, 2027")).isEqualTo(parsed(orderDeadline = JANUARY_1_2027))
    }

    @Test
    fun `reads both an order deadline and a ship window from one field`() {
        val parsedDates = parse("Order by Jan 1, 2027, ships Feb 1, 2027")

        assertThat(parsedDates).isEqualTo(
            parsed(shipWindow = DateInterval.ofDay(LocalDate.of(2027, 2, 1)), orderDeadline = JANUARY_1_2027),
        )
    }

    @Test
    fun `gives the pattern that read each date it used`() {
        val parsedDates = parseWithTextMatches("Order by Jan 1, 2027, ships March 2027")

        assertThat(parsedDates.shipWindow?.textMatch?.patternName).isEqualTo(PreorderDatePatternName.MONTH_YEAR)
        assertThat(parsedDates.orderDeadline?.textMatch?.patternName).isEqualTo(PreorderDatePatternName.MONTH_DAY_YEAR)
    }

    @Test
    fun `gives the keyword before each date it used and whether the brand supplied it`() {
        val keywords = keywordsOf(brandSuppliedPreorderKeywords = listOf("Drop"))

        val parsedDates = parseWithTextMatches("Order by Jan 1, 2027, drop March 2027", dateKeywords = keywords)

        assertThat(parsedDates.shipWindow?.textMatch).isEqualTo(
            PreorderDateTextMatch(
                patternName = PreorderDatePatternName.MONTH_YEAR,
                compactKeyword = "drop",
                keywordOrigin = PreorderDateKeywordOrigin.BRAND_SUPPLIED_PREORDER_KEYWORDS,
            ),
        )
        assertThat(parsedDates.orderDeadline?.textMatch).isEqualTo(
            PreorderDateTextMatch(
                patternName = PreorderDatePatternName.MONTH_DAY_YEAR,
                compactKeyword = "orderby",
                keywordOrigin = PreorderDateKeywordOrigin.BUILT_IN_ORDER_DEADLINE_KEYWORDS,
            ),
        )
    }

    @Test
    fun `reads a lone month ship window and an order deadline from one field`() {
        val parsedDates = parse("Ships in March, order by Jan 1, 2027")

        assertThat(parsedDates).isEqualTo(parsed(shipWindow = MARCH_2027, orderDeadline = JANUARY_1_2027))
    }

    @ParameterizedTest
    @ValueSource(
        strings = ["Spring collection, March 2027", "Ships to all our stores March 2027", "March 2027 shipping"],
    )
    fun `skips a date with no date keyword close before it`(text: String) {
        with(parse(text)) {
            assertThat(shipWindow).isNull()
            assertThat(skippedDates.map { it.reason }).containsExactly(PreorderDateSkipReason.NO_DATE_KEYWORD)
        }
    }

    @Test
    fun `keeps the date, with no date type, when a date has no date keyword`() {
        assertThat(parse("Spring collection, March 2027")).isEqualTo(
            parsed(
                skippedDates = listOf(
                    SkippedPreorderDate(
                        source = PreorderDateSource.PRODUCT_TITLE,
                        dateType = null,
                        reason = PreorderDateSkipReason.NO_DATE_KEYWORD,
                        candidate = MARCH_2027,
                    ),
                ),
            ),
        )
    }

    @ParameterizedTest
    @MethodSource("shipWindowsWithNoYearReadOnDecember7")
    fun `reads a ship date with no year in the current or previous month as past, otherwise as the next occurrence`(
        text: String,
        shipWindow: DateInterval,
    ) {
        assertThat(parse(text, today = DECEMBER_7_2026)).isEqualTo(parsed(shipWindow = shipWindow))
    }

    @Test
    fun `reads an order deadline with no year in the previous month as past`() {
        assertThat(parse("Order by Nov 30", today = DECEMBER_7_2026)).isEqualTo(
            parsed(orderDeadline = LocalDate.of(2026, 11, 30)),
        )
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "Ships March 1, 2019",
            "Ships Fall 2026",
            "Ships in 6 weeks",
            "Pre-order now. May take 2 weeks",
            "",
        ],
    )
    fun `finds nothing in text with no real date`(text: String) {
        assertThat(parse(text)).isEqualTo(ParsedTextDates.NONE)
    }

    @Test
    fun `finds nothing in null or blank text`() {
        assertThat(parse(null)).isEqualTo(ParsedTextDates.NONE)
        assertThat(parse("   ")).isEqualTo(ParsedTextDates.NONE)
    }

    @ParameterizedTest
    @MethodSource("numericDates")
    fun `reads a numeric date in the brand's numeric date order`(
        text: String,
        numericDateOrder: NumericDateOrder,
        expected: ParsedTextDates,
    ) {
        assertThat(parse(text, numericDateOrder = numericDateOrder)).isEqualTo(expected)
    }

    @Test
    fun `reads a brand preorder keyword as a ship date keyword`() {
        val keywords = keywordsOf(shipDateKeywords = SHIP_DATE_KEYWORDS + "drop")

        assertThat(parse("Drop March 2027", dateKeywords = keywords)).isEqualTo(parsed(shipWindow = MARCH_2027))
    }

    @Test
    fun `finds a multi-word keyword that ends at the furthest allowed distance from the date`() {
        val keywords = keywordsOf(shipDateKeywords = listOf("coming very soon"))

        val parsedDates = parse("Coming very soon, in early spring, March 2027", dateKeywords = keywords)

        assertThat(parsedDates).isEqualTo(parsed(shipWindow = MARCH_2027))
    }

    @ParameterizedTest
    @MethodSource("rangesInMonthShipWindowsReadInDecember")
    fun `reads a part of a month as a ship window`(text: String, shipWindow: DateInterval) {
        val keywords = keywordsOf(shipDateKeywords = SHIP_DATE_KEYWORDS + "ship")

        assertThat(parse(text, dateKeywords = keywords, today = DECEMBER_3_2026))
            .isEqualTo(parsed(shipWindow = shipWindow))
    }

    @Test
    fun `skips a part of a month with no date keyword close before it`() {
        assertThat(parse("Winter collection, mid-January", today = DECEMBER_3_2026)).isEqualTo(
            parsed(
                skippedDates = listOf(
                    SkippedPreorderDate(
                        source = PreorderDateSource.PRODUCT_TITLE,
                        dateType = null,
                        reason = PreorderDateSkipReason.NO_DATE_KEYWORD,
                        candidate = daysOf(2027, 1, 11, 20),
                    ),
                ),
            ),
        )
    }

    @Test
    fun `cancels two different ship dates in one field`() {
        assertThat(parse("ships March 2027 or April 2027")).isEqualTo(
            parsed(skippedDates = listOf(skippedShipWindow(reason = PreorderDateSkipReason.CONFLICTING_DATES))),
        )
    }

    @Test
    fun `cancels two different order deadlines in one field`() {
        assertThat(parse("Order by Jan 1, 2027, closes Feb 1, 2027")).isEqualTo(
            parsed(
                skippedDates = listOf(skippedOrderDeadline(reason = PreorderDateSkipReason.CONFLICTING_DATES)),
            ),
        )
    }

    @Test
    fun `keeps the same ship date named twice`() {
        assertThat(parse("Ships March 2027. Ships March 2027.")).isEqualTo(parsed(shipWindow = MARCH_2027))
    }

    @Test
    fun `reads a range with a ship date keyword only before its start as one ship window`() {
        assertThat(parse("Ships from March to April", today = DECEMBER_3_2026)).isEqualTo(
            parsed(shipWindow = DateInterval(start = LocalDate.of(2027, 3, 1), end = LocalDate.of(2027, 4, 30))),
        )
    }

    @Test
    fun `skips a ship date range that ends before it starts`() {
        assertThat(parse("Ships April 2027 - March 2027")).isEqualTo(
            parsed(skippedDates = listOf(skippedShipWindow(reason = PreorderDateSkipReason.RANGE_END_BEFORE_START))),
        )
    }

    private fun parse(
        text: String?,
        dateKeywords: PreorderDateKeywords = keywordsOf(),
        numericDateOrder: NumericDateOrder = NumericDateOrder.MONTH_FIRST,
        today: LocalDate = MID_JANUARY_2027,
    ): ParsedTextDates {
        val parsedDates = parseWithTextMatches(
            text = text,
            dateKeywords = dateKeywords,
            numericDateOrder = numericDateOrder,
            today = today,
        )
        return parsedDates.copy(
            shipWindow = parsedDates.shipWindow?.copy(textMatch = null),
            orderDeadline = parsedDates.orderDeadline?.copy(textMatch = null),
        )
    }

    private fun parseWithTextMatches(
        text: String?,
        dateKeywords: PreorderDateKeywords = keywordsOf(),
        numericDateOrder: NumericDateOrder = NumericDateOrder.MONTH_FIRST,
        today: LocalDate = MID_JANUARY_2027,
    ): ParsedTextDates {
        return PreorderTextDateParser.parse(
            text = text,
            source = PreorderDateSource.PRODUCT_TITLE,
            dateKeywords = dateKeywords,
            numericDateOrder = numericDateOrder,
            today = today,
        )
    }

    companion object {
        @JvmStatic
        fun shipWindowsRead(): List<Arguments> {
            return listOf(
                Arguments.of("Ships early March 2027", daysOf(2027, 3, 1, 10)),
                Arguments.of("Pre-order now, expected March 2027", MARCH_2027),
                Arguments.of("Ships May 5", DateInterval.ofDay(LocalDate.of(2027, 5, 5))),
                Arguments.of("Ships in March.", MARCH_2027),
                Arguments.of("Ships in May.", MAY_2027),
                Arguments.of("Versand am 1. März 2027", MARCH_1_2027),
                Arguments.of("Expédition le 1er mars 2027", MARCH_1_2027),
                Arguments.of("Envío el 1 de marzo de 2027", MARCH_1_2027),
                Arguments.of("Wysyłka 1 marca 2027", MARCH_1_2027),
            )
        }

        @JvmStatic
        fun shipWindowsWithNoYearReadOnDecember7(): List<Arguments> {
            return listOf(
                Arguments.of("Ships Dec 3", DateInterval.ofDay(LocalDate.of(2026, 12, 3))),
                Arguments.of("Ships Dec 20", DateInterval.ofDay(LocalDate.of(2026, 12, 20))),
                Arguments.of("Ships Nov 30", DateInterval.ofDay(LocalDate.of(2026, 11, 30))),
                Arguments.of("Ships Oct 15", DateInterval.ofDay(LocalDate.of(2027, 10, 15))),
                Arguments.of("Ships Aug 20", DateInterval.ofDay(LocalDate.of(2027, 8, 20))),
                Arguments.of("Ships Jan 5", DateInterval.ofDay(LocalDate.of(2027, 1, 5))),
                Arguments.of("Ships in December", DateInterval.ofMonth(YearMonth.of(2026, Month.DECEMBER))),
                Arguments.of("Ships in November", DateInterval.ofMonth(YearMonth.of(2026, Month.NOVEMBER))),
                Arguments.of("Ships in October", DateInterval.ofMonth(YearMonth.of(2027, Month.OCTOBER))),
            )
        }

        @JvmStatic
        fun rangesInMonthShipWindowsReadInDecember(): List<Arguments> {
            return listOf(
                Arguments.of("Ships 2nd week of December", daysOf(2026, 12, 8, 14)),
                Arguments.of("Pre-order, ships mid-January", daysOf(2027, 1, 11, 20)),
                Arguments.of("Ships mid-October", daysOf(2027, 10, 11, 20)),
                Arguments.of("Ships mid-October 2027", daysOf(2027, 10, 11, 20)),
                Arguments.of("Expected to ship in mid to late October", daysOf(2027, 10, 11, 31)),
                Arguments.of("Expected to ship in mid to late October 2027", daysOf(2027, 10, 11, 31)),
                Arguments.of("Ships end of February", daysOf(2027, 2, 21, 28)),
                Arguments.of("Ships week of January 12", daysOf(2027, 1, 12, 18)),
                Arguments.of("Versand Mitte Januar", daysOf(2027, 1, 11, 20)),
                Arguments.of("Expédition fin janvier", daysOf(2027, 1, 21, 31)),
                Arguments.of("Envío a principios de marzo", daysOf(2027, 3, 1, 10)),
                Arguments.of("Wysyłka koniec stycznia", daysOf(2027, 1, 21, 31)),
            )
        }

        @JvmStatic
        fun orderDeadlinesRead(): List<Arguments> {
            return listOf(
                Arguments.of("Order by Jan 1, 2027", JANUARY_1_2027),
                Arguments.of("Order by May 5", LocalDate.of(2027, 5, 5)),
                Arguments.of("Closes March.", LocalDate.of(2027, 3, 31)),
                Arguments.of("Closes March 2027", LocalDate.of(2027, 3, 31)),
            )
        }

        @JvmStatic
        fun numericDates(): List<Arguments> {
            return listOf(
                Arguments.of("Ships 03/04/2027", NumericDateOrder.DAY_FIRST, parsed(shipWindow = APRIL_3_2027)),
                Arguments.of("Ships 03/04/2027", NumericDateOrder.MONTH_FIRST, parsed(shipWindow = MARCH_4_2027)),
                Arguments.of("Versand 03.04.2027", NumericDateOrder.DAY_FIRST, parsed(shipWindow = APRIL_3_2027)),
                Arguments.of(
                    "Ships 1/20/26",
                    NumericDateOrder.MONTH_FIRST,
                    parsed(shipWindow = DateInterval.ofDay(LocalDate.of(2026, 1, 20))),
                ),
                Arguments.of(
                    "Order by 03/04/2027",
                    NumericDateOrder.DAY_FIRST,
                    parsed(orderDeadline = APRIL_3_2027.end),
                ),
            )
        }

        private fun keywordsOf(
            shipDateKeywords: List<String> = SHIP_DATE_KEYWORDS,
            brandSuppliedPreorderKeywords: List<String> = listOf(),
            orderDeadlineKeywords: List<String> = ORDER_DEADLINE_KEYWORDS,
        ): PreorderDateKeywords {
            return PreorderDateKeywords(
                builtInShipDateKeywords = PreorderKeywords.of(shipDateKeywords),
                brandSuppliedPreorderKeywords = PreorderKeywords.of(brandSuppliedPreorderKeywords),
                orderDeadlineKeywords = PreorderKeywords.of(orderDeadlineKeywords),
            )
        }

        private fun parsed(
            shipWindow: DateInterval? = null,
            orderDeadline: LocalDate? = null,
            skippedDates: List<SkippedPreorderDate> = listOf(),
        ): ParsedTextDates {
            return ParsedTextDates(
                shipWindow = shipWindow?.let { interval ->
                    ParsedPreorderShipWindow(source = PreorderDateSource.PRODUCT_TITLE, interval = interval, textMatch = null)
                },
                orderDeadline = orderDeadline?.let { date ->
                    ParsedPreorderDeadlineDate(source = PreorderDateSource.PRODUCT_TITLE, date = date, textMatch = null)
                },
                skippedDates = skippedDates,
            )
        }

        private fun skippedShipWindow(reason: PreorderDateSkipReason): SkippedPreorderDate {
            return SkippedPreorderDate(
                source = PreorderDateSource.PRODUCT_TITLE,
                dateType = PreorderDateType.SHIP_WINDOW,
                reason = reason,
            )
        }

        private fun skippedOrderDeadline(reason: PreorderDateSkipReason): SkippedPreorderDate {
            return SkippedPreorderDate(
                source = PreorderDateSource.PRODUCT_TITLE,
                dateType = PreorderDateType.ORDER_DEADLINE,
                reason = reason,
            )
        }
    }
}

private fun daysOf(year: Int, month: Int, firstDay: Int, lastDay: Int): DateInterval =
    DateInterval(start = LocalDate.of(year, month, firstDay), end = LocalDate.of(year, month, lastDay))
