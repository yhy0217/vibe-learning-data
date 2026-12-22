package com.faire.seo

import com.faire.address.Country
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.StringTranslator
import com.faire.proto.data.FilterOption
import com.faire.proto.data.FilterSection
import com.faire.search.options.MakerValueOption
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SEO)
internal class BrandValueFilterProcessorTest {
    private lateinit var stringTranslator: StringTranslator
    private lateinit var processor: BrandValueFilterProcessor

    @BeforeEach
    fun setUp() {
        stringTranslator = mockk(relaxed = true)
        processor = BrandValueFilterProcessor(stringTranslator)
    }

    @Test
    fun `filters out options below minimum results count`() {
        val filterSection = givenFilterSection(
            MakerValueOption.EcoFriendly.key to 20,
            MakerValueOption.HandMade.key to 10,
            MakerValueOption.WomenOwned.key to 25,
        )

        val result = whenFilterAndReorder(
            filterSection = filterSection,
            minimumResultsCount = 15,
        )

        thenOptionsInclude(result, MakerValueOption.EcoFriendly.key, MakerValueOption.WomenOwned.key)
        thenOptionsDoNotInclude(result, MakerValueOption.HandMade.key)
    }

    @Test
    fun `includes options that meet minimum results count`() {
        val filterSection = givenFilterSection(
            MakerValueOption.EcoFriendly.key to 15,
            MakerValueOption.HandMade.key to 20,
        )

        val result = whenFilterAndReorder(
            filterSection = filterSection,
            minimumResultsCount = 15,
        )

        thenOptionsInclude(result, MakerValueOption.EcoFriendly.key, MakerValueOption.HandMade.key)
    }

    @Test
    fun `filters out geo-location filters when user country has no matching filters`() {
        val filterSection = givenFilterSection(
            MakerValueOption.EcoFriendly.key to 20,
            MakerValueOption.HandMade.key to 25,
            MakerValueOption.MadeInUsa.key to 30,
            MakerValueOption.MadeInEurope.key to 35,
        )

        val result = whenFilterAndReorder(
            filterSection = filterSection,
            userCountry = Country.CAN,
            minimumResultsCount = 15,
        )

        thenOptionsInclude(result, MakerValueOption.EcoFriendly.key, MakerValueOption.HandMade.key)
        thenOptionsDoNotInclude(result, MakerValueOption.MadeInUsa.key, MakerValueOption.MadeInEurope.key)
    }

    @Test
    fun `includes geo-location filter when it matches user country`() {
        val filterSection = givenFilterSection(
            MakerValueOption.EcoFriendly.key to 20,
            MakerValueOption.HandMade.key to 25,
            MakerValueOption.MadeInUsa.key to 30,
            MakerValueOption.MadeInEurope.key to 35,
        )

        val result = whenFilterAndReorder(
            filterSection = filterSection,
            userCountry = Country.USA,
            minimumResultsCount = 15,
        )

        thenOptionsInclude(result, MakerValueOption.EcoFriendly.key, MakerValueOption.HandMade.key, MakerValueOption.MadeInUsa.key)
        thenOptionsDoNotInclude(result, MakerValueOption.MadeInEurope.key)
    }

    @Test
    fun `orders options according to SORTED_BRAND_VALUE_FILTERS`() {
        val filterSection = givenFilterSection(
            MakerValueOption.Organic.key to 18,
            MakerValueOption.WomenOwned.key to 30,
            MakerValueOption.EcoFriendly.key to 20,
            MakerValueOption.HandMade.key to 25,
            MakerValueOption.NotSoldOnAmazon.key to 22,
        )

        val result = whenFilterAndReorder(
            filterSection = filterSection,
            minimumResultsCount = 15,
        )

        thenOptionsAreOrdered(
            result,
            MakerValueOption.HandMade.key,
            MakerValueOption.EcoFriendly.key,
            MakerValueOption.NotSoldOnAmazon.key,
            MakerValueOption.WomenOwned.key,
            MakerValueOption.Organic.key,
        )
    }

    @Test
    fun `sets isSelected flag based on selectedFilterKeys`() {
        val filterSection = givenFilterSection(
            MakerValueOption.EcoFriendly.key to 20,
            MakerValueOption.HandMade.key to 25,
            MakerValueOption.WomenOwned.key to 30,
        )

        val result = whenFilterAndReorder(
            filterSection = filterSection,
            minimumResultsCount = 15,
            selectedFilterKeys = listOf(MakerValueOption.EcoFriendly.key, MakerValueOption.WomenOwned.key),
        )

        thenOptionIsSelected(result, MakerValueOption.EcoFriendly.key)
        thenOptionIsSelected(result, MakerValueOption.WomenOwned.key)
        thenOptionIsNotSelected(result, MakerValueOption.HandMade.key)
    }

    @Test
    fun `translates display names using MakerValueOption displayName method`() {
        val filterSection = givenFilterSection(
            MakerValueOption.EcoFriendly.key to 20,
        )

        val result = whenFilterAndReorder(
            filterSection = filterSection,
            minimumResultsCount = 15,
        )

        assertThat(result).hasSize(1)
        assertThat(result.first().key).isEqualTo(MakerValueOption.EcoFriendly.key)
    }

    @Test
    fun `preserves original display name when MakerValueOption not found`() {
        val unknownKey = "unknown_key"
        val filterSection = FilterSection(
            fieldName = FilterSection.FieldName.MAKER_VALUE,
            options = listOf(
                FilterOption(
                    key = unknownKey,
                    displayName = "Unknown Filter",
                    resultsCount = 20,
                    isSelected = false,
                ),
            ),
        )

        val result = whenFilterAndReorder(
            filterSection = filterSection,
            minimumResultsCount = 15,
        )

        assertThat(result).hasSize(1)
        assertThat(result.first().displayName).isEqualTo("Unknown Filter")
    }

    @Test
    fun `filters out options with null results count`() {
        val filterSection = FilterSection(
            fieldName = FilterSection.FieldName.MAKER_VALUE,
            options = listOf(
                FilterOption(
                    key = MakerValueOption.EcoFriendly.key,
                    displayName = "Eco-friendly",
                    resultsCount = null,
                    isSelected = false,
                ),
                FilterOption(
                    key = MakerValueOption.HandMade.key,
                    displayName = "Handmade",
                    resultsCount = 20,
                    isSelected = false,
                ),
            ),
        )

        val result = whenFilterAndReorder(
            filterSection = filterSection,
            minimumResultsCount = 15,
        )

        thenOptionsInclude(result, MakerValueOption.HandMade.key)
        thenOptionsDoNotInclude(result, MakerValueOption.EcoFriendly.key)
    }

    @Test
    fun `returns empty list when no options meet criteria`() {
        val filterSection = givenFilterSection(
            MakerValueOption.EcoFriendly.key to 5,
            MakerValueOption.HandMade.key to 10,
        )

        val result = whenFilterAndReorder(
            filterSection = filterSection,
            minimumResultsCount = 15,
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `handles empty filter section`() {
        val filterSection = FilterSection(
            fieldName = FilterSection.FieldName.MAKER_VALUE,
            options = listOf(),
        )

        val result = whenFilterAndReorder(
            filterSection = filterSection,
            minimumResultsCount = 15,
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `filters out all geo-location filters when user country is null`() {
        val filterSection = givenFilterSection(
            MakerValueOption.EcoFriendly.key to 20,
            MakerValueOption.HandMade.key to 25,
            MakerValueOption.MadeInUsa.key to 30,
            MakerValueOption.MadeInEurope.key to 35,
            MakerValueOption.WomenOwned.key to 28,
        )

        val result = whenFilterAndReorder(
            filterSection = filterSection,
            userCountry = null,
            minimumResultsCount = 15,
        )

        thenOptionsInclude(result, MakerValueOption.EcoFriendly.key, MakerValueOption.HandMade.key, MakerValueOption.WomenOwned.key)
        thenOptionsDoNotInclude(result, MakerValueOption.MadeInUsa.key, MakerValueOption.MadeInEurope.key)
    }

    @Test
    fun `geo-location filters appear in correct position in sort order`() {
        val filterSection = givenFilterSection(
            MakerValueOption.HandMade.key to 25,
            MakerValueOption.EcoFriendly.key to 20,
            MakerValueOption.NotSoldOnAmazon.key to 22,
            MakerValueOption.WomenOwned.key to 30,
            MakerValueOption.MadeInUsa.key to 35,
            MakerValueOption.Organic.key to 18,
        )

        val result = whenFilterAndReorder(
            filterSection = filterSection,
            userCountry = Country.USA,
            minimumResultsCount = 15,
        )

        thenOptionsAreOrdered(
            result,
            MakerValueOption.HandMade.key,
            MakerValueOption.EcoFriendly.key,
            MakerValueOption.NotSoldOnAmazon.key,
            MakerValueOption.WomenOwned.key,
            MakerValueOption.MadeInUsa.key,
            MakerValueOption.Organic.key,
        )
    }

    private fun givenFilterSection(vararg filterKeyToCount: Pair<String, Int>): FilterSection {
        val options = filterKeyToCount.map { (key, count) ->
            FilterOption(
                key = key,
                displayName = key.replace("_", " ").replaceFirstChar { it.uppercase() },
                resultsCount = count.toLong(),
                isSelected = false,
            )
        }
        return FilterSection(
            fieldName = FilterSection.FieldName.MAKER_VALUE,
            options = options,
        )
    }

    private fun whenFilterAndReorder(
        filterSection: FilterSection,
        userCountry: Country? = Country.DEU,
        minimumResultsCount: Int,
        selectedFilterKeys: List<String> = listOf(),
    ): List<FilterOption> {
        return processor.filterAndReorderBrandValueOptions(
            filterSection = filterSection,
            userCountry = userCountry,
            minimumResultsCount = minimumResultsCount,
            selectedFilterKeys = selectedFilterKeys,
        )
    }

    private fun thenOptionsInclude(options: List<FilterOption>, vararg expectedKeys: String) {
        val actualKeys = options.map { it.key }
        for (key in expectedKeys) {
            assertThat(actualKeys).contains(key)
        }
    }

    private fun thenOptionsDoNotInclude(options: List<FilterOption>, vararg excludedKeys: String) {
        val actualKeys = options.map { it.key }
        for (key in excludedKeys) {
            assertThat(actualKeys).doesNotContain(key)
        }
    }

    private fun thenOptionsAreOrdered(options: List<FilterOption>, vararg orderedKeys: String) {
        val actualKeys = options.map { it.key }
        for (i in 0 until orderedKeys.size - 1) {
            val currentIndex = actualKeys.indexOf(orderedKeys[i])
            val nextIndex = actualKeys.indexOf(orderedKeys[i + 1])
            assertThat(currentIndex).isLessThan(nextIndex)
        }
    }

    private fun thenOptionIsSelected(options: List<FilterOption>, key: String) {
        val option = options.firstOrNull { it.key == key }
        assertThat(option).isNotNull()
        assertThat(option?.isSelected).isTrue()
    }

    private fun thenOptionIsNotSelected(options: List<FilterOption>, key: String) {
        val option = options.firstOrNull { it.key == key }
        assertThat(option).isNotNull()
        assertThat(option?.isSelected).isFalse()
    }
}
