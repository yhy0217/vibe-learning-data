package com.faire.layout.product_page

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.BrandPageSearchContext
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class BrandPageSearchContextValidatorTest {
    private val validContext = BrandPageSearchContext(
        query = "candles",
        filterKeys = listOf(),
    )

    @Test
    fun `keeps a valid context`() {
        assertThat(BrandPageSearchContextValidator.validate(validContext)).isEqualTo(validContext)
    }

    @Test
    fun `keeps the origin`() {
        val context = validContext.copy(origin = BrandPageSearchContext.Origin.SUGGESTIONS)

        assertThat(BrandPageSearchContextValidator.validate(context)?.origin)
            .isEqualTo(BrandPageSearchContext.Origin.SUGGESTIONS)
    }

    @Test
    fun `drops a missing context`() {
        assertThat(BrandPageSearchContextValidator.validate(null)).isNull()
    }

    @Test
    fun `drops a context without a query`() {
        assertThat(BrandPageSearchContextValidator.validate(validContext.copy(query = null))).isNull()
    }

    @Test
    fun `drops a context with a blank query`() {
        assertThat(BrandPageSearchContextValidator.validate(validContext.copy(query = "   "))).isNull()
    }

    @Test
    fun `trims the query`() {
        val validated = BrandPageSearchContextValidator.validate(validContext.copy(query = "  candles  "))

        assertThat(validated?.query).isEqualTo("candles")
    }

    @Test
    fun `keeps a query at the length limit`() {
        val query = "a".repeat(200)

        assertThat(BrandPageSearchContextValidator.validate(validContext.copy(query = query))?.query)
            .isEqualTo(query)
    }

    @Test
    fun `drops a context whose query is over the length limit instead of truncating it`() {
        assertThat(BrandPageSearchContextValidator.validate(validContext.copy(query = "a".repeat(201)))).isNull()
    }

    @Test
    fun `drops a context with more than a hundred filter keys`() {
        val filterKeys = (1..101).map { "category:c$it" }

        assertThat(BrandPageSearchContextValidator.validate(validContext.copy(filterKeys = filterKeys))).isNull()
    }

    @Test
    fun `keeps a hundred filter keys`() {
        val filterKeys = (1..100).map { "category:c$it" }

        assertThat(BrandPageSearchContextValidator.validate(validContext.copy(filterKeys = filterKeys))?.filterKeys)
            .isEqualTo(filterKeys)
    }

    @Test
    fun `forwards all filter keys without restricting prefixes`() {
        val filterKeys = listOf(
            "category:Home Decor",
            "sorting:newest",
            "wholesale_price:under_10",
            "ship_date:within_3_days",
            "brand:b_123",
            "sale:true",
            "maker_minimum:under_100",
        )

        val validated = BrandPageSearchContextValidator.validate(validContext.copy(filterKeys = filterKeys))!!

        assertThat(validated.filterKeys).containsExactlyElementsOf(filterKeys)
    }

    @Test
    fun `drops a blank bQ that the product page GETs turn into a context`() {
        val fromGetParams = BrandPageSearchContextFactory.fromBrandSearchParams(
            brandSearchQuery = "  ",
            brandSearchFilters = listOf("category:Home Decor"),
        )

        assertThat(BrandPageSearchContextValidator.validate(fromGetParams)).isNull()
    }

    @Test
    fun `trims bQ and forwards all bF keys from the product page GETs`() {
        val fromGetParams = BrandPageSearchContextFactory.fromBrandSearchParams(
            brandSearchQuery = " candles ",
            brandSearchFilters = listOf("category:Home Decor", "ship_date:within_3_days", "brand:b_1"),
        )

        assertThat(BrandPageSearchContextValidator.validate(fromGetParams)).isEqualTo(
            BrandPageSearchContext(
                query = "candles",
                filterKeys = listOf("category:Home Decor", "ship_date:within_3_days", "brand:b_1"),
            ),
        )
    }
}
