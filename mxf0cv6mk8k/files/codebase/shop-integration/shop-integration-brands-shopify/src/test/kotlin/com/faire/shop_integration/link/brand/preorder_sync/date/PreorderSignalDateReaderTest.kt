package com.faire.shop_integration.link.brand.preorder_sync.date

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.toId
import com.faire.shop_integration.link.brand.preorder_sync.PreorderKeywords
import com.faire.shop_integration.link.brand.preorder_sync.ProductPreorderSignalFields
import com.faire.shop_integration.link.brand.preorder_sync.VariantPreorderSignalFields
import com.faire.shop_integration.link.brand.preorder_sync.date.pattern.PreorderDatePatternName
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.shopify.selling_plan.ShopifySellingPlanFulfillmentTrigger
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.Month
import java.time.YearMonth

private val MID_JANUARY_2027 = LocalDate.of(2027, 1, 15)
private val POS_PRODUCT_OPTION_ID = 1.toId<DbPosProductOption>()
private val DATE_KEYWORDS = PreorderDateKeywords(
    builtInShipDateKeywords = PreorderKeywords.of(listOf("ships", "pre-order", "versand")),
    brandSuppliedPreorderKeywords = PreorderKeywords.of(listOf()),
    orderDeadlineKeywords = PreorderKeywords.of(listOf("order by")),
)
private val MARCH_2027 = DateInterval.ofMonth(YearMonth.of(2027, Month.MARCH))
private val APRIL_2027 = DateInterval.ofMonth(YearMonth.of(2027, Month.APRIL))
private val MAY_2027 = DateInterval.ofMonth(YearMonth.of(2027, Month.MAY))
private val JUNE_2027 = DateInterval.ofMonth(YearMonth.of(2027, Month.JUNE))
private val MARCH_1_2027 = DateInterval.ofDay(LocalDate.of(2027, 3, 1))

@TagProductArea(ProductArea.PREORDERS)
internal class PreorderSignalDateReaderTest {
    @Test
    fun `finds nothing when no field has a date`() {
        assertThat(read(preorderSignals())).isEqualTo(
            PreorderSignalDates(
                shipWindows = listOf(),
                orderDeadline = null,
                skippedDates = listOf(),
            ),
        )
    }

    @Test
    fun `reads each option value on its own`() {
        val dates = read(preorderSignals(optionValues = listOf("Pre-order Mar 2027", "Blue")))

        assertThat(dates.shipWindows).containsExactly(
            ParsedPreorderShipWindow(
                source = PreorderDateSource.VARIANT_OPTION_VALUES,
                interval = MARCH_2027,
                textMatch = PreorderDateTextMatch(
                    patternName = PreorderDatePatternName.MONTH_YEAR,
                    compactKeyword = "preorder",
                    keywordOrigin = PreorderDateKeywordOrigin.BUILT_IN_SHIP_DATE_KEYWORDS,
                ),
            ),
        )
    }

    @Test
    fun `finds no option value window when option values give different dates`() {
        val dates = read(preorderSignals(optionValues = listOf("Ships March 2027", "Ships April 2027")))

        with(dates) {
            assertThat(shipWindows).isEmpty()
            assertThat(skippedDates).containsExactly(
                SkippedPreorderDate(
                    source = PreorderDateSource.VARIANT_OPTION_VALUES,
                    dateType = PreorderDateType.SHIP_WINDOW,
                    reason = PreorderDateSkipReason.CONFLICTING_DATES,
                ),
            )
        }
    }

    @Test
    fun `finds no tag window when tags give different dates`() {
        val dates = read(preorderSignals(productTags = setOf("ships march 2027", "ships april 2027")))

        with(dates) {
            assertThat(shipWindows).isEmpty()
            assertThat(skippedDates).containsExactly(
                SkippedPreorderDate(
                    source = PreorderDateSource.PRODUCT_TAGS,
                    dateType = PreorderDateType.SHIP_WINDOW,
                    reason = PreorderDateSkipReason.CONFLICTING_DATES,
                ),
            )
        }
    }

    @Test
    fun `strips the description HTML before reading it`() {
        val dates = read(preorderSignals(productDescriptionHtml = "<p>Ships <b>March 1, 2027</b></p>"))

        assertThat(dates.shipWindows).containsExactly(
            ParsedPreorderShipWindow(
                source = PreorderDateSource.PRODUCT_DESCRIPTION,
                interval = MARCH_1_2027,
                textMatch = PreorderDateTextMatch(
                    patternName = PreorderDatePatternName.MONTH_DAY_YEAR,
                    compactKeyword = "ships",
                    keywordOrigin = PreorderDateKeywordOrigin.BUILT_IN_SHIP_DATE_KEYWORDS,
                ),
            ),
        )
    }

    @Test
    fun `reads a numeric date in the description in the brand's numeric date order`() {
        val dates = read(
            preorderSignals = preorderSignals(productDescriptionHtml = "Versand 03.04.2027"),
            numericDateOrder = NumericDateOrder.DAY_FIRST,
        )

        assertThat(dates.shipWindows).containsExactly(
            ParsedPreorderShipWindow(
                source = PreorderDateSource.PRODUCT_DESCRIPTION,
                interval = DateInterval.ofDay(LocalDate.of(2027, 4, 3)),
                textMatch = PreorderDateTextMatch(
                    patternName = PreorderDatePatternName.NUMERIC_DAY_MONTH_YEAR,
                    compactKeyword = "versand",
                    keywordOrigin = PreorderDateKeywordOrigin.BUILT_IN_SHIP_DATE_KEYWORDS,
                ),
            ),
        )
    }

    @Test
    fun `gives the ship windows in precedence order`() {
        val dates = read(
            preorderSignals(
                productTitle = "Ships May 2027",
                productDescriptionHtml = "Ships April 2027",
                productTags = setOf("ships march 2027"),
                templateSuffix = "preorder-ships-june-2027",
                preorderSellingPlans = listOf(exactTimePlan("2027-03-01T12:00:00Z")),
            ),
        )

        assertThat(dates.shipWindows.map { it.source to it.interval }).containsExactly(
            PreorderDateSource.PREORDER_PLAN_EXACT_TIME to MARCH_1_2027,
            PreorderDateSource.PRODUCT_TAGS to MARCH_2027,
            PreorderDateSource.PRODUCT_TITLE to MAY_2027,
            PreorderDateSource.PRODUCT_DESCRIPTION to APRIL_2027,
            PreorderDateSource.TEMPLATE_SUFFIX to JUNE_2027,
        )
    }

    @Test
    fun `takes the order deadline from the first source in precedence order`() {
        val dates = read(
            preorderSignals(
                productTitle = "Order by Feb 1, 2027",
                productDescriptionHtml = "Order by Feb 10, 2027",
            ),
        )

        with(dates) {
            assertThat(orderDeadline).isEqualTo(
                ParsedPreorderDeadlineDate(
                    source = PreorderDateSource.PRODUCT_TITLE,
                    date = LocalDate.of(2027, 2, 1),
                    textMatch = PreorderDateTextMatch(
                        patternName = PreorderDatePatternName.MONTH_DAY_YEAR,
                        compactKeyword = "orderby",
                        keywordOrigin = PreorderDateKeywordOrigin.BUILT_IN_ORDER_DEADLINE_KEYWORDS,
                    ),
                ),
            )
        }
    }

    @Test
    fun `gives every skipped date with its type, source and date`() {
        val dates = read(
            preorderSignals(
                productTitle = "Linen shirt March 2027",
                productDescriptionHtml = "Ships March 2027 or April 2027",
            ),
        )

        assertThat(dates.skippedDates).containsExactly(
            SkippedPreorderDate(
                source = PreorderDateSource.PRODUCT_TITLE,
                dateType = null,
                reason = PreorderDateSkipReason.NO_DATE_KEYWORD,
                candidate = MARCH_2027,
            ),
            SkippedPreorderDate(
                source = PreorderDateSource.PRODUCT_DESCRIPTION,
                dateType = PreorderDateType.SHIP_WINDOW,
                reason = PreorderDateSkipReason.CONFLICTING_DATES,
            ),
        )
    }

    @Test
    fun `reads plan exact times and plan names as separate sources`() {
        val plan = PreorderSellingPlan(
            name = "Pre-order, ships May 2027",
            fulfillmentTrigger = ShopifySellingPlanFulfillmentTrigger.EXACT_TIME,
            fulfillmentExactTime = Instant.parse("2027-03-01T12:00:00Z"),
        )

        val dates = read(preorderSignals(preorderSellingPlans = listOf(plan)))

        assertThat(dates.shipWindows.map { it.source to it.interval }).containsExactly(
            PreorderDateSource.PREORDER_PLAN_EXACT_TIME to MARCH_1_2027,
            PreorderDateSource.PREORDER_PLAN_NAME to MAY_2027,
        )
    }

    private fun preorderSignals(
        optionValues: List<String> = listOf(),
        productTitle: String? = null,
        productDescriptionHtml: String? = null,
        productTags: Set<String> = setOf(),
        templateSuffix: String? = null,
        preorderSellingPlans: List<PreorderSellingPlan> = listOf(),
    ): ProductOptionDateSourceFields {
        return ProductOptionDateSourceFields(
            productSignalFields = ProductPreorderSignalFields(
                title = productTitle,
                descriptionHtml = productDescriptionHtml,
                tags = productTags,
                templateSuffix = templateSuffix,
                variants = listOf(),
            ),
            productOptionSignalFields = VariantPreorderSignalFields(
                posProductOptionId = POS_PRODUCT_OPTION_ID,
                optionValues = optionValues,
                preorderSellingPlans = preorderSellingPlans,
            ),
            faireOptionPreorderDates = null,
        )
    }

    private fun exactTimePlan(fulfillmentExactTime: String): PreorderSellingPlan {
        return PreorderSellingPlan(
            name = "Pre-order",
            fulfillmentTrigger = ShopifySellingPlanFulfillmentTrigger.EXACT_TIME,
            fulfillmentExactTime = Instant.parse(fulfillmentExactTime),
        )
    }

    private fun read(
        preorderSignals: ProductOptionDateSourceFields,
        numericDateOrder: NumericDateOrder = NumericDateOrder.MONTH_FIRST,
    ): PreorderSignalDates {
        return PreorderSignalDateReader.read(
            preorderSignals = preorderSignals,
            dateKeywords = DATE_KEYWORDS,
            numericDateOrder = numericDateOrder,
            today = MID_JANUARY_2027,
        )
    }
}
