package com.faire.layout_compiler.product_tiles.rendering

import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.product_tiles.container.ContainerConfiguration
import com.faire.layout.product_tiles.container.ContainerKey
import com.faire.layout.product_tiles.policy.MediaAspectRatio
import com.faire.layout.product_tiles.policy.MediaPolicy
import com.faire.layout.product_tiles.policy.ProductTilePolicy
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.product_tiles.presentation.toProto
import com.faire.layout_compiler.product_tiles.producers.ContainerPortraitProducer
import com.faire.layout_compiler.product_tiles.producers.ProductTileContainerData
import com.faire.localization.LocaleKey
import com.faire.product_listing_quality.ExperimentationStatus
import com.faire.product_listing_quality.ListingQualityProductExperimentation
import com.faire.product_listing_quality.suggestion.ApplicableProductContentSuggestion
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion.FastlyCropParams
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion.FocusCrop
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion.FocusCropByModelVersion
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion.FocusCropsSuggestion
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion.HeroImageSuggestion
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion.HigherResReplacementSuggestion
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion.TitleSuggestion
import com.faire.product_listing_quality.suggestion.ProductSuggestionModelVersions
import com.faire.proto.data.Image
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.HeroImageRecommendation.ModelVersion
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.HigherResReplacementRecommendation
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.TitleRecommendation
import com.faire.settings.CoreProductListingQualitySettings.ENABLE_FOCUS_V3_1_APPAREL_RETAILER_EXPERIENCE_261015
import com.faire.settings.CoreProductListingQualitySettings.ENABLE_HIS_BANDIT_V3_RETAILER_EXPERIENCE_261130
import com.faire.settings.CoreProductListingQualitySettings.ENABLE_PINCER_V2_RETAILER_EXPERIENCE_261124
import com.faire.settings.CoreProductListingQualitySettings.ENABLE_TITLE_V4_RETAILER_EXPERIENCE_260928
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val FIRST_CONTAINER = "FirstRecommender"
private const val PORTRAIT_CONTAINER = "PortraitRecommender"
private const val IMPRESSION_ID = "imp_1"
private const val SUGGESTED_URL = "https://cdn.faire.com/fastly/suggested.jpg"
private const val ORIGINAL_URL = "https://cdn.faire.com/original.jpg"
private const val OPTION_IMAGE_URL = "https://cdn.faire.com/option.jpg"
private const val SUGGESTED_TITLE = "Suggested title"
private const val PIXELS = 200L

private val FOCUS_SETTING_NAME = ENABLE_FOCUS_V3_1_APPAREL_RETAILER_EXPERIENCE_261015.name
private val HIS_SETTING_NAME = ENABLE_HIS_BANDIT_V3_RETAILER_EXPERIENCE_261130.name
private val PINCER_SETTING_NAME = ENABLE_PINCER_V2_RETAILER_EXPERIENCE_261124.name
private val TITLE_SETTING_NAME = ENABLE_TITLE_V4_RETAILER_EXPERIENCE_260928.name

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class ContainerProductSettingsToAssignOnViewProducerTest {
    private val productExperimentation = mockk<ListingQualityProductExperimentation>()
    private val producer = ContainerProductSettingsToAssignOnViewProducer(productExperimentation)
    private val portraitProducer = ContainerPortraitProducer(mockk(), mockk())
    private val croppedBestImagesProducer = ContainerCroppedBestImagesProducer()
    private val applicableSuggestionsProducer = ContainerApplicableProductContentSuggestionsProducer()

    private val productToken = Token.generate<PRODUCT>()
    private val otherProductToken = Token.generate<PRODUCT>()
    private val retailerToken = Token.generate<RETAILER>()

    @Test
    fun `assigns the hero experiment of a product with a hero suggestion and nothing for one without`() {
        givenExperiment(enabledHisModelVersions = listOf(ModelVersion.HIS_BANDIT_V3))

        val result = produces(
            containers = listOf(
                container(FIRST_CONTAINER, listOf(tile(productToken), tile(otherProductToken))),
            ),
            suggestions = mapOf(productToken to heroSuggestion(productToken)),
        )

        assertThat(result).isEqualTo(
            mapOf(ContainerKey(FIRST_CONTAINER) to mapOf(productToken to listOf(HIS_SETTING_NAME))),
        )
    }

    @Test
    fun `assigns the hero experiment to control tiles when the retailer has no enabled experiments`() {
        givenExperiment()

        val result = produces(
            containers = listOf(container(FIRST_CONTAINER, listOf(tile(productToken)))),
            suggestions = mapOf(productToken to heroSuggestion(productToken)),
        )

        assertThat(result.getValue(ContainerKey(FIRST_CONTAINER))).isEqualTo(
            mapOf(productToken to listOf(HIS_SETTING_NAME)),
        )
    }

    @Test
    fun `assigns every experiment of the suggestion without an experimentation status`() {
        every { productExperimentation.getAllExperiments() } returns null
        givenCurrentExperiments()

        val result = produces(
            containers = listOf(container(FIRST_CONTAINER, listOf(tile(productToken)))),
            suggestions = mapOf(productToken to heroAndTitleSuggestion(productToken)),
        )

        assertThat(result.getValue(ContainerKey(FIRST_CONTAINER))).isEqualTo(
            mapOf(productToken to listOf(HIS_SETTING_NAME, TITLE_SETTING_NAME)),
        )
    }

    @Test
    fun `assigns the title experiment of a product with a title suggestion`() {
        givenExperiment(enabledTitleModelVersions = listOf(TitleRecommendation.ModelVersion.V4))

        val result = produces(
            containers = listOf(container(FIRST_CONTAINER, listOf(tile(productToken), tile(otherProductToken)))),
            suggestions = mapOf(productToken to titleSuggestion(productToken)),
        )

        assertThat(result).isEqualTo(
            mapOf(ContainerKey(FIRST_CONTAINER) to mapOf(productToken to listOf(TITLE_SETTING_NAME))),
        )
    }

    @Test
    fun `assigns the title experiment to control tiles when the retailer has no enabled experiments`() {
        givenExperiment()

        val result = produces(
            containers = listOf(container(FIRST_CONTAINER, listOf(tile(productToken)))),
            suggestions = mapOf(productToken to titleSuggestion(productToken)),
        )

        assertThat(result.getValue(ContainerKey(FIRST_CONTAINER))).isEqualTo(
            mapOf(productToken to listOf(TITLE_SETTING_NAME)),
        )
    }

    @Test
    fun `assigns both the hero and the title experiment of a suggestion that has both`() {
        givenExperiment(
            enabledHisModelVersions = listOf(ModelVersion.HIS_BANDIT_V3),
            enabledTitleModelVersions = listOf(TitleRecommendation.ModelVersion.V4),
        )

        val result = produces(
            containers = listOf(container(FIRST_CONTAINER, listOf(tile(productToken)))),
            suggestions = mapOf(productToken to heroAndTitleSuggestion(productToken)),
        )

        assertThat(result.getValue(ContainerKey(FIRST_CONTAINER))).isEqualTo(
            mapOf(productToken to listOf(HIS_SETTING_NAME, TITLE_SETTING_NAME)),
        )
    }

    @Test
    fun `assigns nothing for a suggestion that has no hero and no title`() {
        givenExperiment(
            enabledHisModelVersions = listOf(ModelVersion.HIS_BANDIT_V3),
            enabledTitleModelVersions = listOf(TitleRecommendation.ModelVersion.V4),
        )

        val result = produces(
            containers = listOf(container(FIRST_CONTAINER, listOf(tile(productToken)))),
            suggestions = mapOf(productToken to ProductContentSuggestion(productToken = productToken)),
        )

        assertThat(result.getValue(ContainerKey(FIRST_CONTAINER))).isEmpty()
    }

    @Test
    fun `assigns nothing without any suggestions`() {
        every { productExperimentation.getAllExperiments() } throws AssertionError("should not be read")

        val result = produces(
            containers = listOf(container(FIRST_CONTAINER, listOf(tile(productToken)))),
            suggestions = mapOf(),
        )

        assertThat(result.getValue(ContainerKey(FIRST_CONTAINER))).isEmpty()
    }

    @Test
    fun `assigns a product shown in two containers in each of them, and only the containers it is shown in`() {
        givenExperiment(
            enabledHisModelVersions = listOf(ModelVersion.HIS_BANDIT_V3),
            enabledTitleModelVersions = listOf(TitleRecommendation.ModelVersion.V4),
        )

        val result = produces(
            containers = listOf(
                container(FIRST_CONTAINER, listOf(tile(productToken), tile(otherProductToken))),
                container(PORTRAIT_CONTAINER, listOf(tile(productToken)), MediaAspectRatio.PORTRAIT),
            ),
            suggestions = mapOf(
                productToken to heroAndTitleSuggestion(productToken),
                otherProductToken to heroSuggestion(otherProductToken),
            ),
        )

        assertThat(result).isEqualTo(
            mapOf(
                ContainerKey(FIRST_CONTAINER) to mapOf(
                    productToken to listOf(HIS_SETTING_NAME, TITLE_SETTING_NAME),
                    otherProductToken to listOf(HIS_SETTING_NAME),
                ),
                ContainerKey(PORTRAIT_CONTAINER) to mapOf(
                    productToken to listOf(HIS_SETTING_NAME, TITLE_SETTING_NAME),
                ),
            ),
        )
    }

    @Test
    fun `assigns a hero replacement only in the container showing its original image`() {
        givenExperiment(
            enabledTitleModelVersions = listOf(TitleRecommendation.ModelVersion.V4),
            enabledHigherResReplacementModelVersions = listOf(HigherResReplacementRecommendation.ModelVersion.PINCER_V2),
        )
        val productTile = tile(productToken)
        val optionTile = productTile.copy(
            bestImage = ProductTileData.Image(url = OPTION_IMAGE_URL, width = PIXELS, height = PIXELS),
            selectedProductOptionToken = Token.generate<PRODUCT_OPTION>().id,
        )
        val suggestion = ProductContentSuggestion(
            productToken = productToken,
            title = titleSuggestion(),
            higherResReplacement = HigherResReplacementSuggestion(
                originalImageUrl = ORIGINAL_URL,
                replacementImageUrl = SUGGESTED_URL,
                modelVersion = HigherResReplacementRecommendation.ModelVersion.PINCER_V2,
            ),
        )

        val result = produces(
            containers = listOf(
                container(FIRST_CONTAINER, listOf(productTile)),
                container(PORTRAIT_CONTAINER, listOf(optionTile), MediaAspectRatio.PORTRAIT),
            ),
            suggestions = mapOf(productToken to suggestion),
        )

        assertThat(result).isEqualTo(
            mapOf(
                ContainerKey(FIRST_CONTAINER) to mapOf(productToken to listOf(PINCER_SETTING_NAME, TITLE_SETTING_NAME)),
                ContainerKey(PORTRAIT_CONTAINER) to mapOf(productToken to listOf(TITLE_SETTING_NAME)),
            ),
        )
    }

    @Test
    fun `excludes hero FOCUS and HIS settings on option-image tiles while keeping title settings`() {
        givenExperiment(
            enabledHisModelVersions = listOf(ModelVersion.HIS_BANDIT_V3),
            enabledFocusModelVersions = listOf(ModelVersion.FOCUS_V3_1_APPAREL),
            enabledTitleModelVersions = listOf(TitleRecommendation.ModelVersion.V4),
            stackFocusOnHis = true,
        )
        val optionImageToken = Token.generate<IMAGE>()
        val optionTile = tile(productToken).copy(
            bestImage = ProductTileData.Image(
                token = optionImageToken.id,
                url = OPTION_IMAGE_URL,
                width = PIXELS,
                height = PIXELS,
            ),
            selectedProductOptionToken = Token.generate<PRODUCT_OPTION>().id,
        )
        val suggestion = heroAndTitleSuggestion(productToken).copy(
            focusCrops = FocusCropsSuggestion(
                byImageToken = mapOf(optionImageToken to focusCrop(ModelVersion.FOCUS_V3_1_APPAREL)),
            ),
        )

        val applicableSuggestion = checkNotNull(
            ContainerHeroSuggestionsHelper.applicableSuggestion(
                suggestion = suggestion,
                currentImage = optionTile.bestImage?.toProto(),
                localeKey = LocaleKey.ENGLISH,
                usePortrait = false,
            ),
        )

        val result = produces(
            containers = listOf(container(FIRST_CONTAINER, listOf(optionTile))),
            suggestions = mapOf(productToken to suggestion),
            applicableSuggestionsByContainer = mapOf(
                ContainerKey(FIRST_CONTAINER) to mapOf(productToken to applicableSuggestion),
            ),
        )

        assertThat(result.getValue(ContainerKey(FIRST_CONTAINER))).isEqualTo(
            mapOf(productToken to listOf(TITLE_SETTING_NAME)),
        )
    }

    @Test
    fun `does not assign non-hero FOCUS crops without an experimentation status, but assigns hero FOCUS on current image`() {
        every { productExperimentation.getAllExperiments() } returns null
        givenCurrentExperiments()
        val heroImageToken = Token.generate<IMAGE>()
        val nonHeroImageToken = Token.generate<IMAGE>()
        val heroTileWithOnlyNonHeroCrop = tile(productToken).copy(
            bestImage = ProductTileData.Image(
                token = heroImageToken.id,
                url = ORIGINAL_URL,
                width = PIXELS,
                height = PIXELS,
            ),
        )
        val heroTileWithHeroCrop = tile(otherProductToken).copy(
            bestImage = ProductTileData.Image(
                token = heroImageToken.id,
                url = ORIGINAL_URL,
                width = PIXELS,
                height = PIXELS,
            ),
        )
        val nonHeroOnlySuggestion = heroAndTitleSuggestion(productToken).copy(
            focusCrops = FocusCropsSuggestion(
                byImageToken = mapOf(nonHeroImageToken to focusCrop(ModelVersion.FOCUS_V3_1_APPAREL)),
            ),
        )
        val heroCropSuggestion = heroAndTitleSuggestion(otherProductToken).copy(
            focusCrops = FocusCropsSuggestion(
                byImageToken = mapOf(heroImageToken to focusCrop(ModelVersion.FOCUS_V3_1_APPAREL)),
            ),
        )

        val result = produces(
            containers = listOf(container(FIRST_CONTAINER, listOf(heroTileWithOnlyNonHeroCrop, heroTileWithHeroCrop))),
            suggestions = mapOf(
                productToken to nonHeroOnlySuggestion,
                otherProductToken to heroCropSuggestion,
            ),
        )

        assertThat(result.getValue(ContainerKey(FIRST_CONTAINER))).isEqualTo(
            mapOf(
                productToken to listOf(HIS_SETTING_NAME, TITLE_SETTING_NAME),
                otherProductToken to listOf(HIS_SETTING_NAME, FOCUS_SETTING_NAME, TITLE_SETTING_NAME),
            ),
        )
    }

    @Test
    fun `assigns stacked HIS and FOCUS settings on hero tiles without a selected option`() {
        givenExperiment(
            enabledHisModelVersions = listOf(ModelVersion.HIS_BANDIT_V3),
            enabledFocusModelVersions = listOf(ModelVersion.FOCUS_V3_1_APPAREL),
            stackFocusOnHis = true,
        )
        val hisImageToken = Token.generate<IMAGE>()
        val suggestion = ProductContentSuggestion(
            productToken = productToken,
            heroImage = HeroImageSuggestion(
                image = Image(token = hisImageToken.id, url = SUGGESTED_URL, width = PIXELS, height = PIXELS),
                focusImage = null,
                hisModelVersion = ModelVersion.HIS_BANDIT_V3,
                focusModelVersion = null,
            ),
            focusCrops = FocusCropsSuggestion(
                byImageToken = mapOf(hisImageToken to focusCrop(ModelVersion.FOCUS_V3_1_APPAREL)),
            ),
        )

        val result = produces(
            containers = listOf(container(FIRST_CONTAINER, listOf(tile(productToken)))),
            suggestions = mapOf(productToken to suggestion),
        )

        assertThat(result.getValue(ContainerKey(FIRST_CONTAINER))).isEqualTo(
            mapOf(productToken to listOf(HIS_SETTING_NAME, FOCUS_SETTING_NAME)),
        )
    }

    private fun produces(
        containers: List<ProductTileContainerData>,
        suggestions: Map<Token<PRODUCT>, ProductContentSuggestion>,
        applicableSuggestionsByContainer: Map<ContainerKey, Map<Token<PRODUCT>, ApplicableProductContentSuggestion>>? = null,
    ): Map<ContainerKey, Map<Token<PRODUCT>, List<String>>> {
        val containersByKey = containers.associateBy { it.containerKey }
        val portraitByContainer = portraitProducer.produces(
            containers = containersByKey,
            adaptivePortraitContext = null,
        )
        val croppedBestImagesByContainer = croppedBestImagesProducer.produces(
            containers = containersByKey,
            portraitByContainer = portraitByContainer,
        )
        return producer.produces(
            containers = containersByKey,
            productContentSuggestions = suggestions,
            croppedBestImagesByContainer = croppedBestImagesByContainer,
            applicableSuggestionsByContainer = applicableSuggestionsByContainer
                ?: applicableSuggestionsProducer.produces(
                    containers = containersByKey,
                    productContentSuggestions = suggestions,
                    croppedBestImagesByContainer = croppedBestImagesByContainer,
                    localeKey = LocaleKey.ENGLISH,
                    portraitByContainer = portraitByContainer,
                ),
            portraitByContainer = portraitByContainer,
        )
    }

    private fun givenExperiment(
        enabledHisModelVersions: List<ModelVersion> = listOf(),
        enabledFocusModelVersions: List<ModelVersion> = listOf(),
        enabledTitleModelVersions: List<TitleRecommendation.ModelVersion> = listOf(),
        enabledHigherResReplacementModelVersions: List<HigherResReplacementRecommendation.ModelVersion> = listOf(),
        stackFocusOnHis: Boolean = false,
    ) {
        every { productExperimentation.getAllExperiments() } returns ExperimentationStatus(
            retailerToken = retailerToken,
            enabledHisModelVersions = enabledHisModelVersions,
            enabledFocusModelVersions = enabledFocusModelVersions,
            enabledTitleModelVersions = enabledTitleModelVersions,
            enabledHigherResReplacementModelVersions = enabledHigherResReplacementModelVersions,
            stackFocusOnHis = stackFocusOnHis,
        )
        givenCurrentExperiments()
    }

    private fun givenCurrentExperiments() {
        every { productExperimentation.getCurrentExperiments(any(), any()) } answers {
            val modelVersions = firstArg<ProductSuggestionModelVersions>()
            ListingQualityProductExperimentation.HIS_XP_MODEL_VERSION_MAP
                .filterValues { it in modelVersions.hisModelVersions }
                .keys +
                ListingQualityProductExperimentation.FOCUS_XP_MODEL_VERSION_MAP
                    .filterValues { it in modelVersions.focusModelVersions }
                    .keys +
                ListingQualityProductExperimentation.TITLE_XP_MODEL_VERSION_MAP
                    .filterValues { it in modelVersions.titleModelVersions }
                    .keys +
                ListingQualityProductExperimentation.IMAGE_REPLACEMENT_XP_MODEL_VERSION_MAP
                    .filterValues { it in modelVersions.higherResReplacementModelVersions }
                    .keys
        }
    }

    private fun focusCrop(modelVersion: ModelVersion): FocusCropByModelVersion {
        return FocusCropByModelVersion(
            byModelVersion = mapOf(
                modelVersion to FocusCrop(
                    params1x1 = FastlyCropParams(
                        preCrop = "776,776,x0,y0,safe",
                        canvas = "100.0p,100.0p,offset-x0.0p,offset-y0.0p",
                        bgColor = "FFFFFF",
                    ),
                ),
            ),
        )
    }

    private fun heroSuggestion(productToken: Token<PRODUCT>): ProductContentSuggestion {
        return ProductContentSuggestion(productToken = productToken, heroImage = heroImageSuggestion())
    }

    private fun titleSuggestion(productToken: Token<PRODUCT>): ProductContentSuggestion {
        return ProductContentSuggestion(productToken = productToken, title = titleSuggestion())
    }

    private fun heroAndTitleSuggestion(productToken: Token<PRODUCT>): ProductContentSuggestion {
        return ProductContentSuggestion(
            productToken = productToken,
            heroImage = heroImageSuggestion(),
            title = titleSuggestion(),
        )
    }

    private fun heroImageSuggestion(): HeroImageSuggestion {
        return HeroImageSuggestion(
            image = Image(url = SUGGESTED_URL, width = PIXELS, height = PIXELS),
            focusImage = null,
            hisModelVersion = ModelVersion.HIS_BANDIT_V3,
            focusModelVersion = null,
        )
    }

    private fun titleSuggestion(): TitleSuggestion {
        return TitleSuggestion(byModelVersion = mapOf(TitleRecommendation.ModelVersion.V4 to SUGGESTED_TITLE))
    }

    private fun container(
        name: String,
        tiles: List<ProductTileData>,
        aspectRatio: MediaAspectRatio = MediaAspectRatio.DEFAULT,
    ): ProductTileContainerData {
        return ProductTileContainerData(
            containerKey = ContainerKey(name),
            configuration = ContainerConfiguration(
                productTilePolicy = ProductTilePolicy(media = MediaPolicy(aspectRatio = aspectRatio)),
            ),
            productArea = ProductArea.PRODUCT_TILE,
            tiles = tiles,
        )
    }

    private fun tile(productToken: Token<PRODUCT>): ProductTileData {
        return ProductTileData(
            product = ProductTileData.Product(token = productToken.id, impressionId = IMPRESSION_ID),
            bestImage = ProductTileData.Image(url = ORIGINAL_URL, width = PIXELS, height = PIXELS),
        )
    }
}
