package com.faire.shop_integration.link.brand.preorder_sync.date

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.link.brand.preorder_sync.PreorderKeywords
import com.faire.shop_integration.link.brand.preorder_sync.date.pattern.PreorderDatePatternName
import com.faire.shop_integration.syncpos.shopify.selling_plan.ShopifySellingPlanFulfillmentTrigger
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import java.time.Instant
import java.time.LocalDate
import java.time.Month
import java.time.YearMonth

private val MID_JANUARY_2027 = LocalDate.of(2027, 1, 15)
private const val PLAN_NAME = "Pre-order"
private val DATE_KEYWORDS = PreorderDateKeywords(
    builtInShipDateKeywords = PreorderKeywords.of(listOf("ships", "pre-order")),
    brandSuppliedPreorderKeywords = PreorderKeywords.of(listOf()),
    orderDeadlineKeywords = PreorderKeywords.of(listOf("order by")),
)

@TagProductArea(ProductArea.PREORDERS)
internal class PreorderSellingPlanDateReaderTest {
    @Test
    fun `reads one exact fulfillment time as a single day`() {
        val window = extractExactShipWindow(exactTimePlan("2027-03-01T12:00:00Z"))

        assertThat(window).isEqualTo(DateInterval.ofDay(LocalDate.of(2027, 3, 1)))
    }

    @Test
    fun `spans several exact fulfillment times from the earliest to the latest day`() {
        val window = extractExactShipWindow(
            exactTimePlan("2027-04-10T12:00:00Z"),
            exactTimePlan("2027-03-01T12:00:00Z"),
            exactTimePlan("2027-03-20T12:00:00Z"),
        )

        assertThat(window).isEqualTo(DateInterval(start = LocalDate.of(2027, 3, 1), end = LocalDate.of(2027, 4, 10)))
    }

    @Test
    fun `ignores past exact fulfillment times when an upcoming one exists`() {
        val window = extractExactShipWindow(
            exactTimePlan("2027-01-05T12:00:00Z"),
            exactTimePlan("2027-03-01T12:00:00Z"),
        )

        assertThat(window).isEqualTo(DateInterval.ofDay(LocalDate.of(2027, 3, 1)))
    }

    @Test
    fun `keeps past exact fulfillment times as an ended window when all have passed`() {
        val window = extractExactShipWindow(
            exactTimePlan("2027-01-01T12:00:00Z"),
            exactTimePlan("2027-01-05T12:00:00Z"),
        )

        assertThat(window).isEqualTo(DateInterval(start = LocalDate.of(2027, 1, 1), end = LocalDate.of(2027, 1, 5)))
    }

    @ParameterizedTest
    @EnumSource(names = ["ASAP", "ANCHOR", "UNKNOWN"])
    fun `ignores plans that are not fulfilled at an exact time`(
        fulfillmentTrigger: ShopifySellingPlanFulfillmentTrigger,
    ) {
        val plan = PreorderSellingPlan(
            name = PLAN_NAME,
            fulfillmentTrigger = fulfillmentTrigger,
            fulfillmentExactTime = Instant.parse("2027-03-01T12:00:00Z"),
        )

        assertThat(extractExactShipWindow(plan)).isNull()
    }

    @Test
    fun `ignores plans with no fulfillment trigger or no exact time`() {
        val window = extractExactShipWindow(
            PreorderSellingPlan(
                name = PLAN_NAME,
                fulfillmentTrigger = null,
                fulfillmentExactTime = Instant.parse("2027-03-01T12:00:00Z"),
            ),
            PreorderSellingPlan(
                name = PLAN_NAME,
                fulfillmentTrigger = ShopifySellingPlanFulfillmentTrigger.EXACT_TIME,
                fulfillmentExactTime = null,
            ),
        )

        assertThat(window).isNull()
    }

    @Test
    fun `reads each exact fulfillment time on its UTC day`() {
        val window = extractExactShipWindow(
            exactTimePlan("2027-03-01T23:30:00Z"),
            exactTimePlan("2027-03-03T00:30:00Z"),
        )

        assertThat(window).isEqualTo(DateInterval(start = LocalDate.of(2027, 3, 1), end = LocalDate.of(2027, 3, 3)))
    }

    @Test
    fun `finds no exact ship window and no plan name dates when there are no plans`() {
        assertThat(extractExactShipWindow()).isNull()
        assertThat(parsePlanNameDates()).isEqualTo(ParsedTextDates.NONE)
    }

    @Test
    fun `reads a ship window from a dated plan name`() {
        val dates = parsePlanNameDates(namedPlan("Pre-order, ships March 1, 2027"))

        assertThat(dates.shipWindow).isEqualTo(
            ParsedPreorderShipWindow(
                source = PreorderDateSource.PREORDER_PLAN_NAME,
                interval = DateInterval.ofDay(LocalDate.of(2027, 3, 1)),
                textMatch = PreorderDateTextMatch(
                    patternName = PreorderDatePatternName.MONTH_DAY_YEAR,
                    compactKeyword = "ships",
                    keywordOrigin = PreorderDateKeywordOrigin.BUILT_IN_SHIP_DATE_KEYWORDS,
                ),
            ),
        )
    }

    @Test
    fun `spans the ship windows of several dated plan names`() {
        val dates = parsePlanNameDates(namedPlan("Ships March 2027"), namedPlan("Ships May 2027"))

        assertThat(dates.shipWindow?.interval).isEqualTo(
            DateInterval(
                start = YearMonth.of(2027, Month.MARCH).atDay(1),
                end = YearMonth.of(2027, Month.MAY).atEndOfMonth(),
            ),
        )
    }

    @Test
    fun `gives the pattern of the plan name whose ship window starts the span`() {
        val dates = parsePlanNameDates(namedPlan("Ships May 1, 2027"), namedPlan("Ships March 2027"))

        assertThat(dates.shipWindow?.textMatch).isEqualTo(
            PreorderDateTextMatch(
                patternName = PreorderDatePatternName.MONTH_YEAR,
                compactKeyword = "ships",
                keywordOrigin = PreorderDateKeywordOrigin.BUILT_IN_SHIP_DATE_KEYWORDS,
            ),
        )
    }

    @Test
    fun `gives the pattern of an upcoming plan name, not an ended one starting the same day`() {
        val dates = parsePlanNameDates(namedPlan("Ships Jan 1, 2027"), namedPlan("Ships January 2027"))

        assertThat(dates.shipWindow?.interval).isEqualTo(DateInterval.ofMonth(YearMonth.of(2027, Month.JANUARY)))
        assertThat(dates.shipWindow?.textMatch?.patternName).isEqualTo(PreorderDatePatternName.MONTH_YEAR)
    }

    @Test
    fun `finds no dates in plan names without a date`() {
        assertThat(parsePlanNameDates(namedPlan("Pre-order"), namedPlan("Ships soon"))).isEqualTo(ParsedTextDates.NONE)
    }

    @Test
    fun `collects the skip reasons of every plan name`() {
        val dates = parsePlanNameDates(namedPlan("Linen shirt March 2027"), namedPlan("Ships March 2027 or April 2027"))

        with(dates) {
            assertThat(skippedDates.map { it.dateType to it.reason }).containsExactly(
                null to PreorderDateSkipReason.NO_DATE_KEYWORD,
                PreorderDateType.SHIP_WINDOW to PreorderDateSkipReason.CONFLICTING_DATES,
            )
        }
    }

    @Test
    fun `keeps an order deadline that every dated plan name agrees on`() {
        val dates = parsePlanNameDates(namedPlan("Order by Feb 1, 2027"), namedPlan("Order by Feb 1, 2027"))

        assertThat(dates.orderDeadline).isEqualTo(
            ParsedPreorderDeadlineDate(
                source = PreorderDateSource.PREORDER_PLAN_NAME,
                date = LocalDate.of(2027, 2, 1),
                textMatch = PreorderDateTextMatch(
                    patternName = PreorderDatePatternName.MONTH_DAY_YEAR,
                    compactKeyword = "orderby",
                    keywordOrigin = PreorderDateKeywordOrigin.BUILT_IN_ORDER_DEADLINE_KEYWORDS,
                ),
            ),
        )
    }

    @Test
    fun `finds no order deadline when plan names give different deadlines`() {
        val dates = parsePlanNameDates(namedPlan("Order by Feb 1, 2027"), namedPlan("Order by Feb 10, 2027"))

        assertThat(dates.orderDeadline).isNull()
    }

    @Test
    fun `reads a numeric date in a plan name in the brand's numeric date order`() {
        val plan = namedPlan("Ships 03/04/2027")

        assertThat(parsePlanNameDates(plan, numericDateOrder = NumericDateOrder.MONTH_FIRST).shipWindow?.interval)
            .isEqualTo(DateInterval.ofDay(LocalDate.of(2027, 3, 4)))
        assertThat(parsePlanNameDates(plan, numericDateOrder = NumericDateOrder.DAY_FIRST).shipWindow?.interval)
            .isEqualTo(DateInterval.ofDay(LocalDate.of(2027, 4, 3)))
    }

    private fun exactTimePlan(fulfillmentExactTime: String): PreorderSellingPlan {
        return PreorderSellingPlan(
            name = PLAN_NAME,
            fulfillmentTrigger = ShopifySellingPlanFulfillmentTrigger.EXACT_TIME,
            fulfillmentExactTime = Instant.parse(fulfillmentExactTime),
        )
    }

    private fun namedPlan(name: String): PreorderSellingPlan {
        return PreorderSellingPlan(name = name, fulfillmentTrigger = null, fulfillmentExactTime = null)
    }

    private fun extractExactShipWindow(vararg preorderSellingPlans: PreorderSellingPlan): DateInterval? {
        return PreorderSellingPlanDateReader.extractExactShipWindow(
            preorderSellingPlans = preorderSellingPlans.toList(),
            today = MID_JANUARY_2027,
        )
    }

    private fun parsePlanNameDates(
        vararg preorderSellingPlans: PreorderSellingPlan,
        numericDateOrder: NumericDateOrder = NumericDateOrder.MONTH_FIRST,
    ): ParsedTextDates {
        return PreorderSellingPlanDateReader.parsePlanNameDates(
            preorderSellingPlans = preorderSellingPlans.toList(),
            dateKeywords = DATE_KEYWORDS,
            numericDateOrder = numericDateOrder,
            today = MID_JANUARY_2027,
        )
    }
}
