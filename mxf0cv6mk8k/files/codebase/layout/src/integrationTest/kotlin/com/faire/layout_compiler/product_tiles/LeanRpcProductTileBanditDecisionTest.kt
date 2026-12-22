package com.faire.layout_compiler.product_tiles

import com.faire.address.Country.USA
import com.faire.brands.BrandEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.layout.ProductForEnrichment
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.users.RetailerUserTester
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.product_listing_quality.TestProductExperimentation
import com.faire.product_listing_quality.decision.ListingQualityProductContentDecisionsDynamoBackedDataProvider
import com.faire.product_listing_quality.decision.ProductContentDecision
import com.faire.proto.data.Image
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.HeroImageRecommendation.ModelVersion
import com.faire.scope.LegacyRenderingConfig
import com.faire.settings.CoreProductListingQualitySettings.ENABLE_HIS_BANDIT_V3_RETAILER_EXPERIENCE_261130
import com.faire.settings.CoreProductListingQualitySettings.PRODUCT_IMAGE_DECISION_CACHE_ENABLED
import com.faire.settings.FakeSettingAssignmentRecorder
import com.faire.settings.SettingsMutator
import com.faire.settings.writeConfiguration
import com.faire.vendor.amazon.dynamodb.FakeFaireDynamoDBClient
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import com.faire.proto.data.RpcProduct as RpcProductProto

/**
 * End-to-end coverage that a hero-image bandit decision is applied to the tile rendered by the layout
 * service graph. Seeds the `listing_quality_product_content_decision` DynamoDB table so the real
 * [com.faire.product_listing_quality.decision.DynamoDbProductImageDecisionModel] read path runs
 * through the wired [com.faire.enrichment.products.producers.ProductContentDecisionProducer] +
 * [com.faire.enrichment.products.producers.BanditMergedProductContentSuggestionsProducer] path.
 *
 * A single-arm bandit makes the weighted selection deterministic, so the chosen image is fixed
 * regardless of the per-request seed.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_TILE)
internal class LeanRpcProductTileBanditDecisionTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var layoutRpcProductTileDataWithBrandsProducerGraph: LayoutRpcProductTileDataWithBrandsProducerGraph

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var productExperimentation: TestProductExperimentation

    @Inject
    private lateinit var productContentDecisions: ListingQualityProductContentDecisionsDynamoBackedDataProvider

    @Inject
    private lateinit var faireDynamoDBClient: FakeFaireDynamoDBClient

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var settingAssignmentRecorder: FakeSettingAssignmentRecorder

    @Inject
    private lateinit var clock: Clock

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun beforeEach() {
        settingAssignmentRecorder.reset()
        faireDynamoDBClient.createTableForProvider(productContentDecisions)
        brand = testSetupHelper.createBrand(
            firstActiveAt = clock.currentDateTime().minusDays(30),
            shipsFromCountry = USA,
            initialProductCount = 0,
        )
        // Isolate the DynamoDB model read path; cache reconciliation is covered by unit tests.
        settingsMutator.writeSingleValue(PRODUCT_IMAGE_DECISION_CACHE_ENABLED, false)
    }

    @Test
    fun `bandit hero-image decision is applied to the layout tile only when enrolled in HIS_BANDIT_V3`() {
        val (product, heroImage, chosenImage) = createProductWithTwoImages()
        seedBanditDecision(product.token, chosenImage.token!!.toToken())

        // Not enrolled: the seeded decision is ignored and the original hero image is shown.
        productExperimentation.setupExperimentation()
        val controlTile = produceSingleTile(product)
        assertThat(controlTile.bestImage?.token).isEqualTo(heroImage.token)
        assertThat(controlTile.settingsToAssignOnView).doesNotContain(TestProductExperimentation.TEST_HIS_XPS.first().name)

        // Enrolled: the bandit's chosen image replaces the hero and the assignment is recorded.
        productExperimentation.setupExperimentation(enableHisModelVersions = listOf(ModelVersion.HIS_BANDIT_V3))
        val treatmentTile = produceSingleTile(product)
        assertThat(treatmentTile.bestImage?.token).isEqualTo(chosenImage.token)
        assertThat(treatmentTile.bestImage?.token).isNotEqualTo(heroImage.token)
        assertThat(treatmentTile.settingsToAssignOnView).contains(TestProductExperimentation.TEST_HIS_XPS.first().name)
    }

    @Test
    fun `records the HIS_BANDIT_V3 assignment once per request for both arms when products have policy rows`() {
        val first = createProductWithTwoImages()
        val second = createProductWithTwoImages()
        seedBanditDecision(first.product.token, first.chosenImage.token!!.toToken())
        seedBanditDecision(second.product.token, second.chosenImage.token!!.toToken())

        writeV3Arm(inTreatment = false)
        val controlRetailer = retailerUserTesterFactory.create()
        val controlTiles = produceTiles(controlRetailer, first.product, second.product)
            .associateBy { it.product!!.token }
        assertThat(controlTiles.getValue(first.product.token.id).bestImage?.token).isEqualTo(first.heroImage.token)
        assertThat(controlTiles.getValue(second.product.token.id).bestImage?.token).isEqualTo(second.heroImage.token)
        assertThat(
            settingAssignmentRecorder.countAssignments(ENABLE_HIS_BANDIT_V3_RETAILER_EXPERIENCE_261130),
        ).isEqualTo(1)
        settingAssignmentRecorder.assertBucketed(
            ENABLE_HIS_BANDIT_V3_RETAILER_EXPERIENCE_261130,
            controlRetailer.token.id,
            settingValue = false,
        )

        settingAssignmentRecorder.reset()
        writeV3Arm(inTreatment = true)
        val treatmentRetailer = retailerUserTesterFactory.create()
        val treatmentTiles = produceTiles(treatmentRetailer, first.product, second.product)
            .associateBy { it.product!!.token }
        assertThat(treatmentTiles.getValue(first.product.token.id).bestImage?.token).isEqualTo(first.chosenImage.token)
        assertThat(treatmentTiles.getValue(second.product.token.id).bestImage?.token).isEqualTo(second.chosenImage.token)
        assertThat(
            settingAssignmentRecorder.countAssignments(ENABLE_HIS_BANDIT_V3_RETAILER_EXPERIENCE_261130),
        ).isEqualTo(1)
        settingAssignmentRecorder.assertBucketed(
            ENABLE_HIS_BANDIT_V3_RETAILER_EXPERIENCE_261130,
            treatmentRetailer.token.id,
            settingValue = true,
        )
    }

    @Test
    fun `bandit hero-image decision applies an image from a color option`() {
        productExperimentation.setupExperimentation(enableHisModelVersions = listOf(ModelVersion.HIS_BANDIT_V3))
        val heroImage = testSetupHelper.createImage(type = Image.Type.HERO)
        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            images = listOf(heroImage),
            bestImage = heroImage,
            createProductOption = false,
        )
        testSetupHelper.createProductVariationMap(
            productToken = product.token,
            brandToken = brand.token,
        )
        val chosenOptionImage = testSetupHelper.createImage(type = Image.Type.PRODUCT_OPTION)
        testSetupHelper.createProductOption(
            productToken = product.token,
            brandToken = brand.token,
            variations = mapOf("Color" to "Red"),
            images = listOf(chosenOptionImage),
        )
        testSetupHelper.createProductOption(
            productToken = product.token,
            brandToken = brand.token,
            variations = mapOf("Color" to "Blue"),
            images = listOf(testSetupHelper.createImage(type = Image.Type.PRODUCT_OPTION)),
        )
        seedBanditDecision(product.token, chosenOptionImage.token!!.toToken())

        val tile = produceSingleTile(product)

        assertThat(tile.bestImage?.token).isEqualTo(chosenOptionImage.token)
    }

    private fun writeV3Arm(inTreatment: Boolean) {
        settingsMutator.writeConfiguration(ENABLE_HIS_BANDIT_V3_RETAILER_EXPERIENCE_261130) {
            experiment {
                traffic = ONE_HUNDRED_PERCENT
                control("control") {
                    ratio = if (inTreatment) ZERO_PERCENT else ONE_HUNDRED_PERCENT
                    value = false
                }
                treatment("treatment") {
                    ratio = if (inTreatment) ONE_HUNDRED_PERCENT else ZERO_PERCENT
                    value = true
                }
            }
        }
    }

    private data class ProductWithImages(
        val product: ProductEvent,
        val heroImage: Image,
        val chosenImage: Image,
    )

    private fun createProductWithTwoImages(): ProductWithImages {
        val heroImage = testSetupHelper.createImage(type = Image.Type.HERO)
        val chosenImage = testSetupHelper.createImage(type = Image.Type.PRODUCT)
        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            images = listOf(heroImage, chosenImage),
            bestImage = heroImage,
        )
        return ProductWithImages(product, heroImage, chosenImage)
    }

    private fun seedBanditDecision(productToken: Token<PRODUCT>, chosenImageToken: Token<IMAGE>) {
        productContentDecisions.putItem(
            productToken,
            ProductContentDecision(
                productToken = productToken,
                heroImageBandit = ProductContentDecision.HeroImageBandit(
                    policyVersion = ModelVersion.HIS_BANDIT_V3.name,
                    arms = listOf(
                        ProductContentDecision.HeroImageBandit.Arm(chosenImageToken, propensity = 1.0),
                    ),
                ),
            ),
        )
    }

    private fun produceSingleTile(product: ProductEvent): ProductTileData =
        produceTiles(retailerUserTesterFactory.create(), product).single()

    private fun produceTiles(
        retailerUser: RetailerUserTester,
        vararg products: ProductEvent,
    ): List<ProductTileData> {
        val productTokens = products.map { it.token }
        return retailerUser.inSession {
            layoutRpcProductTileDataWithBrandsProducerGraph.produce(
                productTokens = productTokens,
                productsAlreadyEnhanced = false,
                productsByRenderingConfig = mapOf(LegacyRenderingConfig.DISCOVER to productTokens),
                retrievalAndRankingDebugInfo = null,
                shouldComputeBrandRatings = true,
                products = productTokens.map(::createProduct),
                displayPage = ComponentDisplayPage.DISPLAY_PAGE_UNKNOWN,
            )
        }.products.values.single()
    }

    private fun createProduct(token: Token<PRODUCT>): ProductForEnrichment =
        ProductForEnrichment.fromProto(
            RpcProductProto(token = token.id, productCandidateId = "imp_${token.id}"),
        )
}
