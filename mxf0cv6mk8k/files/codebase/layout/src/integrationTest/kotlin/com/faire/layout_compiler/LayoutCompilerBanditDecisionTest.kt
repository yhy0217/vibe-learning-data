package com.faire.layout_compiler

import com.faire.brands.BrandEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.layout.ResponsiveValue
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.layout_compiler.page_template.PageTemplate
import com.faire.layout_compiler.page_template.RecommenderSource
import com.faire.layout_compiler.page_template.pageTemplate
import com.faire.product_listing_quality.TestProductExperimentation
import com.faire.product_listing_quality.decision.ListingQualityProductContentDecisionsDynamoBackedDataProvider
import com.faire.product_listing_quality.decision.ProductContentDecision
import com.faire.product_listing_quality.logging.ProductImageDecisionKinesisRecorder
import com.faire.product_listing_quality.logging.ProductImageDecisionRecord
import com.faire.proto.data.CartPageLayoutRequest
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.Image
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.DisplayPage.CATEGORY_PAGE
import com.faire.proto.data.RpcProduct
import com.faire.proto.data.Spacing
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.HeroImageRecommendation.ModelVersion
import com.faire.scope.LegacyRenderingConfig
import com.faire.settings.CoreProductListingQualitySettings.PRODUCT_IMAGE_DECISION_CACHE_ENABLED
import com.faire.settings.SettingsMutator
import com.faire.vendor.amazon.FakeKinesisFirehoseClient
import com.faire.vendor.amazon.KinesisFirehoseClient
import com.faire.vendor.amazon.dynamodb.FakeFaireDynamoDBClient
import com.google.inject.Injector
import com.google.inject.assistedinject.Assisted
import com.google.inject.assistedinject.AssistedInject
import com.google.inject.assistedinject.FactoryModuleBuilder
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.inject.ReusableTestModule
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class LayoutCompilerBanditDecisionTest {
    @MiskTestModule
    private val module = TestModule()

    private class TestModule : ReusableTestModule() {
        override fun configure() {
            install(
                Modules.override(TestLayoutAppModule()).with(
                    object : KAbstractModule() {
                        override fun configure() {
                            install(FactoryModuleBuilder().build(BanditLayoutCompilerFactory::class.java))
                        }
                    },
                ),
            )
        }
    }

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var layoutCompilerFactory: BanditLayoutCompilerFactory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var injector: Injector

    @Inject
    private lateinit var productExperimentation: TestProductExperimentation

    @Inject
    private lateinit var productContentDecisions: ListingQualityProductContentDecisionsDynamoBackedDataProvider

    @Inject
    private lateinit var faireDynamoDBClient: FakeFaireDynamoDBClient

    @Inject
    private lateinit var kinesisFirehoseClient: FakeKinesisFirehoseClient

    @Inject
    private lateinit var productImageDecisionKinesisRecorder: ProductImageDecisionKinesisRecorder

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var brand: BrandEvent
    private lateinit var retailer: RetailerUserTester

    @BeforeEach
    fun setUp() {
        faireDynamoDBClient.createTableForProvider(productContentDecisions)
        kinesisFirehoseClient.reset()
        settingsMutator.writeSingleValue(PRODUCT_IMAGE_DECISION_CACHE_ENABLED, false)
        productExperimentation.setupExperimentation(enableHisModelVersions = listOf(ModelVersion.HIS_BANDIT_V3))
        brand = testSetupHelper.createBrand()
        retailer = retailerUserTesterFactory.create()
    }

    @Test
    fun `hero image selection evaluates and logs only distinct surviving rendered products with impression ids`() {
        val inactiveBrand = testSetupHelper.createBrand(active = false)
        val surviving = createProductWithChosenImage()
        val duplicated = createProductWithChosenImage()
        val filteredOut = createProductWithChosenImage(brandToken = inactiveBrand.token)
        val truncated = createProductWithChosenImage()
        val finalAdjustmentDropped = createProductWithChosenImage()

        val truncatedCarouselRecommender = TestProductCarouselRecommender(
            onClickEventName = "truncated_carousel",
            rpcProducts = listOf(
                RpcProduct(token = surviving.product.token.id),
                RpcProduct(token = filteredOut.product.token.id),
                RpcProduct(token = duplicated.product.token.id),
                RpcProduct(token = truncated.product.token.id),
            ),
            maxTileOverride = 2,
        ).injected()
        val duplicateCarouselRecommender = TestSecondProductCarouselRecommender(
            onClickEventName = "duplicate_carousel",
            rpcProducts = listOf(
                RpcProduct(token = duplicated.product.token.id),
            ),
        ).injected()
        val droppedInFinalAdjustmentRecommender = TestFinalAdjustmentDropRecommender(
            onClickEventName = "dropped_carousel",
            rpcProducts = listOf(
                RpcProduct(token = finalAdjustmentDropped.product.token.id),
            ),
        ).injected()

        val layoutCompiler = layoutCompilerFactory.create(
            identifierBasedRecommendersArg = listOf(
                truncatedCarouselRecommender,
                duplicateCarouselRecommender,
                droppedInFinalAdjustmentRecommender,
            ),
        )

        val elements = retailer.inSession {
            layoutCompiler.getLayoutElements("test")
        }
        productImageDecisionKinesisRecorder.flush()

        val renderedTiles = elements.flatMap { element ->
            element.layoutElementData.mapNotNull { it.leanProductWithBrandTile?.product }
        }
        assertThat(renderedTiles.map { it.product!!.token!! }).containsExactlyInAnyOrder(
            surviving.product.token.id,
            duplicated.product.token.id,
            duplicated.product.token.id,
        )
        val renderedImpressionIdsByProductToken = renderedTiles.groupBy(
            keySelector = { it.product!!.token!! },
            valueTransform = { it.product!!.impressionId!! },
        )
        assertThat(renderedTiles).allSatisfy { tile ->
            assertThat(tile.product!!.impressionId).isNotBlank()
        }
        val renderedHeroByProductToken = renderedTiles.associate { tile ->
            tile.product!!.token!! to tile.bestImage!!.token!!
        }
        assertThat(renderedHeroByProductToken).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                surviving.product.token.id to surviving.chosenImage.token!!,
                duplicated.product.token.id to duplicated.chosenImage.token!!,
            ),
        )

        val decisionRecords = kinesisFirehoseClient
            .getRecordsOrThrow(KinesisFirehoseClient.LQ_PRODUCT_IMAGE_DECISIONS)
            .filterIsInstance<ProductImageDecisionRecord>()
        assertThat(decisionRecords.map { it.productToken }).containsExactlyInAnyOrder(
            surviving.product.token.id,
            duplicated.product.token.id,
        )
        assertThat(decisionRecords).allSatisfy { record ->
            assertThat(record.impressionId).isNotBlank()
            assertThat(renderedImpressionIdsByProductToken.getValue(record.productToken))
                .contains(record.impressionId)
        }
    }

    private data class ProductWithChosenImage(
        val product: ProductEvent,
        val chosenImage: Image,
    )

    private fun createProductWithChosenImage(brandToken: Token<BRAND> = brand.token): ProductWithChosenImage {
        val heroImage = testSetupHelper.createImage(type = Image.Type.HERO)
        val chosenImage = testSetupHelper.createImage(type = Image.Type.PRODUCT)
        val product = testSetupHelper.createProductForBrand(
            brandToken = brandToken,
            images = listOf(heroImage, chosenImage),
            bestImage = heroImage,
        )
        productContentDecisions.putItem(
            product.token,
            ProductContentDecision(
                productToken = product.token,
                heroImageBandit = ProductContentDecision.HeroImageBandit(
                    policyVersion = ModelVersion.HIS_BANDIT_V3.name,
                    arms = listOf(
                        ProductContentDecision.HeroImageBandit.Arm(chosenImage.token!!.toToken(), propensity = 1.0),
                    ),
                ),
            ),
        )
        return ProductWithChosenImage(product, chosenImage)
    }

    private fun <T : IdentifierBasedLayoutRecommender> T.injected(): T = apply { injector.injectMembers(this) }

    internal class BanditTestLayoutCompiler @AssistedInject constructor(
        @Assisted private val identifierBasedRecommendersArg: List<IdentifierBasedLayoutRecommender>,
    ) : LayoutCompiler<CartPageLayoutRequest>(
        displayPage = CATEGORY_PAGE,
        displayPageType = DisplayPageType.DISPLAY_PAGE_TYPE_UNKNOWN,
        badgeRenderingConfig = { LegacyRenderingConfig.DISCOVER },
        regenerateSyncIfEmpty = true,
    ) {
        override fun getIdentifierBasedRecommendersForCompiler(): List<IdentifierBasedLayoutRecommender> =
            identifierBasedRecommendersArg

        override fun getPageTemplate(context: LayoutCompilerContext): PageTemplate {
            val source = object : RecommenderSource() {
                val all = dynamicSource(identifierBasedRecommendersArg.map { it::class })
            }
            return pageTemplate(source) { recs, _ ->
                stackSection(
                    isRequiredForInteractivity = false,
                    style = null,
                    rowSpacing = ResponsiveValue.uniform(Spacing.SPACING_NONE),
                ) {
                    componentGroup(recs.all)
                }
            }
        }
    }

    internal interface BanditLayoutCompilerFactory {
        fun create(
            identifierBasedRecommendersArg: List<IdentifierBasedLayoutRecommender>,
        ): BanditTestLayoutCompiler
    }

    private open class TestProductCarouselRecommender(
        private val onClickEventName: String,
        private val rpcProducts: List<RpcProduct>,
        maxTileOverride: Int? = null,
    ) : IdentifierBasedLayoutRecommender() {
        override val config = RecommenderConfig(
            shuffleTokens = false,
            minTileOverride = 1,
            maxTileOverride = maxTileOverride,
            filterContent = true,
            populateTokenBasedLayoutData = true,
            recommenderClassNameOverride = onClickEventName,
        )

        override fun recommend(context: LayoutCalculatorContext, identifier: String?): List<LayoutElement> {
            return listOf(
                LayoutElement(
                    identifier = identifier,
                    onClickEventName = onClickEventName,
                    tokens = rpcProducts.mapNotNull { it.token },
                    type = LayoutElement.Type.PRODUCT_TILE_CAROUSEL,
                    rpcProducts = rpcProducts,
                ),
            )
        }
    }

    private class TestSecondProductCarouselRecommender(
        onClickEventName: String,
        rpcProducts: List<RpcProduct>,
    ) : TestProductCarouselRecommender(onClickEventName, rpcProducts)

    private class TestFinalAdjustmentDropRecommender(
        onClickEventName: String,
        rpcProducts: List<RpcProduct>,
    ) : TestProductCarouselRecommender(onClickEventName, rpcProducts) {
        override fun finalAdjustment(
            context: LayoutCompilerContext,
            ownData: LayoutElementRecommenderDataInterface,
            allRecommenderData: List<RecommenderData>,
        ): LayoutElementRecommenderDataInterface? = null
    }
}
