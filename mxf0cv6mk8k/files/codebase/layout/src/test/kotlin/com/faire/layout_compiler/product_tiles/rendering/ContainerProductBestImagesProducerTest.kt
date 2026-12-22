package com.faire.layout_compiler.product_tiles.rendering

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.enrichment.products.SearchContainerVerticalImageChecker
import com.faire.layout.LayoutSearchSuggestionSettings
import com.faire.layout.product_tiles.container.ContainerConfiguration
import com.faire.layout.product_tiles.container.ContainerKey
import com.faire.layout.product_tiles.policy.MediaAspectRatio
import com.faire.layout.product_tiles.policy.MediaPolicy
import com.faire.layout.product_tiles.policy.ProductTilePolicy
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout_compiler.product_tiles.producers.AdaptivePortraitContext
import com.faire.layout_compiler.product_tiles.producers.ContainerPortraitProducer
import com.faire.layout_compiler.product_tiles.producers.ProductTileContainerData
import com.faire.localization.LocaleKey
import com.faire.product_listing_quality.ExperimentationStatus
import com.faire.product_listing_quality.ListingQualityProductExperimentation
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion.HeroImageSuggestion
import com.faire.product_listing_quality.suggestion.ProductExperimentationDecorator.Surface
import com.faire.product_listing_quality.suggestion.RecordingAppliedSuggestionRecorder
import com.faire.product_listing_quality.suggestion.SuggestionCandidate
import com.faire.proto.data.Image
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.HeroImageRecommendation.ModelVersion
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val DEFAULT_CONTAINER = "DefaultRecommender"
private const val PORTRAIT_CONTAINER = "PortraitRecommender"
private const val SQUARE_CONTAINER = "SquareRecommender"
private const val ADAPTIVE_CONTAINER = "AdaptiveRecommender"
private const val CACHE_KEY = "cache_key"
private const val PAGE_NUMBER = 1L
private const val THRESHOLD_PERCENTAGE = 70.0
private const val IMPRESSION_ID = "imp_1"
private const val PORTRAIT_IMPRESSION_ID = "imp_portrait"
private const val REQUEST_ID = "request-id"
private const val ORIGINAL_URL = "https://cdn.faire.com/original.jpg"
private const val SUGGESTED_URL = "https://cdn.faire.com/fastly/suggested.jpg"
private const val SUGGESTED_3X4_TAG =
    "xp_fastly_3x4:{\"preCrop\":\"800,800,0,0\",\"canvas\":\"3:4\",\"bgColor\":\"FFFFFF\",\"modelVersion\":\"FOCUS_V2\"}"
private const val ORIGINAL_3X4_TAG =
    "fastly_3x4:{\"preCrop\":\"600,800,0,0\",\"canvas\":\"3:4\",\"bgColor\":\"FFFFFF\"}"
private const val PIXELS = 200L
private const val PRODUCT_OPTION_TOKEN = "po_default"

private val SURFACE = Surface.PRODUCT_BASED_COLLECTION
private val ORIGINAL_IMAGE = ProductTileData.Image(url = ORIGINAL_URL, width = PIXELS, height = PIXELS)
private val XP_IMAGE = ORIGINAL_IMAGE.copy(
    tags = listOf(ORIGINAL_3X4_TAG, SUGGESTED_3X4_TAG),
    optimizedUrl = "$ORIGINAL_URL?dpr=1",
)

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class ContainerProductBestImagesProducerTest {
    private val productExperimentation = mockk<ListingQualityProductExperimentation>()
    private val recorder = RecordingAppliedSuggestionRecorder()
    private val searchContainerVerticalImageChecker = mockk<SearchContainerVerticalImageChecker>()
    private val settings = mockk<Settings> {
        every { get(LayoutSearchSuggestionSettings.VERTICAL_TILES_THRESHOLD_PERCENTAGE) } returns THRESHOLD_PERCENTAGE
    }
    private val producer = ContainerProductBestImagesProducer(productExperimentation, recorder)
    private val portraitProducer = ContainerPortraitProducer(searchContainerVerticalImageChecker, settings)
    private val croppedBestImagesProducer = ContainerCroppedBestImagesProducer()
    private val applicableSuggestionsProducer = ContainerApplicableProductContentSuggestionsProducer()

    private val productToken = Token.generate<PRODUCT>()
    private val otherProductToken = Token.generate<PRODUCT>()
    private val retailerToken = Token.generate<RETAILER>()
    private val suggestedImage = Image(url = SUGGESTED_URL, width = PIXELS, height = PIXELS)

    @Test
    fun `maps each product to its enabled HIS hero image, or its existing image without a suggestion`() {
        givenExperiment(enabledHisModelVersions = listOf(ModelVersion.V5))

        val result = produces(
            containers = listOf(
                container(
                    name = DEFAULT_CONTAINER,
                    tiles = listOf(
                        tile(productToken = productToken, impressionId = IMPRESSION_ID),
                        tile(productToken = otherProductToken, impressionId = IMPRESSION_ID),
                    ),
                ),
            ),
            suggestions = mapOf(productToken to heroSuggestion(productToken)),
        )

        assertThat(result).isEqualTo(
            mapOf(
                ContainerKey(DEFAULT_CONTAINER) to mapOf(
                    productToken to ProductTileData.Image(url = SUGGESTED_URL, width = PIXELS, height = PIXELS),
                    otherProductToken to ORIGINAL_IMAGE,
                ),
            ),
        )
    }

    @Test
    fun `keeps the existing image when the hero suggestion does not apply`() {
        givenExperiment(enabledHisModelVersions = listOf(ModelVersion.V5))

        val result = produces(
            containers = listOf(
                container(
                    name = DEFAULT_CONTAINER,
                    tiles = listOf(tile(productToken = productToken, impressionId = IMPRESSION_ID)),
                ),
            ),
            suggestions = mapOf(productToken to heroSuggestion(productToken, ModelVersion.V4)),
        )

        assertThat(result.getValue(ContainerKey(DEFAULT_CONTAINER))).isEqualTo(mapOf(productToken to ORIGINAL_IMAGE))
    }

    @Test
    fun `crops the hero for portrait only in a container whose policy forces portrait`() {
        givenExperiment(
            enabledHisModelVersions = listOf(ModelVersion.V5),
            enabledFocusModelVersions = listOf(ModelVersion.FOCUS_V2),
        )
        val focusImage = suggestedImage.copy(tags = listOf(SUGGESTED_3X4_TAG))

        val result = produces(
            containers = listOf(
                container(
                    name = DEFAULT_CONTAINER,
                    tiles = listOf(tile(productToken = productToken, impressionId = IMPRESSION_ID)),
                ),
                container(
                    name = PORTRAIT_CONTAINER,
                    tiles = listOf(tile(productToken = productToken, impressionId = PORTRAIT_IMPRESSION_ID)),
                    aspectRatio = MediaAspectRatio.PORTRAIT,
                ),
            ),
            suggestions = mapOf(productToken to heroSuggestion(productToken, focusImage = focusImage)),
        )

        assertThat(optimizedUrlIn(result, DEFAULT_CONTAINER))
            .isNotNull()
            .doesNotContain("canvas=3:4")
        assertThat(optimizedUrlIn(result, PORTRAIT_CONTAINER))
            .isNotNull()
            .contains("canvas=3:4")
            .contains("precrop=800,800,0,0")
    }

    @Test
    fun `crops a portrait product's hero with the plain portrait crop without a listing quality suggestion`() {
        givenExperiment()

        val result = produces(
            containers = listOf(
                container(
                    name = PORTRAIT_CONTAINER,
                    tiles = listOf(tile(productToken = productToken, impressionId = IMPRESSION_ID, bestImage = XP_IMAGE)),
                    aspectRatio = MediaAspectRatio.PORTRAIT,
                ),
            ),
            suggestions = mapOf(),
        )

        assertThat(optimizedUrlIn(result, PORTRAIT_CONTAINER))
            .isNotNull()
            .contains("canvas=3:4")
            .contains("precrop=600,800,0,0")
        assertThat(result.getValue(ContainerKey(PORTRAIT_CONTAINER)).getValue(productToken).url).isEqualTo(ORIGINAL_URL)
    }

    @Test
    fun `crops a default option's portrait hero with the XP-aware crop`() {
        givenExperiment()

        val result = produces(
            containers = listOf(
                container(
                    name = PORTRAIT_CONTAINER,
                    tiles = listOf(
                        tile(productToken = productToken, impressionId = IMPRESSION_ID, bestImage = XP_IMAGE)
                            .copy(selectedProductOptionToken = PRODUCT_OPTION_TOKEN),
                    ),
                    aspectRatio = MediaAspectRatio.PORTRAIT,
                ),
            ),
            suggestions = mapOf(),
        )

        assertThat(optimizedUrlIn(result, PORTRAIT_CONTAINER))
            .isNotNull()
            .contains("canvas=3:4")
            .contains("precrop=800,800,0,0")
    }

    @Test
    fun `leaves the hero uncropped in containers whose policy does not resolve to portrait`() {
        givenExperiment()
        val tiles = listOf(tile(productToken = productToken, impressionId = IMPRESSION_ID, bestImage = XP_IMAGE))

        val result = produces(
            containers = listOf(
                container(DEFAULT_CONTAINER, tiles),
                container(SQUARE_CONTAINER, tiles, MediaAspectRatio.SQUARE),
                container(ADAPTIVE_CONTAINER, tiles, MediaAspectRatio.ADAPTIVE_PORTRAIT),
            ),
            suggestions = mapOf(),
        )

        assertThat(result.values.map { it.getValue(productToken) }).containsOnly(XP_IMAGE)
    }

    @Test
    fun `crops the hero for portrait in an adaptive container when the checker accepts its images`() {
        givenExperiment()
        every {
            searchContainerVerticalImageChecker.shouldShowVerticalImages(
                cacheKey = "$CACHE_KEY:$ADAPTIVE_CONTAINER",
                pageNumber = PAGE_NUMBER,
                images = any(),
                thresholdPercentage = THRESHOLD_PERCENTAGE,
                container = SearchContainerVerticalImageChecker.Container.MAIN,
            )
        } returns true

        val result = produces(
            containers = listOf(
                container(
                    name = ADAPTIVE_CONTAINER,
                    tiles = listOf(tile(productToken = productToken, impressionId = IMPRESSION_ID, bestImage = XP_IMAGE)),
                    aspectRatio = MediaAspectRatio.ADAPTIVE_PORTRAIT,
                ),
            ),
            suggestions = mapOf(),
            adaptivePortraitContext = AdaptivePortraitContext(cacheKey = CACHE_KEY, pageNumber = PAGE_NUMBER),
        )

        assertThat(optimizedUrlIn(result, ADAPTIVE_CONTAINER)).isNotNull().contains("canvas=3:4")
    }

    @Test
    fun `records the hero decision once per container a product is shown in`() {
        givenExperiment(enabledHisModelVersions = listOf(ModelVersion.V5))

        produces(
            containers = listOf(
                container(
                    name = DEFAULT_CONTAINER,
                    tiles = listOf(tile(productToken = productToken, impressionId = IMPRESSION_ID)),
                ),
                container(
                    name = PORTRAIT_CONTAINER,
                    tiles = listOf(tile(productToken = productToken, impressionId = PORTRAIT_IMPRESSION_ID)),
                    aspectRatio = MediaAspectRatio.PORTRAIT,
                ),
            ),
            suggestions = mapOf(productToken to heroSuggestion(productToken)),
            surface = SURFACE,
            requestId = REQUEST_ID,
        )

        assertThat(recorder.calls.map { it.impressionId }).containsExactly(IMPRESSION_ID, PORTRAIT_IMPRESSION_ID)
        assertThat(recorder.calls.map { it.surface to it.requestId }).containsOnly(
            SURFACE to REQUEST_ID,
        )
        assertThat(recorder.calls.flatMap { it.candidates }.map { it.type to it.reason }).containsOnly(
            SuggestionCandidate.Type.HIS to SuggestionCandidate.Reason.APPLIED,
        )
    }

    @Test
    fun `records control tiles but keeps their existing images when the retailer has no enabled experiments`() {
        givenExperiment()

        val result = produces(
            containers = listOf(
                container(
                    name = DEFAULT_CONTAINER,
                    tiles = listOf(tile(productToken = productToken, impressionId = IMPRESSION_ID)),
                ),
            ),
            suggestions = mapOf(productToken to heroSuggestion(productToken)),
            surface = SURFACE,
            requestId = REQUEST_ID,
        )

        assertThat(result.getValue(ContainerKey(DEFAULT_CONTAINER))).isEqualTo(mapOf(productToken to ORIGINAL_IMAGE))
        assertThat(recorder.calls.single().candidates.map { it.type to it.reason }).containsExactly(
            SuggestionCandidate.Type.HIS to SuggestionCandidate.Reason.CONTROL,
        )
    }

    @Test
    fun `keeps existing images and records nothing without an experimentation status`() {
        every { productExperimentation.getAllExperiments() } returns null

        val result = produces(
            containers = listOf(
                container(
                    name = DEFAULT_CONTAINER,
                    tiles = listOf(tile(productToken = productToken, impressionId = IMPRESSION_ID)),
                ),
            ),
            suggestions = mapOf(productToken to heroSuggestion(productToken)),
            surface = SURFACE,
            requestId = REQUEST_ID,
        )

        assertThat(result).isEqualTo(mapOf(ContainerKey(DEFAULT_CONTAINER) to mapOf(productToken to ORIGINAL_IMAGE)))
        assertThat(recorder.calls).isEmpty()
    }

    private fun produces(
        containers: List<ProductTileContainerData>,
        suggestions: Map<Token<PRODUCT>, ProductContentSuggestion>,
        adaptivePortraitContext: AdaptivePortraitContext? = null,
        surface: Surface? = null,
        requestId: String? = null,
    ): Map<ContainerKey, Map<Token<PRODUCT>, ProductTileData.Image>> {
        val containersByKey = containers.associateBy { it.containerKey }
        val portraitByContainer = portraitProducer.produces(containersByKey, adaptivePortraitContext)
        val croppedBestImagesByContainer = croppedBestImagesProducer.produces(containersByKey, portraitByContainer)
        return producer.produces(
            containers = containersByKey,
            croppedBestImagesByContainer = croppedBestImagesByContainer,
            applicableSuggestionsByContainer = applicableSuggestionsProducer.produces(
                containers = containersByKey,
                productContentSuggestions = suggestions,
                croppedBestImagesByContainer = croppedBestImagesByContainer,
                localeKey = LocaleKey.ENGLISH,
                portraitByContainer = portraitByContainer,
            ),
            portraitByContainer = portraitByContainer,
            surface = surface,
            requestId = requestId,
        )
    }

    private fun givenExperiment(
        enabledHisModelVersions: List<ModelVersion> = listOf(),
        enabledFocusModelVersions: List<ModelVersion> = listOf(),
    ) {
        every { productExperimentation.getAllExperiments() } returns ExperimentationStatus(
            retailerToken = retailerToken,
            enabledHisModelVersions = enabledHisModelVersions,
            enabledFocusModelVersions = enabledFocusModelVersions,
        )
    }

    private fun heroSuggestion(
        productToken: Token<PRODUCT>,
        hisModelVersion: ModelVersion = ModelVersion.V5,
        focusImage: Image? = null,
    ): ProductContentSuggestion {
        return ProductContentSuggestion(
            productToken = productToken,
            heroImage = HeroImageSuggestion(
                image = focusImage ?: suggestedImage,
                focusImage = focusImage,
                hisModelVersion = hisModelVersion,
                focusModelVersion = focusImage?.let { ModelVersion.FOCUS_V2 },
            ),
        )
    }

    private fun optimizedUrlIn(
        result: Map<ContainerKey, Map<Token<PRODUCT>, ProductTileData.Image>>,
        containerName: String,
    ): String? {
        return result.getValue(ContainerKey(containerName)).getValue(productToken).optimizedUrl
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
            tiles = tiles,
            productArea = ProductArea.PRODUCT_TILE,
        )
    }

    private fun tile(
        productToken: Token<PRODUCT>,
        impressionId: String,
        bestImage: ProductTileData.Image = ORIGINAL_IMAGE,
    ): ProductTileData {
        return ProductTileData(
            product = ProductTileData.Product(token = productToken.id, impressionId = impressionId),
            bestImage = bestImage,
        )
    }
}
