package com.faire.search

import com.faire.brands.BrandEvent
import com.faire.catalogs.product_listing_quality.createHeroImageCropSuggestions
import com.faire.catalogs.product_listing_quality.createHeroImageSuggestions
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.events.ImpressionsRecorder
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.product.ProductBuilder.Companion.randomImageUrl
import com.faire.product_listing_quality.FastlyImageParams
import com.faire.product_listing_quality.TestProductExperimentation
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion.HigherResReplacementSuggestion
import com.faire.product_listing_quality.suggestion.ProductContentSuggestionDynamoSeeder
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_SEARCH_260708
import com.faire.proto.data.GetSearchPageSDUIFilteredComponentsResponse
import com.faire.proto.data.Image
import com.faire.proto.data.LeanProductTile
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.HeroImageRecommendation.ModelVersion
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.HigherResReplacementRecommendation
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.TitleRecommendation
import com.faire.settings.CoreProductListingQualitySettings.LISTING_QUALITY_PRODUCT_CONTENT_SUGGESTIONS_DYNAMODB_READ_260430
import com.faire.settings.SettingsMutator
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class SearchProductExperimentationTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var productExperimentation: TestProductExperimentation

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var impressionsRecorder: ImpressionsRecorder

    @Inject
    private lateinit var productContentSuggestionDynamoSeeder: ProductContentSuggestionDynamoSeeder

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        retailerUser = retailerUserTesterFactory.create()
        brand = testSetupHelper.createBrand(initialProductCount = 0)
        // Title suggestions are sourced from DynamoDB; reads are gated by this toggle.
        settingsMutator.writeSingleValue(LISTING_QUALITY_PRODUCT_CONTENT_SUGGESTIONS_DYNAMODB_READ_260430, true)
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_SEARCH_260708, false)
    }

    // Image experimentation scenarios

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `image does not change when experimentation is not enabled`() {
        // Arrange
        val hisModelVersion = ModelVersion.HIS_V5_BAD
        productExperimentation.setupExperimentation(controlHisModelVersions = listOf(hisModelVersion))

        val heroImage = testSetupHelper.createImage(type = Image.Type.HERO)
        val productImage = testSetupHelper.createImage(type = Image.Type.PRODUCT)
        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            images = listOf(heroImage, productImage),
            bestImage = heroImage,
        )
        serviceEventFixture.createHeroImageSuggestions(
            productToken = product.token,
            currentImageToken = heroImage.token!!.toToken<IMAGE>(),
            suggestedImage = productImage,
            modelVersion = hisModelVersion,
            brandToken = brand.token,
        )

        // Act
        val response = searchAndGetResponse(listOf(product.token))

        // Assert
        val tile = extractProductTilesFromResponse(response).single { it.product?.token == product.token.id }
        assertThat(tile.bestImage?.token).isEqualTo(heroImage.token)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `image is swapped when HIS experiment is enabled`() {
        // Arrange
        productExperimentation.setupExperimentation(enableHisModelVersions = listOf(ModelVersion.HIS_V5_BAD))

        val heroImage = testSetupHelper.createImage(type = Image.Type.HERO)
        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            images = listOf(heroImage),
            bestImage = heroImage,
        )
        val suggestedImage = Image(token = testSetupHelper.createImage().token, url = randomImageUrl())
        serviceEventFixture.createHeroImageSuggestions(
            productToken = product.token,
            currentImageToken = heroImage.token!!.toToken<IMAGE>(),
            suggestedImage = suggestedImage,
            modelVersion = ModelVersion.HIS_V5_BAD,
            brandToken = brand.token,
        )

        // Act
        val response = searchAndGetResponse(listOf(product.token))

        // Assert
        val tile = extractProductTilesFromResponse(response).single { it.product?.token == product.token.id }
        assertThat(tile.bestImage?.token).isEqualTo(suggestedImage.token)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `image has fastly crop applied when Focus experiment is enabled`() {
        // Arrange
        val focusModelVersion = ModelVersion.FOCUS_V2
        productExperimentation.setupExperimentation(enableFocusModelVersions = listOf(focusModelVersion))

        val fastlyTag = FastlyImageParams(
            preCrop = "120,120,10p,10p",
            canvas = "1:1",
            bgColor = "FFFFFF",
        ).withModelVersion(focusModelVersion)
            .toTag(FastlyImageParams.Type.XP_FASTLY_1X1)
        val heroImage = testSetupHelper.createImage(type = Image.Type.HERO)
        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            images = listOf(heroImage),
            bestImage = heroImage,
        )
        val suggestedImage = Image(
            token = testSetupHelper.createImage().token,
            url = heroImage.url!!,
            tags = listOf(fastlyTag),
        )
        serviceEventFixture.createHeroImageCropSuggestions(
            productToken = product.token,
            suggestedImage = suggestedImage,
            modelVersion = focusModelVersion,
            brandToken = brand.token,
        )

        // Act
        val response = searchAndGetResponse(listOf(product.token))

        // Assert
        val tile = extractProductTilesFromResponse(response).single { it.product?.token == product.token.id }
        assertThat(tile.bestImage?.optimizedUrl)
            .contains("bg-color=FFFFFF")
            .contains("precrop=120,120,10p,10p")
            .contains("canvas=1:1")
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `images are correctly swapped and cropped with multiple experiments`() {
        // Arrange
        val hisModelVersion1 = ModelVersion.HIS_V5_FINE
        val hisModelVersion2 = ModelVersion.HIS_V5_BAD
        val focusModelVersion1 = ModelVersion.FOCUS_V2_ZOOM_OUT
        val focusModelVersion2 = ModelVersion.FOCUS_V2
        productExperimentation.setupExperimentation(
            enableHisModelVersions = listOf(hisModelVersion1, hisModelVersion2),
            enableFocusModelVersions = listOf(focusModelVersion1, focusModelVersion2),
        )

        val product1 = createProductWithSwapAndFastlySuggestions(
            hisModelVersion = hisModelVersion1,
            focusModelVersion = focusModelVersion1,
            preCrop = "120,120,10p,10p",
            bgColor = "FFFFFF",
        )
        val product2 = createProductWithSwapAndFastlySuggestions(
            hisModelVersion = hisModelVersion2,
            focusModelVersion = focusModelVersion2,
            preCrop = "150,150,10p,10p",
            bgColor = "000000",
        )

        // Act
        val response = searchAndGetResponse(listOf(product1.token, product2.token))

        // Assert
        val tiles = extractProductTilesFromResponse(response)
        assertThat(tiles).hasSize(2)

        val tile1 = tiles.single { it.product?.token == product1.token.id }
        assertThat(tile1.bestImage?.token).isEqualTo(product1.suggestedImageToken)
        assertThat(tile1.bestImage?.optimizedUrl)
            .contains("bg-color=FFFFFF")
            .contains("precrop=120,120,10p,10p")
            .contains("canvas=1:1")

        val tile2 = tiles.single { it.product?.token == product2.token.id }
        assertThat(tile2.bestImage?.token).isEqualTo(product2.suggestedImageToken)
        assertThat(tile2.bestImage?.optimizedUrl)
            .contains("bg-color=000000")
            .contains("precrop=150,150,10p,10p")
            .contains("canvas=1:1")
    }

    // Title experiment scenarios

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `title is replaced only when title experiment is enabled`() {
        // Arrange
        val titleModelVersion = TitleRecommendation.ModelVersion.V3
        val originalName = "Original Name"
        val suggestedTitle = "Suggested Title"
        val heroImage = testSetupHelper.createImage(type = Image.Type.HERO)
        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            images = listOf(heroImage),
            bestImage = heroImage,
            name = originalName,
        )
        seedDynamoTitleSuggestion(
            productToken = product.token,
            modelVersion = titleModelVersion,
            title = suggestedTitle,
        )

        // Act + Assert (control bucket): title is NOT replaced
        productExperimentation.setupExperimentation(
            controlTitleModelVersions = listOf(titleModelVersion),
        )
        val controlResponse = searchAndGetResponse(listOf(product.token))
        val controlTile = extractProductTilesFromResponse(controlResponse)
            .single { it.product?.token == product.token.id }
        assertThat(controlTile.product?.name).isEqualTo(originalName)

        // Act + Assert (treatment bucket): title IS replaced
        productExperimentation.setupExperimentation(
            enableTitleModelVersions = listOf(titleModelVersion),
        )
        val treatmentResponse = searchAndGetResponse(listOf(product.token))
        val treatmentTile = extractProductTilesFromResponse(treatmentResponse)
            .single { it.product?.token == product.token.id }
        assertThat(treatmentTile.product?.name).isEqualTo(suggestedTitle)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `hero image URL is replaced only when Pincer higher-res experiment is enabled`() {
        val higherResModelVersion = HigherResReplacementRecommendation.ModelVersion.PINCER_V1
        val replacementUrl = "https://cdn.shopify.com/s/files/higher-res.jpg"
        val heroImage = testSetupHelper.createImage(type = Image.Type.HERO, imagePath = "original-hero")
        val originalUrl = heroImage.url
        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            images = listOf(heroImage),
            bestImage = heroImage,
        )
        seedDynamoHigherResReplacementSuggestion(
            productToken = product.token,
            originalImageUrl = requireNotNull(originalUrl),
            replacementImageUrl = replacementUrl,
        )

        productExperimentation.setupExperimentation(
            controlHigherResReplacementModelVersions = listOf(higherResModelVersion),
        )
        val controlResponse = searchAndGetResponse(listOf(product.token))
        val controlTile = extractProductTilesFromResponse(controlResponse)
            .single { it.product?.token == product.token.id }
        assertThat(controlTile.bestImage?.url).isEqualTo(originalUrl)

        productExperimentation.setupExperimentation(
            enableHigherResReplacementModelVersions = listOf(higherResModelVersion),
        )
        val treatmentResponse = searchAndGetResponse(listOf(product.token))
        val treatmentTile = extractProductTilesFromResponse(treatmentResponse)
            .single { it.product?.token == product.token.id }
        assertThat(treatmentTile.bestImage?.url).isEqualTo(replacementUrl)
    }

    // Assignment scenarios (client-side: settingsToAssignOnView)

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `settings to assigns is correctly created for product`() {
        // Arrange
        val hisModelVersion = ModelVersion.HIS_V5_FINE
        val focusModelVersion = ModelVersion.FOCUS_V2
        productExperimentation.setupExperimentation(
            enableHisModelVersions = listOf(hisModelVersion),
            enableFocusModelVersions = listOf(focusModelVersion),
        )

        val productWithSuggestion = createProductWithSwapAndFastlySuggestions(
            hisModelVersion = hisModelVersion,
            focusModelVersion = focusModelVersion,
            preCrop = "120,120,10p,10p",
            bgColor = "FFFFFF",
        )

        val heroImageNoSuggestion = testSetupHelper.createImage(type = Image.Type.HERO)
        val productWithoutSuggestion = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            images = listOf(heroImageNoSuggestion),
            bestImage = heroImageNoSuggestion,
        )

        // Act
        val response = searchAndGetResponse(
            listOf(productWithSuggestion.token, productWithoutSuggestion.token),
        )

        // Assert
        val tiles = extractProductTilesFromResponse(response)

        val tileWithSuggestion = tiles.single {
            it.product?.token == productWithSuggestion.token.id
        }
        assertThat(tileWithSuggestion.settingsToAssignOnView)
            .contains(TestProductExperimentation.TEST_HIS_XPS.first().name)
            .contains(TestProductExperimentation.TEST_FOCUS_XPS.first().name)

        val tileWithoutSuggestion = tiles.single {
            it.product?.token == productWithoutSuggestion.token.id
        }
        assertThat(tileWithoutSuggestion.settingsToAssignOnView)
            .doesNotContain(TestProductExperimentation.TEST_HIS_XPS.first().name)
            .doesNotContain(TestProductExperimentation.TEST_FOCUS_XPS.first().name)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `settings to assigns is still created for product when retailer is in control group`() {
        // Arrange
        val hisModelVersion = ModelVersion.V3
        val focusModelVersion = ModelVersion.FOCUS_V2
        productExperimentation.setupExperimentation(
            controlHisModelVersions = listOf(hisModelVersion),
            controlFocusModelVersions = listOf(focusModelVersion),
        )

        val heroImage = testSetupHelper.createImage(type = Image.Type.HERO)
        val productImage = testSetupHelper.createImage(type = Image.Type.PRODUCT)
        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            images = listOf(heroImage, productImage),
            bestImage = heroImage,
        )

        serviceEventFixture.createHeroImageSuggestions(
            productToken = product.token,
            currentImageToken = heroImage.token!!.toToken<IMAGE>(),
            suggestedImage = productImage,
            modelVersion = hisModelVersion,
            brandToken = brand.token,
        )
        serviceEventFixture.createHeroImageCropSuggestions(
            productToken = product.token,
            suggestedImage = Image(token = heroImage.token, url = heroImage.url),
            modelVersion = focusModelVersion,
            brandToken = brand.token,
        )

        // Act
        val response = searchAndGetResponse(listOf(product.token))

        // Assert
        val tile = extractProductTilesFromResponse(response).single { it.product?.token == product.token.id }
        val plqSettings = tile.settingsToAssignOnView.filter { settingName ->
            TestProductExperimentation.TEST_HIS_XPS.any { it.name == settingName } ||
                TestProductExperimentation.TEST_FOCUS_XPS.any { it.name == settingName }
        }
        assertThat(plqSettings).hasSize(2)
    }

    private data class ProductWithSuggestion(
        val token: Token<PRODUCT>,
        val suggestedImageToken: String?,
    )

    private fun createProductWithSwapAndFastlySuggestions(
        hisModelVersion: ModelVersion,
        focusModelVersion: ModelVersion,
        preCrop: String,
        bgColor: String,
    ): ProductWithSuggestion {
        val heroImage = testSetupHelper.createImage(type = Image.Type.HERO)
        val fastlyTag = FastlyImageParams(
            preCrop = preCrop,
            canvas = "1:1",
            bgColor = bgColor,
        ).withModelVersion(focusModelVersion)
            .toTag(FastlyImageParams.Type.XP_FASTLY_1X1)
        val suggestedHisImage = Image(
            token = testSetupHelper.createImage().token,
            url = randomImageUrl(),
            tags = listOf(fastlyTag),
        )

        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            images = listOf(heroImage),
            bestImage = heroImage,
        )

        serviceEventFixture.createHeroImageSuggestions(
            productToken = product.token,
            currentImageToken = heroImage.token!!.toToken<IMAGE>(),
            suggestedImage = suggestedHisImage,
            modelVersion = hisModelVersion,
            brandToken = brand.token,
        )
        serviceEventFixture.createHeroImageCropSuggestions(
            productToken = product.token,
            suggestedImage = suggestedHisImage,
            modelVersion = focusModelVersion,
            brandToken = brand.token,
        )

        return ProductWithSuggestion(
            token = product.token,
            suggestedImageToken = suggestedHisImage.token,
        )
    }

    private fun seedDynamoTitleSuggestion(
        productToken: Token<PRODUCT>,
        modelVersion: TitleRecommendation.ModelVersion,
        title: String,
    ) {
        productContentSuggestionDynamoSeeder.seed(
            ProductContentSuggestion(
                productToken = productToken,
                title = ProductContentSuggestion.TitleSuggestion(
                    byModelVersion = mapOf(modelVersion to title),
                ),
            ),
        )
    }

    private fun seedDynamoHigherResReplacementSuggestion(
        productToken: Token<PRODUCT>,
        originalImageUrl: String,
        replacementImageUrl: String,
    ) {
        productContentSuggestionDynamoSeeder.seed(
            ProductContentSuggestion(
                productToken = productToken,
                higherResReplacement = HigherResReplacementSuggestion(
                    originalImageUrl = originalImageUrl,
                    replacementImageUrl = replacementImageUrl,
                ),
            ),
        )
    }

    private fun searchAndGetResponse(
        productTokens: List<Token<PRODUCT>>,
    ): GetSearchPageSDUIFilteredComponentsResponse {
        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = productTokens,
            productImpressionIds = productTokens.map { impressionsRecorder.generateImpressionId() },
        )
        return retailerUser.getSearchPageSDUIFilteredComponents(
            query = "test",
            pageNumber = 1L,
        )
    }

    private fun extractProductTilesFromResponse(
        response: GetSearchPageSDUIFilteredComponentsResponse,
    ): List<LeanProductTile> {
        val productTiles = mutableListOf<LeanProductTile>()
        response.layoutComponents?.components?.forEach { component ->
            component.tileWrapperComponent?.tile?.productWithBrandInfoTile?.product?.let {
                productTiles.add(it)
            }
            component.carouselComponent?.tiles?.forEach { tile ->
                tile.productWithBrandInfoTile?.product?.let { productTiles.add(it) }
            }
        }
        return productTiles
    }
}
