package com.faire.layout.product_page

import com.faire.address.Country
import com.faire.app.AppHeaders
import com.faire.brand.reviews.CoreBrandReviewSettings.MINIMUM_BRAND_REVIEW_COUNT_FOR_RATING
import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClock
import com.faire.inference.features.FakeStreamingFeatureStoreServiceClient
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.getComponentByName
import com.faire.layout.getComponents
import com.faire.layout.getComponentsByName
import com.faire.layout.migrating.GlobalLayoutCalculatorTask
import com.faire.layout.product_page.ProductPageSimilarProductsRecommenderTest.TestSettings.TEST_ADS_SETTING
import com.faire.layout.users.AdminUserTester
import com.faire.layout.users.RetailerUserTester
import com.faire.localization.StringTranslator
import com.faire.product_tiles.ProductTileSetting.PRODUCT_TILE_VISUAL_OVERWHELM_CLEANUP_XP_260915
import com.faire.proto.data.BrandRelationship
import com.faire.proto.data.CarouselComponent
import com.faire.proto.data.Component
import com.faire.proto.data.GridComponent
import com.faire.proto.data.PromotedTypeList
import com.faire.proto.data.RpcProduct
import com.faire.proto.data.SearchRecommendedProductsRequest.ProductRecommendationSurface.PDP_SPOB
import com.faire.proto.inference.streaming.ProductForStreamingClickedProduct
import com.faire.proto.inference.streaming.StreamingClickedProduct
import com.faire.proto.products.PromotedType
import com.faire.proto.rfc3339.Timestamp
import com.faire.search.TestSearchServiceClient
import com.faire.settings.SettingsBinderModule
import com.faire.settings.SettingsMutator
import com.faire.settings.TestSetting
import com.faire.settings.definitions.ExperimentSetting
import com.faire.settings.definitions.SettingIdentifierType
import com.faire.settings.definitions.SettingsFrameworkMetadata.SettingValueVisibility.PUBLIC
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition
import com.faire.tasks.TestTaskRunner
import com.faire.test.LogLevel
import com.faire.test.RunJobs
import com.faire.test.WithLogLevel
import com.faire.webserver.subdomains.FaireDirectBrandAliasProvider
import com.faire.webserver.subdomains.TestFaireDirectBrandAliasProvider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.inject.ReusableTestModule
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import kotlin.reflect.jvm.jvmName

@TagProductArea(ProductArea.PRODUCT_PAGE)
@MiskTest(startService = true)
internal class ProductPageSimilarProductsRecommenderTest {
    @MiskTestModule
    private val module = TestModule()
    private class TestModule : ReusableTestModule() {
        override fun configure() {
            install(
                Modules.override(TestLayoutAppModule()).with(
                    object : KAbstractModule() {
                        override fun configure() {
                            bind<FaireDirectBrandAliasProvider>().to<TestFaireDirectBrandAliasProvider>()
                        }
                    },
                    SettingsBinderModule.buildCollections(TestSettings),
                ),
            )
        }
    }

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var stringTranslator: StringTranslator

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var faireDirectBrandAliasProvider: FaireDirectBrandAliasProvider

    @Inject
    private lateinit var streamingFeatureStoreServiceClient: FakeStreamingFeatureStoreServiceClient

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var adminUser: AdminUserTester
    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun setUp() {
        adminUser = adminUserTesterFactory.create()
        taskRunner.runTask<GlobalLayoutCalculatorTask>()

        retailerUser = retailerUserTesterFactory.create(
            country = Country.USA,
        )
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `similar products show the brand rating only for brands with enough reviews`() {
        settingsMutator.writeSingleValue(MINIMUM_BRAND_REVIEW_COUNT_FOR_RATING, 2)
        val product = testSetupHelper.createProductForBrand(
            brandToken = testSetupHelper.createBrand().token,
            taxonomyType = "Coffee Pods",
        )
        val similarProducts = similarProductsSetup()
        searchServiceClient.addRecommendedProducts(similarProducts.map { it.token })
        val unratedBrandToken = similarProducts.first().brandToken
        val ratedBrandToken = similarProducts.last().brandToken
        testSetupHelper.createBrandReviewSummary(unratedBrandToken, totalReviews = 1, overallRating = 4f)
        testSetupHelper.createBrandReviewSummary(ratedBrandToken, totalReviews = 3, overallRating = 4f)

        val ratingsByBrandToken = retailerUser.webSimilarProducts(product.token)!!.brandRatingsByBrandToken()

        assertThat(ratingsByBrandToken).containsOnlyKeys(similarProducts.map { it.brandToken.id })
        assertThat(ratingsByBrandToken.filterValues { it != null })
            .containsExactlyInAnyOrderEntriesOf(mapOf(ratedBrandToken.id to "4.0"))
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    @WithLogLevel(LogLevel.WARN)
    fun `when exception occurs the element is not generated`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token, taxonomyType = "Coffee Pods")

        // setup similar products
        val recommendedProducts = similarProductsSetup()
        searchServiceClient.addRecommendedProducts(recommendedProducts.map { it.token })

        assertThat(retailerUser.webSimilarProducts(product.token)).isNotNull()

        searchServiceClient.setServiceUnavailableForNextRecommendedProductsRequest(PDP_SPOB)

        assertThat(retailerUser.webSimilarProducts(product.token)).isNull()
        // The failure isolator treats this as a transient infra failure, so it logs a warning (not an
        // error) and excludes it from RecommenderFailureMetric.
        assertThat(
            TestWarningAppender.takeLastMessageContaining(
                "UPDATE failed for ProductPageSimilarProductsSduiProducerRecommender due to a transient infra " +
                    "failure, dropping it",
            ),
        ).isNotNull()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `similar products does not show up with FD relationship`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token, taxonomyType = "Coffee Pods")

        // add relationship
        val createBrandRelationshipEvent = testSetupHelper.createBrandRelationship(
            brandToken = brand.token,
            retailerToken = retailerUser.token,
            reason = BrandRelationship.Reason.ELEVATE,
        )

        // setup similar products
        val recommendedProducts = similarProductsSetup()
        searchServiceClient.addRecommendedProducts(recommendedProducts.map { it.token })

        assertThat(retailerUser.webSimilarProducts(product.token)).isNull()

        // delete relationship
        testSetupHelper.deleteBrandRelationship(
            createBrandRelationshipEvent,
        )

        // Similar products carousel shows up with recommended products
        assertThat(retailerUser.webSimilarProducts(product.token)!!.productTokens())
            .containsExactlyInAnyOrderElementsOf(recommendedProducts.map { it.token.id })
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `similar products not shown if theres an active FD discount`() {
        val targetBrand = testSetupHelper.createBrand(tokenAlias = "paul")
        val product = testSetupHelper.createProductForBrand(brandToken = targetBrand.token, taxonomyType = "Coffee Pods")

        // setup similar products
        val recommendedProducts = similarProductsSetup()
        searchServiceClient.addRecommendedProducts(recommendedProducts.map { it.token })

        val fdRetailerUser = retailerUserTesterFactory.create()

        // Set the FD subdomain for the brand
        testSetupHelper.createBrandSubdomain(
            brandToken = targetBrand.token,
            subdomain = targetBrand.tokenAlias!!,
        )
        val testProvider = faireDirectBrandAliasProvider as TestFaireDirectBrandAliasProvider
        testProvider.set(targetBrand.tokenAlias!!)

        assertThat(fdRetailerUser.webSimilarProducts(product.token)).isNull()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `similar products carousel can be served by SDUI product page endpoint`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            taxonomyType = "Coffee Pods",
        )

        // setup recently viewed
        val brand1Products = List(5) {
            testSetupHelper.createProductForBrand(brandToken = brand.token)
        }
        testSetupHelper.createRetailerProductsVisitData(
            retailerToken = retailerUser.token,
            productTokens = brand1Products.map { it.token },
            lastPerformedAt = clock.currentDateTime(),
        )
        setUpSfsRecentlyViewed(brand1Products.map { it.token.id })

        // setup similar products
        val recommendedProducts = similarProductsSetup()
        searchServiceClient.addRecommendedProducts(recommendedProducts.map { it.token })

        actionScopedRequestInformationProvider.asMobileClient(appOs = AppHeaders.APP_OS_IOS) {
            val components = retailerUser.getProductPageSDUIComponents(productToken = product.token).getComponents()
            val similarProductsComponent = components
                .single { it.loggingData?.componentName == ProductPageSduiCarousels.IOS_SIMILAR_PRODUCTS }
            assertThat(similarProductsComponent.loggingData!!.componentType).isEqualTo(GridComponent::class.jvmName)
            assertThat(similarProductsComponent.layoutElement).isNull()

            val recentlyViewedComponent = components
                .single { it.loggingData?.componentName == ProductPageSduiCarousels.IOS_RECENTLY_VIEWED_PRODUCTS }
            assertThat(recentlyViewedComponent.loggingData!!.componentType).isEqualTo(CarouselComponent::class.jvmName)
            assertThat(recentlyViewedComponent.layoutElement).isNull()

            // The modernized recommender adapts the grid's tiles to RenderableProductTile.
            with(similarProductsComponent.gridComponent!!) {
                assertThat(title!!.text).isEqualTo(stringTranslator.get("layout.api.product.similar-products.shopping-loop.title"))
                val renderableTiles = tiles.mapNotNull { it.renderableProductTile }
                assertThat(renderableTiles).hasSize(5)
                assertThat(
                    renderableTiles.mapNotNull { it.metadata?.productToken },
                ).containsExactlyInAnyOrderElementsOf(recommendedProducts.map { it.token.id })
                assertThat(renderableTiles).allSatisfy { tile ->
                    assertThat(tile.brandInfo!!.brandToken).isNotNull()
                    assertThat(tile.brandInfo!!.variant!!.mobileAndAbove!!.standard!!.name!!.brandName).isNotNull()
                }
            }

            // The recently-viewed carousel is served by ProductPageRecentlyViewedSduiProducerRecommender,
            // which adapts its tiles to RenderableProductTile.
            with(recentlyViewedComponent.carouselComponent!!) {
                val renderableTiles = tiles.mapNotNull { it.renderableProductTile }
                assertThat(renderableTiles).hasSize(5)
                assertThat(
                    renderableTiles.mapNotNull { it.metadata?.productToken },
                ).containsExactlyInAnyOrderElementsOf(brand1Products.map { it.token.id })
                assertThat(renderableTiles).allSatisfy { tile ->
                    assertThat(tile.brandInfo!!.brandToken).isEqualTo(brand.token.id)
                    assertThat(tile.brandInfo!!.variant!!.mobileAndAbove!!.standard!!.name!!.brandName)
                        .isEqualTo(brand.name)
                }
            }
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `only the similar products carousel backfills rootImpressionId, not unrelated carousels like recently viewed`() {
        settingsMutator.writeSingleValue(PRODUCT_TILE_VISUAL_OVERWHELM_CLEANUP_XP_260915, false)
        val product = setUpProductWithSimilarProducts()

        val brand1Products = List(5) { testSetupHelper.createProductForBrand(brandToken = product.brandToken) }
        testSetupHelper.createRetailerProductsVisitData(
            retailerToken = retailerUser.token,
            productTokens = brand1Products.map { it.token },
            lastPerformedAt = clock.currentDateTime(),
        )
        setUpSfsRecentlyViewed(brand1Products.map { it.token.id })

        actionScopedRequestInformationProvider.asMobileClient(appOs = AppHeaders.APP_OS_IOS) {
            val viewLayout = retailerUser.getProductPageSDUIComponents(
                productToken = product.token,
                parentImpressionId = "parent-impression-id",
            )

            val recentlyViewedTiles = viewLayout.carouselNamed(ProductPageSduiCarousels.IOS_RECENTLY_VIEWED_PRODUCTS)!!
                .tiles.map { it.renderableProductTile!! }
            assertThat(recentlyViewedTiles).isNotEmpty().allSatisfy { tile ->
                assertThat(tile.actions?.mediaOverlayBottomStart?.findSimilar?.rootImpressionId).isNull()
            }
            assertThat(
                viewLayout.getComponentByName(ProductPageSduiCarousels.IOS_SIMILAR_PRODUCTS)!!
                    .gridComponent!!.tiles.map {
                    it.renderableProductTile?.actions?.mediaOverlayBottomStart?.findSimilar?.rootImpressionId
                },
            ).containsOnly("parent-impression-id")
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `similar products carousel backfills rootImpressionId on the SDUI product page endpoint`() {
        settingsMutator.writeSingleValue(PRODUCT_TILE_VISUAL_OVERWHELM_CLEANUP_XP_260915, false)
        val product = setUpProductWithSimilarProducts()

        actionScopedRequestInformationProvider.asMobileClient(appOs = AppHeaders.APP_OS_IOS) {
            val components = retailerUser.getProductPageSDUIComponents(
                productToken = product.token,
                parentImpressionId = "parent-impression-id",
            ).getComponents()
            val similarProductsComponent = components
                .single { it.loggingData?.componentName == ProductPageSduiCarousels.IOS_SIMILAR_PRODUCTS }

            assertThat(
                similarProductsComponent.gridComponent!!.tiles.map {
                    it.renderableProductTile?.actions?.mediaOverlayBottomStart?.findSimilar?.rootImpressionId
                },
            ).containsOnly("parent-impression-id")
        }
    }

    private fun setUpProductWithSimilarProducts(): ProductEvent {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token, taxonomyType = "Coffee Pods")
        searchServiceClient.addRecommendedProducts(similarProductsSetup().map { it.token })
        return product
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `similar products carousel can include ads based on rpcProducts`() {
        val brand = testSetupHelper.createBrand()
        val anchorProduct = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            taxonomyType = "Coffee Pods",
        )

        // setup similar products
        val organicProducts = similarProductsSetup()
            .map { RpcProduct(token = it.token.id, productCandidateId = "organicIdFor${it.token}") }
        val adProduct = RpcProduct(
            token = organicProducts.last().token,
            isPromoted = true,
            promotedTypeList = PromotedTypeList(promotedTypes = listOf(PromotedType.ADS)),
            productCandidateId = "adsImpressionId",
        )
        // Inserting ad product in position 2
        val recommendedProducts = listOf(organicProducts.first(), adProduct) + organicProducts.drop(1)
        searchServiceClient.addRecommendedRpcProducts(recommendedProducts)
        searchServiceClient.addSettingToAssignOnViewForRecommendedSearch(TEST_ADS_SETTING.name)

        val sduiComponent = retailerUser
            .getProductPageSDUIComponents(productToken = anchorProduct.token)
            .getComponentsByName(ProductPageSduiCarousels.WEB_SIMILAR_PRODUCTS)
            .single()
        val renderableTiles = sduiComponent.gridComponent!!.tiles.map { it.renderableProductTile!! }
        with(renderableTiles[1]) {
            assertThat(metadata!!.productToken).isEqualTo(adProduct.token)
            assertThat(adDisclaimer).isNotNull()
            assertThat(metadata!!.loggingMetadata!!.promotedBy).containsOnly(PromotedType.ADS)
            assertThat(metadata!!.loggingMetadata!!.impressionId).isEqualTo("adsImpressionId")
        }
        assertThat(
            sduiComponent.onView.mapNotNull {
                it.assignSetting?.settingName
            },
        ).contains(TEST_ADS_SETTING.name)
    }

    private fun RetailerUserTester.webSimilarProducts(productToken: Token<PRODUCT>): Component? =
        getProductPageSDUIComponents(productToken = productToken)
            .getComponentByName(ProductPageSduiCarousels.WEB_SIMILAR_PRODUCTS)

    private fun similarProductsSetup(count: Int = 5): List<ProductEvent> {
        val productsUnderSameC3 = List(count) {
            val testBrand = testSetupHelper.createBrand(basedInCountry = Country.USA)
            testSetupHelper.createProductForBrand(
                brandToken = testBrand.token,
                taxonomyType = "Coffee Pods",
            )
        }
        return productsUnderSameC3
    }

    private fun setUpSfsRecentlyViewed(productTokenIds: List<String>) {
        streamingFeatureStoreServiceClient.setClickedProducts(
            productTokenIds.map { tokenId ->
                StreamingClickedProduct(
                    product = ProductForStreamingClickedProduct(productToken = tokenId),
                    timestamp = Timestamp(clock.currentTimeSeconds()),
                )
            },
        )
    }

    @TestSetting
    private object TestSettings : ObjectSettingsCollectionDefinition(ProductArea.SETTINGS) {
        val TEST_ADS_SETTING: ExperimentSetting<String, Token<BRAND>> by experiment(
            identifierType = SettingIdentifierType.BrandToken,
            defaultValue = "default value for setting without fsl",
            defaultTestValue = "default value for setting without fsl",
            docs = "docs Boolean",
            notifyAfter = "2021-01-01",
            exposeToPages = exposeToPages(PUBLIC),
        )
    }
}
