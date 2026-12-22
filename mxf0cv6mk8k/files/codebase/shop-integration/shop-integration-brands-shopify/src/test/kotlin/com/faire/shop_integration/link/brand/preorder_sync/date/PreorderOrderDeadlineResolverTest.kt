package com.faire.shop_integration.link.brand.preorder_sync.date

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.link.brand.preorder_sync.date.pattern.PreorderDatePatternName
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.time.LocalDate

private val SHIP_WINDOW = DateInterval(start = LocalDate.of(2027, 3, 1), end = LocalDate.of(2027, 3, 31))
private val BRAND_ORDER_DEADLINE = LocalDate.of(2027, 2, 20)

@TagProductArea(ProductArea.PREORDERS)
internal class PreorderOrderDeadlineResolverTest {
    @ParameterizedTest
    @ValueSource(strings = ["2027-02-01", "2027-03-01"])
    fun `keeps a text deadline on or before the ship window start`(textOrderDeadline: String) {
        val titleOrderDeadline = titleOrderDeadline(LocalDate.parse(textOrderDeadline))

        val resolution = resolve(textOrderDeadline = titleOrderDeadline)

        assertThat(resolution).isEqualTo(OrderDeadlineResolution(orderDeadline = titleOrderDeadline, skipReason = null))
    }

    @Test
    fun `moves a text deadline after the ship window start back to the start, keeping its source`() {
        val resolution = resolve(textOrderDeadline = titleOrderDeadline(LocalDate.of(2027, 3, 10)))

        assertThat(resolution).isEqualTo(
            OrderDeadlineResolution(
                orderDeadline = ParsedPreorderDeadlineDate(
                    source = PreorderDateSource.PRODUCT_TITLE,
                    date = SHIP_WINDOW.start,
                    textMatch = null,
                ),
                skipReason = PreorderDateSkipReason.AFTER_SHIP_WINDOW_START,
            ),
        )
    }

    @Test
    fun `uses the brand deadline rule as given when the text has no deadline`() {
        val resolution = resolve(textOrderDeadline = null, brandOrderDeadline = BRAND_ORDER_DEADLINE)

        assertThat(resolution).isEqualTo(
            OrderDeadlineResolution(
                orderDeadline = ParsedPreorderDeadlineDate(
                    source = PreorderDateSource.BRAND_DEADLINE_RULE,
                    date = BRAND_ORDER_DEADLINE,
                    textMatch = null,
                ),
                skipReason = null,
            ),
        )
    }

    @Test
    fun `gives no deadline when neither the text nor the brand has one`() {
        val resolution = resolve(textOrderDeadline = null, brandOrderDeadline = null)

        assertThat(resolution).isEqualTo(OrderDeadlineResolution(orderDeadline = null, skipReason = null))
    }

    @Test
    fun `prefers the text deadline over the brand deadline`() {
        val titleOrderDeadline = titleOrderDeadline(LocalDate.of(2027, 2, 1))

        val resolution = resolve(textOrderDeadline = titleOrderDeadline, brandOrderDeadline = BRAND_ORDER_DEADLINE)

        assertThat(resolution.orderDeadline).isEqualTo(titleOrderDeadline)
    }

    private fun resolve(
        textOrderDeadline: ParsedPreorderDeadlineDate?,
        brandOrderDeadline: LocalDate? = null,
    ): OrderDeadlineResolution {
        return PreorderOrderDeadlineResolver.resolve(
            textOrderDeadline = textOrderDeadline,
            shipWindow = SHIP_WINDOW,
            brandOrderDeadline = brandOrderDeadline,
        )
    }

    private fun titleOrderDeadline(date: LocalDate): ParsedPreorderDeadlineDate {
        return ParsedPreorderDeadlineDate(
            source = PreorderDateSource.PRODUCT_TITLE,
            date = date,
            textMatch = PreorderDateTextMatch(
                patternName = PreorderDatePatternName.MONTH_DAY_YEAR,
                compactKeyword = "orderby",
                keywordOrigin = PreorderDateKeywordOrigin.BUILT_IN_ORDER_DEADLINE_KEYWORDS,
            ),
        )
    }
}
