package com.faire.product_based_collections

import com.faire.brand.shop_preferences.getShopPreferences
import com.faire.brand.shop_preferences.updateShopPreferences
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.images.uploadImage
import com.faire.prepack.ProductBasedCollectionTestUtils
import com.faire.product.ProductBuilder
import com.faire.product_listing_quality.TestProductExperimentation
import com.faire.product_listing_quality.decision.ListingQualityProductContentDecisionsDynamoBackedDataProvider
import com.faire.product_listing_quality.decision.ProductContentDecision
import com.faire.product_listing_quality.hero_image.suggestions.TestHeroImageSuggestionHelper
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion.HigherResReplacementSuggestion
import com.faire.product_listing_quality.suggestion.ProductContentSuggestionDynamoSeeder
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_PRODUCT_BASED_COLLECTION_261124
import com.faire.proto.data.Brand
import com.faire.proto.data.Image
import com.faire.proto.data.Image.Type.HERO
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.Product
import com.faire.proto.data.ProductBasedCollection
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.HeroImageRecommendation.ModelVersion
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.HigherResReplacementRecommendation
import com.faire.settings.CoreProductListingQualitySettings.LISTING_QUALITY_PRODUCT_CONTENT_SUGGESTIONS_DYNAMODB_READ_260430
import com.faire.settings.CoreProductListingQualitySettings.PRODUCT_IMAGE_DECISION_CACHE_ENABLED
import com.faire.settings.SettingsMutator
import com.faire.test.BrandBuilder
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.RunJobs
import com.faire.test.ShareInjectorByFingerprint
import com.faire.users.BrandUserTester
import com.faire.users.RetailerUserTester
import com.faire.vendor.amazon.dynamodb.FakeFaireDynamoDBClient
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
@ShareInjectorByFingerprint
internal class ProductBasedCollectionProductExperimentationTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .withProductBasedCollectionsIntegrationTestModules()
        .build()

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var productBasedCollectionUtils: ProductBasedCollectionTestUtils

    @Inject
    private lateinit var heroImageSuggestionHelper: TestHeroImageSuggestionHelper

    @Inject
    private lateinit var productExperimentation: TestProductExperimentation

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var productContentSuggestionDynamoSeeder: ProductContentSuggestionDynamoSeeder

    @Inject
    private lateinit var productContentDecisions: ListingQualityProductContentDecisionsDynamoBackedDataProvider

    @Inject
    private lateinit var faireDynamoDBClient: FakeFaireDynamoDBClient

    private lateinit var brand: Brand
    private lateinit var brandUser: BrandUserTester

    @Before
    fun setUp() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_PRODUCT_BASED_COLLECTION_261124, false)
        faireDynamoDBClient.createTableForProvider(productContentDecisions)
        settingsMutator.writeSingleValue(LISTING_QUALITY_PRODUCT_CONTENT_SUGGESTIONS_DYNAMODB_READ_260430, true)
        settingsMutator.writeSingleValue(PRODUCT_IMAGE_DECISION_CACHE_ENABLED, false)
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand.token!!)
    }

    @Test
    @RunJobs
    fun `product tile uses bandit image when HIS_BANDIT_V3 is enabled`() {
        productExperimentation.setupExperimentation(
            enableHisModelVersions = listOf(ModelVersion.HIS_BANDIT_V3),
        )
        val product = buildProductWithHeroAndProductImage()
        val originalHeroImageToken = product.images.single { it.type == HERO }.token!!
        val chosenImageToken = product.images.single { it.type == Image.Type.PRODUCT }.token!!
        seedBanditDecision(product.token!!.toToken(), chosenImageToken.toToken())
        val collection = createPublishedCollection(product)

        val response = retailerUserTesterFactory.signUp()
            .getRetailerProductBasedCollection(collection.token!!.toToken())

        assertThat(response.productTiles.single().bestImage?.token).isEqualTo(chosenImageToken)
        assertThat(response.productTiles.single().bestImage?.token).isNotEqualTo(originalHeroImageToken)
    }

    @Test
    @RunJobs
    fun `product tile keeps original image when HIS_BANDIT_V3 is disabled`() {
        productExperimentation.setupExperimentation()
        val product = buildProductWithHeroAndProductImage()
        val originalHeroImageToken = product.images.single { it.type == HERO }.token!!
        val chosenImageToken = product.images.single { it.type == Image.Type.PRODUCT }.token!!
        seedBanditDecision(product.token!!.toToken(), chosenImageToken.toToken())
        val collection = createPublishedCollection(product)

        val response = retailerUserTesterFactory.signUp()
            .getRetailerProductBasedCollection(collection.token!!.toToken())

        assertThat(response.productTiles.single().bestImage?.token).isEqualTo(originalHeroImageToken)
    }

    @Test
    @RunJobs
    fun `product tiles have bestImage replaced when HIS experimentation is enabled and suggestion exists`() {
        productExperimentation.setupExperimentation(
            enableHisModelVersions = listOf(ModelVersion.HIS_V5_BAD),
        )

        val product = buildProductWithHeroAndProductImage()
        val originalHeroImageToken = product.images.single { it.type == HERO }.token!!
        val nonHeroImageToken = product.images.single { it.type != HERO }.token!!

        heroImageSuggestionHelper.createSwapSuggestion(
            productToken = product.token!!.toToken(),
            currentHeroImageToken = originalHeroImageToken.toToken(),
            suggestedImageToken = nonHeroImageToken.toToken(),
            modelVersion = ModelVersion.HIS_V5_BAD,
            brandToken = brand.token!!.toToken(),
        )

        val collection = createPublishedCollection(product)

        val retailerUser = retailerUserTesterFactory.signUp()
        val response = retailerUser.getRetailerProductBasedCollection(
            collection.token!!.toToken(),
        )

        assertThat(response.productTiles).hasSize(1)
        val tile = response.productTiles.first()
        assertThat(tile.bestImage?.token).isEqualTo(nonHeroImageToken)
    }

    @Test
    @RunJobs
    fun `product tiles keep original bestImage when experimentation is disabled`() {
        productExperimentation.setupExperimentation()

        val product = buildProductWithHeroAndProductImage()
        val originalHeroImageToken = product.images.single { it.type == HERO }.token!!
        val nonHeroImageToken = product.images.single { it.type != HERO }.token!!

        heroImageSuggestionHelper.createSwapSuggestion(
            productToken = product.token!!.toToken(),
            currentHeroImageToken = originalHeroImageToken.toToken(),
            suggestedImageToken = nonHeroImageToken.toToken(),
            modelVersion = ModelVersion.HIS_V5_BAD,
            brandToken = brand.token!!.toToken(),
        )

        val collection = createPublishedCollection(product)

        val retailerUser = retailerUserTesterFactory.signUp()
        val response = retailerUser.getRetailerProductBasedCollection(
            collection.token!!.toToken(),
        )

        assertThat(response.productTiles).hasSize(1)
        val tile = response.productTiles.first()
        assertThat(tile.bestImage?.token).isEqualTo(originalHeroImageToken)
    }

    @Test
    @RunJobs
    fun `product tiles keep original bestImage when no suggestion exists`() {
        productExperimentation.setupExperimentation(
            enableHisModelVersions = listOf(ModelVersion.HIS_V5_BAD),
        )

        val product = buildProductWithHeroAndProductImage()
        val originalHeroImageToken = product.images.single { it.type == HERO }.token!!

        val collection = createPublishedCollection(product)

        val retailerUser = retailerUserTesterFactory.signUp()
        val response = retailerUser.getRetailerProductBasedCollection(
            collection.token!!.toToken(),
        )

        assertThat(response.productTiles).hasSize(1)
        val tile = response.productTiles.first()
        assertThat(tile.bestImage?.token).isEqualTo(originalHeroImageToken)
    }

    @Test
    fun `product tile bestImage has 3x4 optimizedUrl when vertical imagery is enabled`() {
        val product = buildProductWithHeroAndProductImage()

        val collection = createPublishedCollection(product)

        brandUser.updateShopPreferences(brandUser.getShopPreferences().copy(shouldShowVerticalImage = true))

        val retailerUser = retailerUserTesterFactory.signUp()
        val response = retailerUser.getRetailerProductBasedCollection(collection.token!!.toToken())

        assertThat(response.productTiles).hasSize(1)
        val tile = response.productTiles.first()
        assertThat(tile.imageOrientation).isEqualTo(LeanProductTile.ImageOrientation.PORTRAIT)
        assertThat(tile.bestImage?.optimizedUrl).isNotNull()
    }

    @Test
    @RunJobs
    fun `product tile bestImage URL is replaced only when Pincer higher-res experiment is enabled`() {
        val higherResModelVersion = HigherResReplacementRecommendation.ModelVersion.PINCER_V1
        val replacementUrl = "https://cdn.shopify.com/s/files/higher-res.jpg"
        val product = buildProductWithHeroAndProductImage()
        val originalUrl = product.images.single { it.type == HERO }.url!!
        seedDynamoHigherResReplacementSuggestion(
            productToken = product.token!!.toToken(),
            originalImageUrl = originalUrl,
            replacementImageUrl = replacementUrl,
        )
        val collection = createPublishedCollection(product)

        productExperimentation.setupExperimentation(
            controlHigherResReplacementModelVersions = listOf(higherResModelVersion),
        )
        val controlRetailer = retailerUserTesterFactory.signUp()
        val controlResponse = controlRetailer.getRetailerProductBasedCollection(collection.token!!.toToken())
        assertThat(controlResponse.productTiles.single().bestImage?.url).isEqualTo(originalUrl)

        productExperimentation.setupExperimentation(
            enableHigherResReplacementModelVersions = listOf(higherResModelVersion),
        )
        val treatmentRetailer = retailerUserTesterFactory.signUp()
        val treatmentResponse = treatmentRetailer.getRetailerProductBasedCollection(collection.token!!.toToken())
        assertThat(treatmentResponse.productTiles.single().bestImage?.url).isEqualTo(replacementUrl)
    }

    @Test
    fun `product tile imageOrientation is not portrait when vertical imagery is disabled`() {
        val product = buildProductWithHeroAndProductImage()

        val collection = createPublishedCollection(product)

        val retailerUser = retailerUserTesterFactory.signUp()
        val response = retailerUser.getRetailerProductBasedCollection(collection.token!!.toToken())

        assertThat(response.productTiles).hasSize(1)
        val tile = response.productTiles.first()
        assertThat(tile.imageOrientation).isNotEqualTo(LeanProductTile.ImageOrientation.PORTRAIT)
    }

    private fun buildProductWithHeroAndProductImage(): Product {
        val heroImage = brandUser.uploadImage().copy(type = HERO)
        val productImage = brandUser.uploadImage().copy(type = Image.Type.PRODUCT)
        return productBuilderProvider.get()
            .setImages(listOf(productImage, heroImage))
            .build(brand)
    }

    private fun createPublishedCollection(product: Product): ProductBasedCollection {
        return brandUser.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(product),
                brandToken = brand.token!!,
                thumbnailImage = brandUser.uploadImage(),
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

    private fun seedBanditDecision(productToken: Token<PRODUCT>, chosenImageToken: Token<IMAGE>) {
        productContentDecisions.putItem(
            productToken,
            ProductContentDecision(
                productToken = productToken,
                heroImageBandit = ProductContentDecision.HeroImageBandit(
                    policyVersion = ModelVersion.HIS_BANDIT_V3.name,
                    arms = listOf(ProductContentDecision.HeroImageBandit.Arm(chosenImageToken, propensity = 1.0)),
                ),
            ),
        )
    }
}
