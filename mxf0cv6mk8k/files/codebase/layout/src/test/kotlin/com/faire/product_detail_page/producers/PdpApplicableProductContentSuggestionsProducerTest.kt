package com.faire.product_detail_page.producers

import com.faire.category.ProductCategoryPathIdentifierFetcher
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.layout.persistence.ListingQualityBrandFeatureExclusionQueries
import com.faire.localization.LocaleKey
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.product_detail_page.producers.OnDemandTranslatedDescriptionProducer.OnDemandTranslatedDescription
import com.faire.product_listing_quality.suggestion.ApplicableProductContentSuggestion
import com.faire.product_listing_quality.suggestion.DroppedSuggestionCandidate
import com.faire.product_listing_quality.suggestion.PdpSectionsKnownDropMetric
import com.faire.product_listing_quality.suggestion.PdpSectionsSuggestionTestFixtures.CONTRACT_C1_CATEGORY
import com.faire.product_listing_quality.suggestion.PdpSectionsSuggestionTestFixtures.CONTRACT_CATEGORY_PATH_IDENTIFIER
import com.faire.product_listing_quality.suggestion.PdpSectionsSuggestionTestFixtures.CONTRACT_LIVE_PRODUCT
import com.faire.product_listing_quality.suggestion.PdpSectionsSuggestionTestFixtures.CONTRACT_SUGGESTION
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion.FastlyCropParams
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion.FocusCrop
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion.FocusCropByModelVersion
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion.FocusCropsSuggestion
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion.ProductMarkdownDescription
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductPageResponse.PdpProduct
import com.faire.proto.data.ProductTaxonomyAttributeValues
import com.faire.proto.data.UserTranslatedString
import com.faire.proto.product_listing_quality.BrandFeatureExclusionType
import com.faire.proto.product_listing_quality.BrandFeatureExclusionType.DESCRIPTION_FORMATTING
import com.faire.proto.product_listing_quality.BrandFeatureExclusionType.DESCRIPTION_RECOMMENDATIONS
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.HeroImageRecommendation.ModelVersion
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.MarkdownDescriptionRecommendation
import com.faire.settings.CoreProductListingQualitySettings.ENABLE_FOCUS_ON_HIS_STACKING_261130
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import com.faire.product_listing_quality.suggestion.PdpSectionsKnownDropMetric.Labels as KnownDropLabels

private val PRODUCT_TOKEN = Token.generate<PRODUCT>()
private val BRAND_TOKEN = Token.generate<BRAND>()
private val OTHER_BRAND_TOKEN = Token.generate<BRAND>()
private const val HERO_IMAGE_TOKEN = "i_hero"
private const val GALLERY_IMAGE_TOKEN = "i_gallery"
private const val OPTION_IMAGE_TOKEN = "i_option"
private const val UNSHOWN_IMAGE_TOKEN = "i_unshown"
private val CROP_1X1 = FastlyCropParams(
    preCrop = "776,776,x0,y0,safe",
    canvas = "100.0p,100.0p,offset-x0.0p,offset-y0.0p",
    bgColor = "FFFFFF",
)
private const val LIVE_PLAINTEXT = "handmade ceramic bowls"
private const val CAPITALIZED_PLAINTEXT = "Handmade ceramic bowls"
private const val VALID_MARKDOWN = "handmade **ceramic** bowls"
private const val BARE_URL_MARKDOWN = "See https://www.faire.com for details."
private const val INVALID_MARKDOWN = "See [our site](https://www.faire.com) for details."

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
@ExtendWith(TestMetricsExtension::class)
internal class PdpApplicableProductContentSuggestionsProducerTest {
    private val productCategoryPathIdentifierFetcher = mockk<ProductCategoryPathIdentifierFetcher> {
        every { getAllProductCategoryPathIdentifiers(any()) } returns mapOf()
    }
    private val settings = mockk<Settings> {
        every { get(ENABLE_FOCUS_ON_HIS_STACKING_261130) } returns false
    }
    private val transactor = mockk<Transactor> {
        every { callReplicaReadOnly<Boolean>(any()) } returns false
    }
    private val readSession = mockk<ReadSession>()
    private val producer = PdpApplicableProductContentSuggestionsProducer(
        productCategoryPathIdentifierFetcher,
        settings,
        transactor,
    )

    @BeforeEach
    fun setUp() {
        mockkObject(ListingQualityBrandFeatureExclusionQueries)
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(ListingQualityBrandFeatureExclusionQueries)
    }

    @Test
    fun `keeps markdown that can be applied on the page`() {
        val suggestion = markdownSuggestion(VALID_MARKDOWN)

        val result = producer.produces(
            suggestion = suggestion,
            localeKey = LocaleKey.ENGLISH,
            onDemandTranslatedDescription = resolvedDescription(translated = LIVE_PLAINTEXT),
            visuals = PdpProduct.Visuals(),
            product = Product(),
            attributeValues = listOf(),
            clientRendersVerticalImagery = true,
            productToken = PRODUCT_TOKEN,
            brandToken = BRAND_TOKEN,
        )

        assertThat(result?.suggestion).isEqualTo(suggestion)
    }

    @Test
    fun `keeps markdown that contains a bare URL`() {
        val suggestion = markdownSuggestion(BARE_URL_MARKDOWN)

        val result = producer.produces(
            suggestion = suggestion,
            localeKey = LocaleKey.ENGLISH,
            onDemandTranslatedDescription = resolvedDescription(translated = LIVE_PLAINTEXT),
            visuals = PdpProduct.Visuals(),
            product = Product(),
            attributeValues = listOf(),
            clientRendersVerticalImagery = true,
            productToken = PRODUCT_TOKEN,
            brandToken = BRAND_TOKEN,
        )

        assertThat(result?.suggestion).isEqualTo(suggestion)
    }

    @Test
    fun `drops markdown that fails product-description parse`() {
        val suggestion = markdownSuggestion(INVALID_MARKDOWN)

        val result = producer.produces(
            suggestion = suggestion,
            localeKey = LocaleKey.ENGLISH,
            onDemandTranslatedDescription = resolvedDescription(translated = LIVE_PLAINTEXT),
            visuals = PdpProduct.Visuals(),
            product = Product(),
            attributeValues = listOf(),
            clientRendersVerticalImagery = true,
            productToken = PRODUCT_TOKEN,
            brandToken = BRAND_TOKEN,
        )!!

        assertThat(result.suggestion.markdownDescription).isNull()
    }

    @Test
    fun `drops markdown whose fingerprint differs from the live copy only by capitalization`() {
        val suggestion = markdownSuggestion(VALID_MARKDOWN)

        val result = producer.produces(
            suggestion = suggestion,
            localeKey = LocaleKey.ENGLISH,
            onDemandTranslatedDescription = resolvedDescription(translated = CAPITALIZED_PLAINTEXT),
            visuals = PdpProduct.Visuals(),
            product = Product(),
            attributeValues = listOf(),
            clientRendersVerticalImagery = true,
            productToken = PRODUCT_TOKEN,
            brandToken = BRAND_TOKEN,
        )!!

        assertThat(result.suggestion.markdownDescription).isNull()
    }

    @Test
    fun `does not use the original description as current plaintext`() {
        val suggestion = markdownSuggestion(VALID_MARKDOWN)

        val result = producer.produces(
            suggestion = suggestion,
            localeKey = LocaleKey.ENGLISH,
            onDemandTranslatedDescription = resolvedDescription(original = LIVE_PLAINTEXT),
            visuals = PdpProduct.Visuals(),
            product = Product(),
            attributeValues = listOf(),
            clientRendersVerticalImagery = true,
            productToken = PRODUCT_TOKEN,
            brandToken = BRAND_TOKEN,
        )!!

        assertThat(result.suggestion.markdownDescription).isNull()
    }

    @Test
    fun `drops markdown when the brand is excluded from description formatting`() {
        stubExclusions(BRAND_TOKEN to DESCRIPTION_FORMATTING)
        val suggestion = markdownSuggestion(VALID_MARKDOWN)

        val result = producer.produces(
            suggestion = suggestion,
            localeKey = LocaleKey.ENGLISH,
            onDemandTranslatedDescription = resolvedDescription(translated = LIVE_PLAINTEXT),
            visuals = PdpProduct.Visuals(),
            product = Product(),
            attributeValues = listOf(),
            clientRendersVerticalImagery = true,
            productToken = PRODUCT_TOKEN,
            brandToken = BRAND_TOKEN,
        )!!

        assertThat(result.suggestion.markdownDescription).isNull()
        assertThat(result.droppedCandidates.map { it.reason })
            .containsExactly(DroppedSuggestionCandidate.Reason.BRAND_EXCLUDED)
    }

    @Test
    fun `keeps markdown when a different brand is excluded from description formatting`() {
        stubExclusions(OTHER_BRAND_TOKEN to DESCRIPTION_FORMATTING)
        val suggestion = markdownSuggestion(VALID_MARKDOWN)

        val result = producer.produces(
            suggestion = suggestion,
            localeKey = LocaleKey.ENGLISH,
            onDemandTranslatedDescription = resolvedDescription(translated = LIVE_PLAINTEXT),
            visuals = PdpProduct.Visuals(),
            product = Product(),
            attributeValues = listOf(),
            clientRendersVerticalImagery = true,
            productToken = PRODUCT_TOKEN,
            brandToken = BRAND_TOKEN,
        )

        assertThat(result?.suggestion).isEqualTo(suggestion)
    }

    @Test
    fun `keeps markdown when the brand is excluded from a different feature`() {
        stubExclusions(BRAND_TOKEN to DESCRIPTION_RECOMMENDATIONS)
        val suggestion = markdownSuggestion(VALID_MARKDOWN)

        val result = producer.produces(
            suggestion = suggestion,
            localeKey = LocaleKey.ENGLISH,
            onDemandTranslatedDescription = resolvedDescription(translated = LIVE_PLAINTEXT),
            visuals = PdpProduct.Visuals(),
            product = Product(),
            attributeValues = listOf(),
            clientRendersVerticalImagery = true,
            productToken = PRODUCT_TOKEN,
            brandToken = BRAND_TOKEN,
        )

        assertThat(result?.suggestion).isEqualTo(suggestion)
    }

    @Test
    fun `drops markdown when the brand exclusion lookup fails`() {
        every { transactor.callReplicaReadOnly<Boolean>(any()) } throws IllegalStateException("replica unavailable")
        val suggestion = markdownSuggestion(VALID_MARKDOWN)

        val result = producer.produces(
            suggestion = suggestion,
            localeKey = LocaleKey.ENGLISH,
            onDemandTranslatedDescription = resolvedDescription(translated = LIVE_PLAINTEXT),
            visuals = PdpProduct.Visuals(),
            product = Product(),
            attributeValues = listOf(),
            clientRendersVerticalImagery = true,
            productToken = PRODUCT_TOKEN,
            brandToken = BRAND_TOKEN,
        )!!

        assertThat(result.suggestion.markdownDescription).isNull()
        assertThat(result.droppedCandidates.map { it.reason })
            .containsExactly(DroppedSuggestionCandidate.Reason.BRAND_EXCLUDED)
    }

    @Test
    fun `does not check the brand exclusion when there is no markdown to filter`() {
        producer.produces(
            suggestion = ProductContentSuggestion(productToken = PRODUCT_TOKEN),
            localeKey = LocaleKey.ENGLISH,
            onDemandTranslatedDescription = resolvedDescription(),
            visuals = PdpProduct.Visuals(),
            product = Product(),
            attributeValues = listOf(),
            clientRendersVerticalImagery = true,
            productToken = PRODUCT_TOKEN,
            brandToken = BRAND_TOKEN,
        )

        verify(exactly = 0) { transactor.callReplicaReadOnly<Boolean>(any()) }
    }

    @Test
    fun `keeps FOCUS crops for shown gallery and option photos and drops the rest`() {
        val suggestion = ProductContentSuggestion(
            productToken = PRODUCT_TOKEN,
            focusCrops = FocusCropsSuggestion(
                byImageToken = mapOf(
                    HERO_IMAGE_TOKEN.toToken<IMAGE>() to mixedHeroAndNonHeroCrop(),
                    GALLERY_IMAGE_TOKEN.toToken<IMAGE>() to nonHeroCrop(),
                    OPTION_IMAGE_TOKEN.toToken<IMAGE>() to nonHeroCrop(),
                    UNSHOWN_IMAGE_TOKEN.toToken<IMAGE>() to nonHeroCrop(),
                ),
            ),
        )

        val result = producer.produces(
            suggestion = suggestion,
            localeKey = LocaleKey.ENGLISH,
            onDemandTranslatedDescription = resolvedDescription(),
            visuals = PdpProduct.Visuals(
                images = listOf(
                    Image(token = HERO_IMAGE_TOKEN, type = Image.Type.HERO),
                    Image(token = GALLERY_IMAGE_TOKEN, type = Image.Type.PRODUCT),
                ),
            ),
            product = Product(
                options = listOf(
                    ProductOption(
                        images = listOf(Image(token = OPTION_IMAGE_TOKEN, type = Image.Type.PRODUCT_OPTION)),
                    ),
                ),
            ),
            attributeValues = listOf(),
            clientRendersVerticalImagery = true,
            productToken = PRODUCT_TOKEN,
            brandToken = BRAND_TOKEN,
        )!!

        assertThat(result.suggestion.focusCrops?.byImageToken).isEqualTo(
            mapOf(
                HERO_IMAGE_TOKEN.toToken<IMAGE>() to heroFocusCrop(),
                GALLERY_IMAGE_TOKEN.toToken<IMAGE>() to nonHeroCrop(),
                OPTION_IMAGE_TOKEN.toToken<IMAGE>() to nonHeroCrop(),
            ),
        )
    }

    @Test
    fun `keeps pdp sections whose attribute source matches the taxonomy attribute values`() {
        val result = producePdpSections(
            attributeValues = CONTRACT_LIVE_PRODUCT.attributeValues,
        )

        assertThat(result.suggestion.pdpSections).isEqualTo(CONTRACT_SUGGESTION)
    }

    @Test
    fun `drops pdp sections with an attribute source when no taxonomy attribute values are loaded`() {
        val result = producePdpSections(attributeValues = listOf())

        assertThat(result.suggestion.pdpSections).isNull()
    }

    @Test
    fun `labels overlay metrics with the category-tree c1 not the taxonomy type groupName`() {
        assertThat(CONTRACT_SUGGESTION.source.dropped).isNotEmpty()
        assertThat(CONTRACT_LIVE_PRODUCT.taxonomyType?.groupName).isNotEqualTo(CONTRACT_C1_CATEGORY)
        every {
            productCategoryPathIdentifierFetcher.getAllProductCategoryPathIdentifiers(listOf(PRODUCT_TOKEN))
        } returns mapOf(PRODUCT_TOKEN to setOf(CONTRACT_CATEGORY_PATH_IDENTIFIER))
        val knownDropSlug = CONTRACT_SUGGESTION.source.dropped.first().slug

        val result = producePdpSections(attributeValues = CONTRACT_LIVE_PRODUCT.attributeValues)

        assertThat(result.suggestion.pdpSections).isEqualTo(CONTRACT_SUGGESTION)
        assertThatMetric(PdpSectionsKnownDropMetric)
            .withLabels(
                KnownDropLabels.ATTRIBUTE_SLUG withValue knownDropSlug,
                KnownDropLabels.C1_CATEGORY withValue CONTRACT_C1_CATEGORY,
            )
            .hasCountOf(1)
    }

    private fun producePdpSections(
        attributeValues: List<ProductTaxonomyAttributeValues>,
    ): ApplicableProductContentSuggestion = producer.produces(
        suggestion = ProductContentSuggestion(
            productToken = PRODUCT_TOKEN,
            pdpSections = CONTRACT_SUGGESTION,
        ),
        localeKey = LocaleKey.ENGLISH,
        onDemandTranslatedDescription = resolvedDescription(),
        visuals = PdpProduct.Visuals(),
        product = CONTRACT_LIVE_PRODUCT.copy(attributeValues = listOf()),
        attributeValues = attributeValues,
        clientRendersVerticalImagery = true,
        productToken = PRODUCT_TOKEN,
        brandToken = BRAND_TOKEN,
    )!!

    @Test
    fun `keeps 1x1 non-hero FOCUS crops on a vertical product only when the client renders it square`() {
        val suggestion = ProductContentSuggestion(
            productToken = PRODUCT_TOKEN,
            focusCrops = FocusCropsSuggestion(
                byImageToken = mapOf(GALLERY_IMAGE_TOKEN.toToken<IMAGE>() to nonHeroCrop()),
            ),
        )
        val verticalVisuals = PdpProduct.Visuals(
            images = listOf(
                Image(token = HERO_IMAGE_TOKEN, type = Image.Type.HERO),
                Image(token = GALLERY_IMAGE_TOKEN, type = Image.Type.PRODUCT),
            ),
            showVerticalImage = true,
        )

        val squareClientResult = producer.produces(
            suggestion = suggestion,
            localeKey = LocaleKey.ENGLISH,
            onDemandTranslatedDescription = resolvedDescription(),
            visuals = verticalVisuals,
            product = Product(),
            attributeValues = listOf(),
            clientRendersVerticalImagery = false,
            productToken = PRODUCT_TOKEN,
            brandToken = BRAND_TOKEN,
        )!!
        val verticalClientResult = producer.produces(
            suggestion = suggestion,
            localeKey = LocaleKey.ENGLISH,
            onDemandTranslatedDescription = resolvedDescription(),
            visuals = verticalVisuals,
            product = Product(),
            attributeValues = listOf(),
            clientRendersVerticalImagery = true,
            productToken = PRODUCT_TOKEN,
            brandToken = BRAND_TOKEN,
        )!!

        assertThat(squareClientResult.suggestion.focusCrops?.byImageToken)
            .isEqualTo(mapOf(GALLERY_IMAGE_TOKEN.toToken<IMAGE>() to nonHeroCrop()))
        assertThat(verticalClientResult.suggestion.focusCrops?.byImageToken).isEmpty()
    }

    @ParameterizedTest(name = "stackFocusOnHis={0}")
    @ValueSource(booleans = [false, true])
    fun `keeps hero FOCUS crops for the HIS photo only when FOCUS stacks on HIS`(stackFocusOnHis: Boolean) {
        every { settings.get(ENABLE_FOCUS_ON_HIS_STACKING_261130) } returns stackFocusOnHis
        val suggestion = ProductContentSuggestion(
            productToken = PRODUCT_TOKEN,
            heroImage = ProductContentSuggestion.HeroImageSuggestion(
                image = Image(token = GALLERY_IMAGE_TOKEN, type = Image.Type.PRODUCT),
                hisModelVersion = ModelVersion.HIS_BANDIT_V2,
                focusModelVersion = null,
            ),
            focusCrops = FocusCropsSuggestion(
                byImageToken = mapOf(
                    HERO_IMAGE_TOKEN.toToken<IMAGE>() to mixedHeroAndNonHeroCrop(),
                    GALLERY_IMAGE_TOKEN.toToken<IMAGE>() to mixedHeroAndNonHeroCrop(),
                    OPTION_IMAGE_TOKEN.toToken<IMAGE>() to mixedHeroAndNonHeroCrop(),
                ),
            ),
        )

        val result = producer.produces(
            suggestion = suggestion,
            localeKey = LocaleKey.ENGLISH,
            onDemandTranslatedDescription = resolvedDescription(),
            visuals = PdpProduct.Visuals(
                images = listOf(
                    Image(token = HERO_IMAGE_TOKEN, type = Image.Type.HERO),
                    Image(token = GALLERY_IMAGE_TOKEN, type = Image.Type.PRODUCT),
                ),
            ),
            product = Product(
                options = listOf(
                    ProductOption(
                        images = listOf(Image(token = OPTION_IMAGE_TOKEN, type = Image.Type.PRODUCT_OPTION)),
                    ),
                ),
            ),
            attributeValues = listOf(),
            clientRendersVerticalImagery = true,
            productToken = PRODUCT_TOKEN,
            brandToken = BRAND_TOKEN,
        )!!

        assertThat(result.suggestion.focusCrops?.byImageToken).isEqualTo(
            mapOf(
                HERO_IMAGE_TOKEN.toToken<IMAGE>() to heroFocusCrop(),
                GALLERY_IMAGE_TOKEN.toToken<IMAGE>() to
                    if (stackFocusOnHis) mixedHeroAndNonHeroCrop() else nonHeroCrop(),
                OPTION_IMAGE_TOKEN.toToken<IMAGE>() to nonHeroCrop(),
            ),
        )
    }

    private fun markdownSuggestion(markdownText: String): ProductContentSuggestion {
        return ProductContentSuggestion(
            productToken = PRODUCT_TOKEN,
            markdownDescription = ProductMarkdownDescription(
                markdownText = markdownText,
                originalPlaintextDescription = LIVE_PLAINTEXT,
                localeKey = LocaleKey.ENGLISH,
                modelVersion = MarkdownDescriptionRecommendation.ModelVersion.MARKDOWN_DESCRIPTION_V1,
            ),
        )
    }

    private fun resolvedDescription(
        original: String? = null,
        translated: String? = null,
    ): OnDemandTranslatedDescription {
        return OnDemandTranslatedDescription(
            UserTranslatedString(original = original, translated = translated),
        )
    }

    private fun stubExclusions(vararg excluded: Pair<Token<BRAND>, BrandFeatureExclusionType>) {
        every { transactor.callReplicaReadOnly<Boolean>(any()) } answers {
            firstArg<(ReadSession) -> Boolean>()(readSession)
        }
        every {
            ListingQualityBrandFeatureExclusionQueries.isExcluded(any(), any(), any())
        } answers {
            (secondArg<Token<BRAND>>() to thirdArg<BrandFeatureExclusionType>()) in excluded
        }
    }

    private fun nonHeroCrop(): FocusCropByModelVersion {
        return FocusCropByModelVersion(
            byModelVersion = mapOf(ModelVersion.FOCUS_NON_HERO_V1 to FocusCrop(params1x1 = CROP_1X1)),
        )
    }

    private fun heroFocusCrop(): FocusCropByModelVersion {
        return FocusCropByModelVersion(
            byModelVersion = mapOf(ModelVersion.FOCUS_V3_WB_NON_APPAREL to FocusCrop(params1x1 = CROP_1X1)),
        )
    }

    private fun mixedHeroAndNonHeroCrop(): FocusCropByModelVersion {
        return FocusCropByModelVersion(
            byModelVersion = heroFocusCrop().byModelVersion + nonHeroCrop().byModelVersion,
        )
    }
}
