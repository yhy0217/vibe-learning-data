package com.faire.layout.retailer_assistant

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.LocalizedProductDataProvider
import com.faire.layout.taxonomy.LayoutLocalizedTaxonomyFetcher
import com.faire.layout.taxonomy.LayoutProductMetafieldsFetcher
import com.faire.layout.taxonomy.ProductTaxonomyAttributeValuesWithStringIdentifiers
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableField
import com.faire.localization.LocalizableStringId
import com.faire.localization.LocalizableStringIdentifier
import com.faire.pdp.PdpSetting.FABRIC_TAXONOMY_ATTRIBUTE_SLUGS
import com.faire.pdp.PdpSetting.LQ_PDP_DIMENSIONS_ATTRIBUTE_SLUG
import com.faire.pdp.PdpSetting.LQ_PDP_FABRIC_ATTRIBUTE_SLUG
import com.faire.pdp.PdpSetting.LQ_PDP_MATERIAL_ATTRIBUTE_SLUG
import com.faire.pdp.PdpSetting.LQ_PDP_WEIGHT_ATTRIBUTE_SLUG
import com.faire.pdp.PdpSetting.MATERIAL_TAXONOMY_ATTRIBUTE_SLUGS
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.LayoutProductOption
import com.faire.proto.data.ProductTaxonomyAttribute
import com.faire.proto.data.ProductTaxonomyAttributeValue
import com.faire.proto.data.ProductTaxonomyAttributeValues
import com.faire.proto.data.RetailerAssistantProduct.ProductAttribute
import com.faire.proto.data.TaxonomyAttributeType
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Measurements
import com.faire.settings.CoreProductListingQualitySettings.GPT_GENERATED_CANDLE_TAXONOMY_ATTRIBUTE_TOKENS
import com.faire.settings.Settings
import com.faire.settings.TaxonomySetting.PRODUCT_LANGUAGE_ATTRIBUTE_230307
import com.faire.taxonomy.ProductMetafield
import com.faire.taxonomy.TaxonomyAttributeRelevance
import com.faire.taxonomy.TaxonomyCoreSettings.INGREDIENTS_ATTRIBUTE_TOKEN
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.UUID

@TagProductArea(ProductArea.AI_TOOLS)
internal class RetailerAssistantProductTextLoaderTest {
    private val transactor = mockk<Transactor>()
    private val session = mockk<ReadSession>(relaxed = true)
    private val settings = mockk<Settings>()
    private val localizedProductDataProvider = mockk<LocalizedProductDataProvider>()
    private val localizedTaxonomyFetcher = mockk<LayoutLocalizedTaxonomyFetcher>()
    private val productMetafieldsFetcher = mockk<LayoutProductMetafieldsFetcher>()

    private val loader = RetailerAssistantProductTextLoader(
        transactor = transactor,
        settings = settings,
        localizedProductDataProvider = localizedProductDataProvider,
        localizedTaxonomyFetcher = localizedTaxonomyFetcher,
        productMetafieldsFetcher = productMetafieldsFetcher,
    )

    private val productLanguageToken = Token.generate<TAXONOMY_ATTRIBUTE>()
    private val ingredientsToken = Token.generate<TAXONOMY_ATTRIBUTE>()
    private var replicaReadCalls = 0

    @BeforeEach
    fun setUp() {
        replicaReadCalls = 0
        every { transactor.callReplicaReadOnly<Any>(any()) } answers {
            replicaReadCalls++
            firstArg<(ReadSession) -> Any>()(session)
        }
        every { localizedTaxonomyFetcher.fetchTaxonomyTypes(session, any(), LocaleKey.FRENCH) } returns mapOf()
        every { productMetafieldsFetcher.getMetafieldsForProducts(session, any()) } returns mapOf()
        every { settings.get(GPT_GENERATED_CANDLE_TAXONOMY_ATTRIBUTE_TOKENS) } returns listOf()
        every { settings.get(PRODUCT_LANGUAGE_ATTRIBUTE_230307) } returns productLanguageToken.id
        every { settings.get(MATERIAL_TAXONOMY_ATTRIBUTE_SLUGS) } returns listOf()
        every { settings.get(FABRIC_TAXONOMY_ATTRIBUTE_SLUGS) } returns listOf()
        every { settings.get(LQ_PDP_FABRIC_ATTRIBUTE_SLUG) } returns ""
        every { settings.get(LQ_PDP_MATERIAL_ATTRIBUTE_SLUG) } returns ""
        every { settings.get(LQ_PDP_DIMENSIONS_ATTRIBUTE_SLUG) } returns ""
        every { settings.get(LQ_PDP_WEIGHT_ATTRIBUTE_SLUG) } returns ""
        every { settings.get(INGREDIENTS_ATTRIBUTE_TOKEN) } returns ingredientsToken
    }

    @Test
    fun `filters hidden generic text attributes before looking up string translations`() {
        val productToken = Token.generate<PRODUCT>()
        val product = LayoutProduct(token = productToken.id)
        val hiddenStringIdentifier = LocalizableStringIdentifier(UUID.randomUUID())
        val visibleUuid = UUID.randomUUID()
        val ingredientsUuid = UUID.randomUUID()
        val visibleStringIdentifier = LocalizableStringIdentifier(visibleUuid)
        val ingredientsStringIdentifier = LocalizableStringIdentifier(ingredientsUuid)
        val visibleStringId = LocalizableStringId(
            rootEntityId = productToken.id,
            field = LocalizableField.PRODUCT_TAXONOMY_ATTRIBUTE_VALUES__STR_VALUE,
            stringId = visibleUuid,
        )
        val ingredientsStringId = LocalizableStringId(
            rootEntityId = productToken.id,
            field = LocalizableField.PRODUCT_TAXONOMY_ATTRIBUTE_VALUES__STR_VALUE,
            stringId = ingredientsUuid,
        )

        every {
            localizedTaxonomyFetcher.fetchProductTaxonomyAttributeValues(
                session = session,
                productTokens = setOf(productToken),
                localeKey = LocaleKey.FRENCH,
            )
        } returns mapOf(
            productToken to listOf(
                textAttribute(
                    token = Token.generate<TAXONOMY_ATTRIBUTE>().id,
                    slug = "ta-hidden-notes",
                    name = "Internal notes",
                    strValue = "Do not translate",
                    displayOnProductPage = false,
                    stringIdentifier = hiddenStringIdentifier,
                ),
                textAttribute(
                    token = Token.generate<TAXONOMY_ATTRIBUTE>().id,
                    slug = "ta-care",
                    name = "Care",
                    strValue = "Hand wash",
                    displayOnProductPage = true,
                    stringIdentifier = visibleStringIdentifier,
                ),
                textAttribute(
                    token = ingredientsToken.id,
                    slug = "ta-ingredients",
                    name = "Ingredients",
                    strValue = "Shea butter",
                    displayOnProductPage = false,
                    stringIdentifier = ingredientsStringIdentifier,
                ),
            ),
        )
        every {
            localizedProductDataProvider.getTaxonomyStrValueStringIds(
                productToken = productToken,
                stringIdentifiers = listOf(visibleStringIdentifier, ingredientsStringIdentifier),
            )
        } returns mapOf(
            visibleStringIdentifier to visibleStringId,
            ingredientsStringIdentifier to ingredientsStringId,
        )
        every {
            localizedProductDataProvider.batchFetchProductStringTranslations(
                stringIdsByProductToken = mapOf(productToken to listOf(visibleStringId, ingredientsStringId)),
                localeKey = LocaleKey.FRENCH,
            )
        } returns mapOf(
            visibleStringId to "Lavage à la main",
            ingredientsStringId to "Beurre de karité",
        )

        val result = loader.load(
            productsByToken = mapOf(productToken to product),
            localeKey = LocaleKey.FRENCH,
            loadsVariationText = false,
        )

        assertThat(result.attributesByProductToken[productToken]).containsExactly(
            ProductAttribute(name = "Care", values = listOf("Lavage à la main")),
            ProductAttribute(name = "Ingredients", values = listOf("Beurre de karité")),
        )
        verify(exactly = 1) {
            localizedProductDataProvider.getTaxonomyStrValueStringIds(
                productToken = productToken,
                stringIdentifiers = listOf(visibleStringIdentifier, ingredientsStringIdentifier),
            )
        }
        verify(exactly = 1) {
            localizedProductDataProvider.batchFetchProductStringTranslations(
                stringIdsByProductToken = mapOf(productToken to listOf(visibleStringId, ingredientsStringId)),
                localeKey = LocaleKey.FRENCH,
            )
        }
    }

    @Test
    fun `loads metafields in the same replica session, applies material and measurement filters unconditionally, and dedups by English name`() {
        val metafieldOnlyProductToken = Token.generate<PRODUCT>()
        val mixedProductToken = Token.generate<PRODUCT>()
        val metafieldOnlyProduct = LayoutProduct(
            token = metafieldOnlyProductToken.id,
            options = listOf(
                LayoutProductOption(
                    measurements = Measurements(
                        massUnit = MassUnit.OUNCES,
                        weight = 4.0,
                        distanceUnit = DistanceUnit.INCHES,
                        length = 5.0,
                    ),
                ),
            ),
        )
        val mixedProduct = LayoutProduct(token = mixedProductToken.id)
        val materialSlug = "ta-home-decor-hard-material"
        every { settings.get(MATERIAL_TAXONOMY_ATTRIBUTE_SLUGS) } returns listOf(materialSlug)

        every {
            localizedTaxonomyFetcher.fetchProductTaxonomyAttributeValues(
                session = session,
                productTokens = setOf(metafieldOnlyProductToken, mixedProductToken),
                localeKey = LocaleKey.FRENCH,
            )
        } returns mapOf(
            mixedProductToken to listOf(
                textAttribute(
                    token = Token.generate<TAXONOMY_ATTRIBUTE>().id,
                    slug = materialSlug,
                    name = "Matériau",
                    englishAttributeName = "Material",
                    strValue = "Céramique",
                    displayOnProductPage = false,
                    stringIdentifier = null,
                ),
                textAttribute(
                    token = Token.generate<TAXONOMY_ATTRIBUTE>().id,
                    slug = "ta-care",
                    name = "Entretien",
                    englishAttributeName = "Care",
                    strValue = "Lavage à la main",
                    displayOnProductPage = true,
                    stringIdentifier = null,
                ),
            ),
        )
        every {
            productMetafieldsFetcher.getMetafieldsForProducts(
                session = session,
                productTokens = setOf(metafieldOnlyProductToken, mixedProductToken),
            )
        } returns mapOf(
            metafieldOnlyProductToken to listOf(
                metafield(metafieldOnlyProductToken, name = "Item weight", value = "4 oz"),
                metafield(metafieldOnlyProductToken, name = "Package length", value = "5 in"),
                metafield(metafieldOnlyProductToken, name = "Country of origin", value = "France"),
            ),
            mixedProductToken to listOf(
                metafield(mixedProductToken, name = "Material", value = "Porcelain"),
                metafield(mixedProductToken, name = "Fabric", value = "Linen"),
                metafield(mixedProductToken, name = " care ", value = "Machine wash"),
                metafield(mixedProductToken, name = "Style", value = "Minimalist"),
            ),
        )
        every {
            localizedProductDataProvider.getTaxonomyStrValueStringIds(
                productToken = mixedProductToken,
                stringIdentifiers = listOf(),
            )
        } returns mapOf()
        every {
            localizedProductDataProvider.batchFetchProductStringTranslations(
                stringIdsByProductToken = mapOf(
                    metafieldOnlyProductToken to listOf(),
                    mixedProductToken to listOf(),
                ),
                localeKey = LocaleKey.FRENCH,
            )
        } returns mapOf()

        val result = loader.load(
            productsByToken = mapOf(
                metafieldOnlyProductToken to metafieldOnlyProduct,
                mixedProductToken to mixedProduct,
            ),
            localeKey = LocaleKey.FRENCH,
            loadsVariationText = false,
        )

        assertThat(result.attributesByProductToken[metafieldOnlyProductToken]).containsExactly(
            ProductAttribute(name = "Country of origin", values = listOf("France")),
        )
        assertThat(result.attributesByProductToken[mixedProductToken]).containsExactly(
            ProductAttribute(name = "Entretien", values = listOf("Lavage à la main")),
            ProductAttribute(name = "Matériau", values = listOf("Céramique")),
            ProductAttribute(name = "Style", values = listOf("Minimalist")),
        )
        assertThat(replicaReadCalls).isEqualTo(1)
    }

    private fun metafield(
        productToken: Token<PRODUCT>,
        name: String,
        value: String,
    ): ProductMetafield = ProductMetafield(
        productToken = productToken,
        name = name,
        value = value,
        relevance = TaxonomyAttributeRelevance.HIGH,
        modelVersion = null,
    )

    private fun textAttribute(
        token: String,
        slug: String,
        name: String,
        strValue: String,
        displayOnProductPage: Boolean,
        stringIdentifier: LocalizableStringIdentifier?,
        englishAttributeName: String? = name,
    ): ProductTaxonomyAttributeValuesWithStringIdentifiers {
        return ProductTaxonomyAttributeValuesWithStringIdentifiers(
            attributeValues = ProductTaxonomyAttributeValues(
                attribute = ProductTaxonomyAttribute(
                    token = token,
                    slug = slug,
                    name = name,
                    type = TaxonomyAttributeType.TEXT,
                    displayOnProductPage = displayOnProductPage,
                ),
                values = listOf(ProductTaxonomyAttributeValue(strValue = strValue)),
            ),
            strValueStringIdentifiers = listOf(stringIdentifier),
            numberOfFractionalDigits = null,
            englishAttributeName = englishAttributeName,
        )
    }
}
