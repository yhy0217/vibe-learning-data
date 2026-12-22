package com.faire.search_suggestions.producers.typeahead

import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.localization.DateFormatter
import com.faire.localization.FaireDateFormat
import com.faire.localization.StringTranslator
import com.faire.proto.data.SearchSuggestionItemMetadata
import com.faire.proto.layout.LayoutBrand
import com.faire.recommendations.data_providers.BrandTopCategoryPathIdentifiers
import com.faire.recommendations.data_providers.TopBrandCategoryPathIdentifiersProvider
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.util.MissingResourceException

private const val KEY_LAST_ORDERED = "search_suggestions.subtitle.last_ordered"

@TagProductArea(ProductArea.SEARCH_SUGGESTIONS)
internal class BrandSubtitleBuilderTest {

    private val stringTranslator = mockk<StringTranslator>(relaxed = true)
    private val dateFormatter = mockk<DateFormatter>()
    private val topBrandCategoryPathIdentifiersProvider = mockk<TopBrandCategoryPathIdentifiersProvider>(relaxed = true)
    private val clock = TestClock(DateTime(2026, 6, 1, 0, 0))
    private val builder =
        BrandSubtitleBuilder(stringTranslator, dateFormatter, topBrandCategoryPathIdentifiersProvider, clock)

    private val brandToken = "b_brand1".toToken<BRAND>()
    private val brand = LayoutBrand(token = "b_brand1", name = "Brand One")

    @Test
    fun `uses date without year when last ordered this year`() {
        val lastOrderDate = DateTime(2026, 4, 5, 0, 0)
        every { dateFormatter.format(lastOrderDate, FaireDateFormat.SHORT_DATE) } returns "Apr 5"
        every { stringTranslator.get(KEY_LAST_ORDERED, "Apr 5") } returns "Last ordered Apr 5"

        val result = build(lastOrderDate = lastOrderDate)

        assertThat(result.subtitleContent()).isEqualTo("Last ordered Apr 5")
    }

    @Test
    fun `uses date with year when last ordered in a previous year`() {
        val lastOrderDate = DateTime(2025, 4, 5, 0, 0)
        every { dateFormatter.format(lastOrderDate, FaireDateFormat.SHORT_DATE_WITH_YEAR) } returns "Apr 5, 2025"
        every { stringTranslator.get(KEY_LAST_ORDERED, "Apr 5, 2025") } returns "Last ordered Apr 5, 2025"

        val result = build(lastOrderDate = lastOrderDate)

        assertThat(result.subtitleContent()).isEqualTo("Last ordered Apr 5, 2025")
    }

    @ParameterizedTest
    @CsvSource("false, Food & Drink,", "true, Brand \u00B7 Food & Drink, true")
    fun `falls back to top C1 category when primaryCategory is null`(
        heterogeneous: Boolean,
        expectedSubtitle: String,
        expectedInline: Boolean?,
    ) {
        stubTopC1("food_drink")
        every { stringTranslator.get("search_suggestions.primary_category.food_drink") } returns "Food & Drink"

        val result = build(heterogeneous = heterogeneous)

        assertThat(result.subtitleContent()).isEqualTo(expectedSubtitle)
        assertThat(result?.inlineSubtitleOnDesktop).isEqualTo(expectedInline)
    }

    @Test
    fun `maps home_living C1 to home_decor display key`() {
        stubTopC1("home_living")
        every { stringTranslator.get("search_suggestions.primary_category.home_decor") } returns "Home Decor"

        val result = build()

        assertThat(result.subtitleContent()).isEqualTo("Home Decor")
    }

    @Test
    fun `drops category when top C1 is women`() {
        stubTopC1("women")

        assertThat(build()).isNull()
    }

    @Test
    fun `drops category when translation key is missing for unknown C1`() {
        stubTopC1("new_unknown_c1")
        val key = "search_suggestions.primary_category.new_unknown_c1"
        every { stringTranslator.get(key) } throws MissingResourceException("missing", "strings", key)

        assertThat(build()).isNull()
    }

    @Test
    fun `heterogeneous labels the brand, keeps the date, and drops the new products count`() {
        val lastOrderDate = DateTime(2026, 3, 8, 0, 0)
        every { dateFormatter.format(lastOrderDate, any()) } returns "Mar 8"
        every { stringTranslator.get(KEY_LAST_ORDERED, "Mar 8") } returns "Last ordered Mar 8"

        val result = build(
            lastOrderDate = lastOrderDate,
            newProductsCount = 4L,
            heterogeneous = true,
        )

        assertThat(result.subtitleContent()).isEqualTo("Brand \u00B7 Last ordered Mar 8")
        assertThat(result?.inlineSubtitleOnDesktop).isTrue()
    }

    @Test
    fun `heterogeneous keeps the label alone when there is no date and no category`() {
        stubTopC1("women")

        assertThat(build(heterogeneous = true).subtitleContent()).isEqualTo("Brand")
    }

    private fun build(
        lastOrderDate: DateTime? = null,
        newProductsCount: Long? = null,
        heterogeneous: Boolean = false,
    ): SearchSuggestionItemMetadata? {
        every { stringTranslator.get("search_suggestions.subtitle.brand") } returns "Brand"
        return builder.buildMetadata(
            brand = brand,
            brandToken = brandToken,
            lastOrderDates = BrandLastOrderDates(listOfNotNull(lastOrderDate?.let { brandToken to it }).toMap()),
            newProductsCounts = BrandNewProductsCounts(
                listOfNotNull(newProductsCount?.let { brandToken to it }).toMap(),
            ),
            heterogeneous = heterogeneous,
        )
    }

    private fun stubTopC1(c1: String) {
        every { topBrandCategoryPathIdentifiersProvider.getByBrandToken(brandToken) } returns
            BrandTopCategoryPathIdentifiers(c1PathIdentifier = c1, c2PathIdentifier = "", c3PathIdentifier = "")
    }

    private fun SearchSuggestionItemMetadata?.subtitleContent(): String? =
        this?.subtitle?.slateTextSegments?.single()?.content
}
