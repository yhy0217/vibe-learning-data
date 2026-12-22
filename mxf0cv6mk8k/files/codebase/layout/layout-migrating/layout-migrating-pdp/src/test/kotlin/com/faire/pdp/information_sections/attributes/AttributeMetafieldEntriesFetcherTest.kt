package com.faire.pdp.information_sections.attributes

import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.DoubleFormatter
import com.faire.localization.StringTranslator
import com.faire.product.translation.MadeInUserTranslationFetcher
import com.faire.proto.data.Product
import com.faire.proto.data.ProductTaxonomyAttribute
import com.faire.proto.data.ProductTaxonomyAttributeValues
import com.faire.settings.CoreProductListingQualitySettings.GPT_GENERATED_CANDLE_TAXONOMY_ATTRIBUTE_TOKENS
import com.faire.settings.Settings
import com.faire.settings.TaxonomySetting.PRODUCT_LANGUAGE_ATTRIBUTE_230307
import com.faire.taxonomy.EcoFriendlyTaxonomyUtils
import com.faire.taxonomy.TaxonomyAttributeAndValuesLoader
import com.faire.taxonomy.TaxonomyCoreSettings.FOOD_AND_BEVERAGE_CONTAINS_ATTRIBUTE_TOKEN
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val GPT_ATTRIBUTE_TOKEN = "gpt-attr"
private const val REGULAR_ATTRIBUTE_TOKEN = "regular-attr"

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class AttributeMetafieldEntriesFetcherTest {

    private val mockMadeInUserTranslationFetcher = mockk<MadeInUserTranslationFetcher>()
    private val mockStringTranslator = mockk<StringTranslator>()
    private val mockEcoFriendlyTaxonomyUtils = mockk<EcoFriendlyTaxonomyUtils>()
    private val mockSettings = mockk<Settings>()
    private val mockTaxonomyLoader = mockk<TaxonomyAttributeAndValuesLoader>()
    private val mockDoubleFormatter = mockk<DoubleFormatter>()

    private val fetcher = AttributeMetafieldEntriesFetcher(
        mockMadeInUserTranslationFetcher,
        mockStringTranslator,
        mockEcoFriendlyTaxonomyUtils,
        mockSettings,
        mockTaxonomyLoader,
        mockDoubleFormatter,
    )

    @BeforeEach
    fun setup() {
        every { mockEcoFriendlyTaxonomyUtils.ecoFriendlyTaxonomyAttributeTokens() } returns listOf()
        every { mockSettings.get(GPT_GENERATED_CANDLE_TAXONOMY_ATTRIBUTE_TOKENS) } returns listOf()
        every { mockSettings.get(FOOD_AND_BEVERAGE_CONTAINS_ATTRIBUTE_TOKEN) } returns "contains-token".toToken()
        every { mockSettings.get(PRODUCT_LANGUAGE_ATTRIBUTE_230307) } returns "prod-lang"
        every { mockStringTranslator.get(key = any(), formatArgs = anyVararg()) } answers {
            val args = secondArg<Array<Any?>>()
            if (args.size >= 2) "${args[0]}: ${args[1]}" else args.joinToString(": ")
        }
        every { mockStringTranslator.concatenateListWithAnd(any()) } answers { firstArg<List<String>>().joinToString(", ") }
    }

    @Test
    fun `filterProductAttributeValues filters out attributes not for display on product page`() {
        val productLanguageToken = "product-language".toToken<TAXONOMY_ATTRIBUTE>()

        val displayAttribute = createAttributeValue("display-attr", displayOnProductPage = true)
        val hiddenAttribute = createAttributeValue("hidden-attr", displayOnProductPage = false)

        val result = fetcher.filterProductAttributeValues(
            listOf(displayAttribute, hiddenAttribute),
            productLanguageToken = productLanguageToken,
        )

        assertThat(result).hasSize(1)
        assertThat(result[0].attribute?.token).isEqualTo("display-attr")
    }

    @Test
    fun `filterProductAttributeValues filters out eco-friendly attributes`() {
        val productLanguageToken = "product-language".toToken<TAXONOMY_ATTRIBUTE>()
        val ecoFriendlyToken = "eco-friendly".toToken<TAXONOMY_ATTRIBUTE>()
        every { mockEcoFriendlyTaxonomyUtils.ecoFriendlyTaxonomyAttributeTokens() } returns listOf(ecoFriendlyToken)

        val regularAttribute = createAttributeValue(REGULAR_ATTRIBUTE_TOKEN)
        val ecoFriendlyAttribute = createAttributeValue("eco-friendly")

        val result = fetcher.filterProductAttributeValues(
            listOf(regularAttribute, ecoFriendlyAttribute),
            productLanguageToken = productLanguageToken,
        )

        assertThat(result).hasSize(1)
        assertThat(result[0].attribute!!.token).isEqualTo(REGULAR_ATTRIBUTE_TOKEN)
    }

    @Test
    fun `filterProductAttributeValues filters out product language attribute`() {
        val productLanguageToken = "product-language".toToken<TAXONOMY_ATTRIBUTE>()

        val regularAttribute = createAttributeValue(REGULAR_ATTRIBUTE_TOKEN)
        val languageAttribute = createAttributeValue("product-language")

        val result = fetcher.filterProductAttributeValues(
            listOf(regularAttribute, languageAttribute),
            productLanguageToken = productLanguageToken,
        )

        assertThat(result).hasSize(1)
        assertThat(result[0].attribute!!.token).isEqualTo(REGULAR_ATTRIBUTE_TOKEN)
    }

    @Test
    fun `filterProductAttributeValues excludes diet and production attributes`() {
        val productLanguageToken = "product-language".toToken<TAXONOMY_ATTRIBUTE>()

        val dietAttribute = createAttributeValue("diet-attr", slug = "ta-diet")
        val productionAttribute = createAttributeValue("production-attr", slug = "ta-production")
        val regularAttribute = createAttributeValue(REGULAR_ATTRIBUTE_TOKEN)

        val result = fetcher.filterProductAttributeValues(
            listOf(dietAttribute, productionAttribute, regularAttribute),
            productLanguageToken = productLanguageToken,
        )

        assertThat(result).hasSize(1)
        assertThat(result[0].attribute!!.token).isEqualTo(REGULAR_ATTRIBUTE_TOKEN)
    }

    @Test
    fun `filterProductAttributeValues excludes GPT generated attributes`() {
        val productLanguageToken = "product-language".toToken<TAXONOMY_ATTRIBUTE>()
        every { mockSettings.get(GPT_GENERATED_CANDLE_TAXONOMY_ATTRIBUTE_TOKENS) } returns listOf(GPT_ATTRIBUTE_TOKEN)

        val gptAttribute = createAttributeValue(GPT_ATTRIBUTE_TOKEN)
        val regularAttribute = createAttributeValue(REGULAR_ATTRIBUTE_TOKEN)

        val result = fetcher.filterProductAttributeValues(
            listOf(gptAttribute, regularAttribute),
            productLanguageToken = productLanguageToken,
        )

        assertThat(result.map { it.attribute!!.token }).containsExactly(REGULAR_ATTRIBUTE_TOKEN)
    }

    @Test
    fun `generateEntries excludes GPT generated attributes`() {
        every { mockSettings.get(GPT_GENERATED_CANDLE_TAXONOMY_ATTRIBUTE_TOKENS) } returns listOf(GPT_ATTRIBUTE_TOKEN)

        val result = fetcher.generateEntries(
            product = Product(
                attributeValues = listOf(
                    createAttributeValue(GPT_ATTRIBUTE_TOKEN),
                    createAttributeValue(REGULAR_ATTRIBUTE_TOKEN),
                ),
            ),
            madeInCountry = null,
            taxonomyAttributes = mapOf(),
        )

        assertThat(result.map { it.attribute!!.name!!.translated }).containsExactly("Test Attribute $REGULAR_ATTRIBUTE_TOKEN")
    }

    @Test
    fun `generateDetailsAttributeEntries sorts entries alphabetically`() {
        val product = Product(
            attributeValues = listOf(
                createAttributeValue("ta-scent", name = "Zebra"),
                createAttributeValue("ta-burn-time", name = "Apple"),
            ),
        )

        val result = fetcher.generateDetailsAttributeEntries(product = product)

        assertThat(result).hasSize(2)
        assertThat(result[0].attribute?.name?.translated).contains("Apple")
        assertThat(result[1].attribute?.name?.translated).contains("Zebra")
    }

    private fun createAttributeValue(
        token: String,
        displayOnProductPage: Boolean = true,
        slug: String? = null,
        name: String = "Test Attribute $token",
    ): ProductTaxonomyAttributeValues {
        return ProductTaxonomyAttributeValues(
            attribute = ProductTaxonomyAttribute(
                token = token,
                displayOnProductPage = displayOnProductPage,
                slug = slug,
                name = name,
            ),
            values = listOf(),
        )
    }
}
