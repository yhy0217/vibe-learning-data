package com.faire.layout.product_page

import com.faire.address.Country
import com.faire.api.isNotFound
import com.faire.brand.createShopPreferences
import com.faire.brands.BrandEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.category.CategoryNames
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION_ITEM
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClock
import com.faire.data.provider.DataProviderTester
import com.faire.events.ImpressionTester
import com.faire.events.ProductImpression
import com.faire.inference.features.FakeStreamingFeatureStoreServiceClient
import com.faire.layout.LayoutProductDetailPageSettings.PDP_CONTINUE_YOUR_SEARCH_ENABLED
import com.faire.layout.LayoutServiceSetting.PDP_BUY_MODE_JOURNEY_AWARE_MINI_SHOP_261106
import com.faire.layout.LayoutServiceSetting.PDP_CONTINUE_YOUR_SEARCH_BRAND_CAROUSEL_261027
import com.faire.layout.LayoutServiceSetting.PDP_MINI_SHOP_BRAND_BESTSELLERS_GATE_ENABLED
import com.faire.layout.LayoutSetting.MFB_SEARCH_MIGRATION_260707
import com.faire.layout.OnClickEventNames.MINI_BRAND_BESTSELLERS_CAROUSEL
import com.faire.layout.OnClickEventNames.MINI_BRAND_COLLECTION
import com.faire.layout.OnClickEventNames.MINI_BRAND_NEW_SINCE_LAST_ORDER_CAROUSEL
import com.faire.layout.OnClickEventNames.PDP_CONTINUE_YOUR_SEARCH_BRAND_CAROUSEL
import com.faire.layout.OnClickEventNames.PDP_MORE_FROM_MAKER
import com.faire.layout.OnClickEventNames.PDP_MORE_FROM_MAKER_HEADER
import com.faire.layout.OnClickEventNames.PDP_RECENTLY_VIEWED
import com.faire.layout.OnClickEventNames.PDP_REVIEW_SECTION
import com.faire.layout.OnClickEventNames.PDP_STANDALONE_COMPARE_FLARE
import com.faire.layout.OnClickEventNames.SHOP_ALL_BUTTON
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.getComponents
import com.faire.layout.migrating.GlobalLayoutCalculatorTask
import com.faire.layout.users.AnonymousUserTester
import com.faire.layout.users.RetailerUserTester
import com.faire.localization.LocaleKey
import com.faire.messenger.client.FakeMessengerServiceClient
import com.faire.product.CountType
import com.faire.product_based_collections.ProductBasedCollectionEvent
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929
import com.faire.proto.data.Action
import com.faire.proto.data.AssignSettingAction
import com.faire.proto.data.BrandOrder
import com.faire.proto.data.BrandPageSearchContext
import com.faire.proto.data.ButtonElement
import com.faire.proto.data.Component
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.OrderItem
import com.faire.proto.data.ProductBasedCollectionState
import com.faire.proto.data.ProductPageLayoutRequest.GridSize.DESKTOP
import com.faire.proto.data.Spacing
import com.faire.proto.data.TextStyleType
import com.faire.proto.data.Tile
import com.faire.proto.data.WebClientSize
import com.faire.proto.inference.streaming.ProductForStreamingClickedProduct
import com.faire.proto.inference.streaming.StreamingClickedProduct
import com.faire.proto.logging.ProductContainerVariant.PRODUCT_MINI_BRAND_SHOP_CONTEXTUAL_BESTSELLERS
import com.faire.proto.logging.ProductContainerVariant.PRODUCT_MINI_BRAND_SHOP_CONTEXTUAL_NEW_SINCE_LAST_ORDER
import com.faire.proto.logging.ProductSurfaceContainer.PRODUCT_MINI_BRAND_SHOP_CONTEXTUAL
import com.faire.proto.rfc3339.Timestamp
import com.faire.recommendations.data_providers.SwingSameBrandRecommendationsProvider
import com.faire.search.TestSearchServiceClient
import com.faire.search.ranking.features.FeatureIdentifierUtil
import com.faire.search.ranking.systems.RankingSource
import com.faire.search.recording.RawRankingCandidate
import com.faire.search.recording.RawRankingCandidatesRecorder
import com.faire.search.settings.CoreSearchQueryUnderstandingAndRetrievalSetting
import com.faire.settings.FakeSettingAssignmentRecorder
import com.faire.settings.SettingsMutator
import com.faire.tasks.TestTaskRunner
import com.faire.test.RunJobs
import com.faire.vendor.amazon.FakeKinesisFirehoseClient
import com.faire.vendor.amazon.KinesisFirehoseClient.Companion.RAW_RANKING_CANDIDATES_STREAM
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.util.concurrent.TimeUnit

/** Matches LayoutInferenceVisionV21ScoringModel.VISION_V21_SCORER_NAME (internal). */
private const val VISION_V21_SCORER_NAME_IN_RAW_RANKING_LOGS = "product_product_vision_v2_1_scorer"
private const val MINI_SHOP_TAXONOMY = "Coffee Pods"
private const val MINI_SHOP_VISIBLE_ROW_SIZE = 6
private const val OVERLAPPING_CANDIDATE_COUNT = 2
private const val BESTSELLERS_CANDIDATE_SET_ID = "new-to-brand-mini-shop-candidates"
private const val RETURNING_CANDIDATE_SET_ID = "returning-mini-shop-candidates"
private const val ADDED_SINCE_LAST_ORDER_BADGE = "ADDED_SINCE_LAST_ORDER"

@TagProductArea(ProductArea.PRODUCT_PAGE)
@MiskTest(startService = true)
internal class ProductPageSDUITest {

    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var rawRankingCandidatesRecorder: RawRankingCandidatesRecorder

    @Inject
    private lateinit var kinesisFirehoseClient: FakeKinesisFirehoseClient

    @Inject
    private lateinit var streamingFeatureStoreServiceClient: FakeStreamingFeatureStoreServiceClient

    @Inject
    private lateinit var messengerServiceClient: FakeMessengerServiceClient

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var dataProviderTester: DataProviderTester

    @Inject
    private lateinit var impressionTester: ImpressionTester

    @Inject
    private lateinit var settingAssignmentRecorder: FakeSettingAssignmentRecorder

    private lateinit var usaRetailerUser: RetailerUserTester
    private lateinit var brand: BrandEvent
    private lateinit var product: ProductEvent

    @BeforeEach
    fun setup() {
        usaRetailerUser = retailerUserTesterFactory.create(
            country = Country.USA,
        )
        val brandEvent = testSetupHelper.createBrand()
        brand = brandEvent

        product = testSetupHelper.createProductForBrand(brand.token)

        settingsMutator.writeSingleValue(MFB_SEARCH_MIGRATION_260707, false)
        settingsMutator.writeSingleValue(PDP_BUY_MODE_JOURNEY_AWARE_MINI_SHOP_261106, false)

        taskRunner.runTask<GlobalLayoutCalculatorTask>()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `Buy Mode treatment allocates around visible CYS`() {
        val page = buyModeMiniShopWithCys(sectionSize = 8)

        assertCysOwnsItsExperiment(page.cys)
        assertThat(page.miniShop).hasSize(3)
        assertThat(page.cys.productTokens()).containsExactlyElementsOf(page.cysProducts.map { it.token.id })
        val claimed = listOf(page.cys) + page.miniShop
        assertThat(claimed.flatMap { it.productTokens().take(MINI_SHOP_VISIBLE_ROW_SIZE) })
            .hasSize(claimed.size * MINI_SHOP_VISIBLE_ROW_SIZE)
            .doesNotHaveDuplicates()
        val impressions = cysProductImpressions()
        assertThat(impressions.map { it.productToken })
            .containsExactlyInAnyOrderElementsOf(page.cysProducts.map { it.token.id })
        assertThat(impressions).allSatisfy {
            assertThat(it.postSlottingCandidateSetId).isEqualTo(RETURNING_CANDIDATE_SET_ID)
        }
        assertBuyModeAssignmentAtMiniShop(page.components, page.grid)
        assertThat(page.components.indexOf(page.cys)).isLessThan(page.components.indexOf(page.grid))
    }

    @ParameterizedTest
    @ValueSource(ints = [4, 6])
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `control shares one attributed bestsellers search with a qualifying collection`(count: Int) {
        val seed = seedBuyModeMiniShop(overlappingCandidateCount = 0)
        settingsMutator.writeSingleValue(PDP_BUY_MODE_JOURNEY_AWARE_MINI_SHOP_261106, false)
        settingsMutator.writeSingleValue(PDP_MINI_SHOP_BRAND_BESTSELLERS_GATE_ENABLED, true)
        val candidates = seed.journeyProducts.take(count).map { it.token }
        searchServiceClient.overrideBestSellerProductsByBrand(brand.token, candidates, seed.retailer.token)
        searchServiceClient.overrideBrandProductsPostSlottingCandidateSetId(BESTSELLERS_CANDIDATE_SET_ID)
        impressionTester.clear()

        val page = actionScopedRequestInformationProvider.asMobileClient {
            seed.retailer.getProductPageSDUIComponents(seed.source.token)
        }

        val requestId = page.loggingData!!.requestId!!
        val search = searchServiceClient.getAllPreviousSearchBrandProductsRequests()
            .single { it.category == CategoryNames.BESTSELLERS && it.requestId == requestId }
        with(search) {
            assertThat(brandToken).isEqualTo(brand.token.id)
            assertThat(retailerToken).isEqualTo(seed.retailer.token.id)
            assertThat(paginationData!!.pageNumber).isEqualTo(1L)
            assertThat(paginationData!!.pageSize).isEqualTo(31L)
            assertThat(productContainerDefinition!!.productSurfaceContainer).isEqualTo(PRODUCT_MINI_BRAND_SHOP_CONTEXTUAL)
            assertThat(productContainerDefinition!!.productContainerVariant).isEqualTo(PRODUCT_MINI_BRAND_SHOP_CONTEXTUAL_BESTSELLERS)
        }
        val row = page.getComponents().single {
            it.loggingData?.componentName == MINI_BRAND_BESTSELLERS_CAROUSEL || it.loggingData?.componentName == MINI_BRAND_COLLECTION
        }
        if (count == MINI_SHOP_VISIBLE_ROW_SIZE) {
            assertThat(row.loggingData!!.componentName).isEqualTo(MINI_BRAND_BESTSELLERS_CAROUSEL)
            val carousel = row.carouselComponent!!
            assertThat(carousel.productTokens()).containsExactlyElementsOf(candidates.map { it.id })
            carousel.assertMiniShopImpressions(
                impressionTester = impressionTester,
                expectedVariant = PRODUCT_MINI_BRAND_SHOP_CONTEXTUAL_BESTSELLERS,
                expectedCandidateSetId = BESTSELLERS_CANDIDATE_SET_ID,
            )
        } else {
            assertThat(row.loggingData!!.componentName).isEqualTo(MINI_BRAND_COLLECTION)
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `Buy Mode new-to-brand treatment shows grid bestsellers and collection with unique visible products`() {
        val seed = seedBuyModeMiniShop()
        settingsMutator.writeSingleValue(PDP_MINI_SHOP_BRAND_BESTSELLERS_GATE_ENABLED, false)
        val retailer = seed.retailer
        val source = seed.source
        searchServiceClient.overrideBrandProductsPostSlottingCandidateSetId(BESTSELLERS_CANDIDATE_SET_ID)
        impressionTester.clear()
        val components = actionScopedRequestInformationProvider.asMobileClient {
            retailer.getProductPageSDUIComponents(source.token).getComponents()
        }
        val miniShop = components.filter {
            it.loggingData?.componentName == MINI_BRAND_BESTSELLERS_CAROUSEL ||
                it.loggingData?.componentName == MINI_BRAND_COLLECTION ||
                it.loggingData?.componentName?.endsWith(PDP_MORE_FROM_MAKER) == true
        }

        assertThat(miniShop.map { it.loggingData!!.componentName }).containsExactly(
            "android$PDP_MORE_FROM_MAKER",
            MINI_BRAND_BESTSELLERS_CAROUSEL,
            MINI_BRAND_COLLECTION,
        )
        assertThatMetric(BuyModeJourneyResolvedMetric).withLabels(
            BuyModeJourneyResolvedMetric.Labels.BUCKET withValue BuyModePdpBucket.TREATMENT,
            BuyModeJourneyResolvedMetric.Labels.JOURNEY withValue BuyModeJourneyType.NEW_TO_BRAND,
        ).hasCountOf(1)
        assertMiniShopInitiallyVisibleProducts(miniShop)
        assertBuyModeAssignmentAtMiniShop(components, miniShop.first())
        val bestsellers = miniShop.single {
            it.loggingData?.componentName == MINI_BRAND_BESTSELLERS_CAROUSEL
        }.carouselComponent!!
        assertThat(bestsellers.productTokens()).containsExactlyElementsOf(seed.journeyProducts.map { it.token.id })
        bestsellers.assertMiniShopImpressions(
            impressionTester = impressionTester,
            expectedVariant = PRODUCT_MINI_BRAND_SHOP_CONTEXTUAL_BESTSELLERS,
            expectedCandidateSetId = BESTSELLERS_CANDIDATE_SET_ID,
        )
        assertThat(miniShop).allSatisfy { component ->
            assertThat(component.onView.mapNotNull { it.assignSetting?.settingName })
                .contains(PDP_BUY_MODE_JOURNEY_AWARE_MINI_SHOP_261106.name)
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `new-since date badges stay on their carousel when products also appear in the grid`(renderable: Boolean) {
        val seed = seedBuyModeMiniShop(sectionSize = 8)
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929, renderable)
        clock.recede(10, TimeUnit.DAYS)
        val anchor = clock.currentDateTime()
        seed.retailer.orderProduct(seed.source.token, brand.token, state = OrderItem.State.SHIPPED)
        testSetupHelper.createBrandOrder(
            retailerToken = seed.retailer.token,
            brandToken = brand.token,
            state = BrandOrder.State.DELIVERED,
            createdAt = anchor,
        )
        clock.advance(10, TimeUnit.DAYS)
        searchServiceClient.overrideProductsByBrand(
            brand = brand.token,
            productTokens = seed.journeyProducts.map { it.token },
            retailer = seed.retailer.token,
        )
        seed.journeyProducts.forEach {
            searchServiceClient.overrideFirstPurchasableAt(it.token, clock.currentDateTime())
        }
        val sharedProducts = seed.journeyProducts.takeLast(2)
        dataProviderTester.loadFromFileLines<SwingSameBrandRecommendationsProvider>(
            fileLines = (sharedProducts + seed.gridProducts).mapIndexed { index, candidate ->
                "${seed.source.token}\t${candidate.token}\t${1.0 - index * 0.01}"
            },
        )
        impressionTester.clear()

        val components = actionScopedRequestInformationProvider.asMobileClient {
            seed.retailer.getProductPageSDUIComponents(seed.source.token).getComponents()
        }
        val carousel = components.single {
            it.loggingData?.componentName == MINI_BRAND_NEW_SINCE_LAST_ORDER_CAROUSEL
        }.carouselComponent!!
        assertThat(carousel.tiles).hasSize(seed.journeyProducts.size).allSatisfy { tile ->
            assertThat(tile.displayedBadgeTypes()).containsExactly(ADDED_SINCE_LAST_ORDER_BADGE)
        }
        val grid = components.single { it.loggingData?.componentName?.endsWith(PDP_MORE_FROM_MAKER) == true }
        assertThat(grid.productTokens()).containsAll(sharedProducts.map { it.token.id })
        assertThat(grid.gridComponent!!.tiles).isNotEmpty().allSatisfy { tile ->
            assertThat(tile.displayedBadgeTypes()).doesNotContain(ADDED_SINCE_LAST_ORDER_BADGE)
        }
        val collection = components.single { it.loggingData?.componentName == MINI_BRAND_COLLECTION }
        assertThat(collection.carouselComponent!!.tiles).isNotEmpty().allSatisfy { tile ->
            assertThat(tile.displayedBadgeTypes()).doesNotContain(ADDED_SINCE_LAST_ORDER_BADGE)
        }
        val dateImpressions = impressionTester.getBadgeImpressions().filter { it.badgeType == ADDED_SINCE_LAST_ORDER_BADGE }
        assertThat(dateImpressions.map { it.productToken })
            .containsExactlyInAnyOrderElementsOf(seed.journeyProducts.map { it.token.id })
        assertThat(dateImpressions).allSatisfy { impression ->
            with(impression) {
                assertThat(path).endsWith("/$MINI_BRAND_NEW_SINCE_LAST_ORDER_CAROUSEL")
                assertThat(displayToUser).isTrue()
                assertThat(badgeMessage).startsWith("Added ")
            }
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `Buy Mode returning treatment shows filtered new-since and collection with unique visible products`() {
        val seed = seedBuyModeMiniShop()
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929, true)
        clock.recede(10, TimeUnit.DAYS)
        val anchor = clock.currentDateTime()
        seed.retailer.orderProduct(seed.source.token, brand.token, state = OrderItem.State.SHIPPED)
        clock.advance(10, TimeUnit.DAYS)
        val beforeAnchor = testSetupHelper.createProductForBrand(brand.token, taxonomyType = MINI_SHOP_TAXONOMY)
        val atAnchor = testSetupHelper.createProductForBrand(brand.token, taxonomyType = MINI_SHOP_TAXONOMY)
        searchServiceClient.overrideProductsByBrand(
            brand = brand.token,
            productTokens = listOf(beforeAnchor.token, atAnchor.token) + seed.journeyCandidates.map { it.token },
            retailer = seed.retailer.token,
        )
        searchServiceClient.overrideFirstPurchasableAt(beforeAnchor.token, anchor.minusMillis(1))
        searchServiceClient.overrideFirstPurchasableAt(atAnchor.token, anchor)
        seed.journeyCandidates.forEach {
            searchServiceClient.overrideFirstPurchasableAt(it.token, clock.currentDateTime())
        }

        searchServiceClient.overrideBrandProductsPostSlottingCandidateSetId(RETURNING_CANDIDATE_SET_ID)
        impressionTester.clear()
        val components = actionScopedRequestInformationProvider.asMobileClient {
            seed.retailer.getProductPageSDUIComponents(seed.source.token).getComponents()
        }
        val miniShop = components.filter {
            it.loggingData?.componentName == MINI_BRAND_NEW_SINCE_LAST_ORDER_CAROUSEL ||
                it.loggingData?.componentName == MINI_BRAND_COLLECTION ||
                it.loggingData?.componentName?.endsWith(PDP_MORE_FROM_MAKER) == true
        }

        assertThat(miniShop.map { it.loggingData!!.componentName }).containsExactly(
            "android$PDP_MORE_FROM_MAKER",
            MINI_BRAND_NEW_SINCE_LAST_ORDER_CAROUSEL,
            MINI_BRAND_COLLECTION,
        )
        assertMiniShopInitiallyVisibleProducts(miniShop)
        assertBuyModeAssignmentAtMiniShop(components, miniShop.first())
        assertThat(searchServiceClient.getPreviousSearchBrandProductsRequest()!!.firstPurchasableAfterMillis)
            .isEqualTo(anchor.millis)
        assertThat(searchServiceClient.getAllPreviousSearchBrandProductsRequests().map { it.category })
            .doesNotContain(CategoryNames.BESTSELLERS)
        val returningCarousel = miniShop.single {
            it.loggingData!!.componentName == MINI_BRAND_NEW_SINCE_LAST_ORDER_CAROUSEL
        }.carouselComponent!!
        assertThat(returningCarousel.tiles.map { it.renderableProductTile!!.metadata!!.productToken })
            .containsExactlyInAnyOrderElementsOf(seed.journeyProducts.map { it.token.id })
        returningCarousel.assertMiniShopImpressions(
            impressionTester = impressionTester,
            expectedVariant = PRODUCT_MINI_BRAND_SHOP_CONTEXTUAL_NEW_SINCE_LAST_ORDER,
            expectedCandidateSetId = RETURNING_CANDIDATE_SET_ID,
        )
        assertThat(miniShop).allSatisfy { component ->
            assertThat(component.onView.mapNotNull { it.assignSetting?.settingName })
                .contains(PDP_BUY_MODE_JOURNEY_AWARE_MINI_SHOP_261106.name)
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `Buy Mode control assigns at mini shop boundary without a header`() {
        val seed = seedBuyModeMiniShop()
        settingsMutator.writeSingleValue(PDP_BUY_MODE_JOURNEY_AWARE_MINI_SHOP_261106, false)
        settingAssignmentRecorder.reset()

        val components = actionScopedRequestInformationProvider.asMobileClient {
            seed.retailer.getProductPageSDUIComponents(seed.source.token).getComponents()
        }
        val grid = components.first { it.loggingData?.componentName?.endsWith(PDP_MORE_FROM_MAKER) == true }

        assertBuyModeAssignmentAtMiniShop(components, grid)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `throws exception when there isn't a product token`() {
        actionScopedRequestInformationProvider.asMobileClient {
            assertThatThrownBy {
                usaRetailerUser.getProductPageSDUIComponents(productToken = null)
            }.isNotFound()
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `logged out user can access product page SDUI endpoint`() {
        val loggedOutUser = anonymousUserTesterFactory.create()
        actionScopedRequestInformationProvider.asMobileClient {
            val viewLayout = loggedOutUser.getProductPageSDUIComponents(product.token)
            assertThat(viewLayout).isNotNull()
            with(viewLayout.loggingData!!) {
                assertThat(viewDisplayPage).isEqualTo(DisplayPageType.PRODUCT_PAGE)
                assertThat(viewInstanceIdentifier).isEqualTo(product.token.id)
            }
            val componentNames = viewLayout.getComponents().mapNotNull { it.loggingData?.componentName }
            assertThat(componentNames).noneMatch { it.contains("products_you_might_also_like") }
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `builds view layout logging data correctly`() {
        actionScopedRequestInformationProvider.asMobileClient {
            val viewLayout = usaRetailerUser.getProductPageSDUIComponents(product.token)
            with(viewLayout.loggingData!!) {
                assertThat(viewDisplayPage).isEqualTo(DisplayPageType.PRODUCT_PAGE)
                assertThat(viewInstanceIdentifier).isEqualTo(product.token.id)
            }
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `components are in the expected order`() {
        // The shop-all button is gated on the below-the-fold info hierarchy redesign, whose audience
        // includes the Android app.
        val expectedOrder = listOf(
            "android$PDP_MORE_FROM_MAKER_HEADER",
            "android$PDP_MORE_FROM_MAKER",
            "android$SHOP_ALL_BUTTON",
            PDP_REVIEW_SECTION,
            "android$PDP_RECENTLY_VIEWED",
        )

        // Set up more from brand
        repeat(2) { testSetupHelper.createProductForBrand(brandToken = brand.token) }
        testSetupHelper.createBrandProductCount(
            brandToken = brand.token,
            countType = CountType.PUBLISHED,
            identifier = null,
            categoryTreeType = null,
            categoryTreeUserGroup = null,
            totalCount = 2,
        )

        testSetupHelper.createMoreFromBrandDataForSwingRecommendationsProvider(brand.token, product.token, limit = 5)

        // Set up recently viewed
        val otherBrand = testSetupHelper.createBrand()
        val otherBrandProductTokens = List(5) {
            testSetupHelper.createProductForBrand(otherBrand.token).token
        }
        testSetupHelper.createRetailerProductsVisitData(
            retailerToken = usaRetailerUser.token,
            productTokens = otherBrandProductTokens,
            lastPerformedAt = clock.currentDateTime(),
        )
        streamingFeatureStoreServiceClient.setClickedProducts(
            otherBrandProductTokens.map { token ->
                StreamingClickedProduct(
                    product = ProductForStreamingClickedProduct(productToken = token.id),
                    timestamp = Timestamp(clock.currentTimeSeconds()),
                )
            },
        )

        val componentLoggingData = actionScopedRequestInformationProvider.asMobileClient {
            usaRetailerUser.getProductPageSDUIComponents(product.token).getComponents().map { it.loggingData!! }
        }
        assertThat(
            componentLoggingData.sortedBy { it.componentPosition!! }.map { it.componentName!! },
        ).containsExactlyElementsOf(expectedOrder)

        assertThat(componentLoggingData.single { it.componentName == PDP_REVIEW_SECTION }.requestId).isNotNull()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `standalone compare placeholder follows reviews on desktop web`() {
        val components = actionScopedRequestInformationProvider.asWebBrowser {
            usaRetailerUser.getProductPageSDUIComponents(
                productToken = product.token,
                gridSize = DESKTOP,
            ).getComponents()
        }
        val componentNames = components.mapNotNull { it.loggingData?.componentName }

        assertThat(componentNames).containsSequence(
            PDP_REVIEW_SECTION,
            PDP_STANDALONE_COMPARE_FLARE,
        )

        val comparePlaceholder = components.single {
            it.loggingData?.componentName == PDP_STANDALONE_COMPARE_FLARE
        }
        assertThat(comparePlaceholder.viewports).containsExactly(
            WebClientSize.DESKTOP,
            WebClientSize.XLARGE_DESKTOP,
        )
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `mini shop header is split into mobile and tablet components for web on PDP redesign`() {
        repeat(2) { testSetupHelper.createProductForBrand(brandToken = brand.token) }
        testSetupHelper.createBrandProductCount(
            brandToken = brand.token,
            countType = CountType.PUBLISHED,
            identifier = null,
            categoryTreeType = null,
            categoryTreeUserGroup = null,
            totalCount = 2,
        )
        testSetupHelper.createMoreFromBrandDataForSwingRecommendationsProvider(brand.token, product.token, limit = 5)

        val components = actionScopedRequestInformationProvider.asWebBrowser {
            usaRetailerUser.getProductPageSDUIComponents(product.token).getComponents()
        }
        val headerComponents = components.filter { it.headerComponent != null }

        assertThat(headerComponents).hasSize(2)

        val mobileHeader = headerComponents.single { it.viewports == listOf(WebClientSize.MOBILE) }
        assertThat(mobileHeader.headerComponent!!.avatarElement).isNull()
        assertThat(mobileHeader.headerComponent!!.avatar).isNull()
        assertThat(mobileHeader.headerComponent!!.title!!.style!!.type).isEqualTo(TextStyleType.PAGE_HEADER)
        assertThat(mobileHeader.headerComponent!!.buttonList).isEmpty()

        val tabletHeader = headerComponents.single {
            it.viewports == listOf(WebClientSize.TABLET, WebClientSize.DESKTOP, WebClientSize.XLARGE_DESKTOP)
        }
        // Tablet and above shows a Page Heading title instead of the brand info, and a 16px gap to the grid.
        assertThat(tabletHeader.headerComponent!!.avatarElement).isNull()
        assertThat(tabletHeader.headerComponent!!.avatar).isNull()
        assertThat(tabletHeader.headerComponent!!.subTitle!!.text).isEqualTo("Popular with stores that bought this item")
        assertThat(tabletHeader.headerComponent!!.title!!.text).startsWith("More from")
        assertThat(tabletHeader.headerComponent!!.title!!.style!!.type).isEqualTo(TextStyleType.PAGE_HEADER)
        assertThat(tabletHeader.headerComponent!!.buttonList).isNotEmpty()
        assertThat(tabletHeader.style!!.bottomSpacing).isEqualTo(Spacing.R)

        // The more-from-brand grid below the header has only its tablet-and-above top spacing zeroed so
        // the gap on tablet+ is the header's bottom spacing; mobile top spacing and bottom spacing remain.
        val moreFromBrandGrid = components.single {
            it.gridComponent != null && it.loggingData?.componentName?.endsWith(PDP_MORE_FROM_MAKER) == true
        }
        assertThat(moreFromBrandGrid.style!!.responsiveTopSpacing!!.tabletAndAbove).isEqualTo(Spacing.SPACING_NONE)
        assertThat(moreFromBrandGrid.style!!.responsiveTopSpacing!!.mobileAndAbove).isEqualTo(Spacing.R)
        assertThat(moreFromBrandGrid.style!!.responsiveBottomSpacing).isNotNull()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `mWeb header carries the message icon button when messaging is enabled matching the tablet header`() {
        messengerServiceClient.resetToEnableMessengerByDefault()

        repeat(2) { testSetupHelper.createProductForBrand(brandToken = brand.token) }
        testSetupHelper.createBrandProductCount(
            brandToken = brand.token,
            countType = CountType.PUBLISHED,
            identifier = null,
            categoryTreeType = null,
            categoryTreeUserGroup = null,
            totalCount = 2,
        )
        testSetupHelper.createMoreFromBrandDataForSwingRecommendationsProvider(brand.token, product.token, limit = 5)

        val components = actionScopedRequestInformationProvider.asWebBrowser {
            usaRetailerUser.getProductPageSDUIComponents(product.token).getComponents()
        }
        val headerComponents = components.filter { it.headerComponent != null }

        val mobileHeader = headerComponents.single { it.viewports == listOf(WebClientSize.MOBILE) }
        assertThat(mobileHeader.headerComponent!!.trailingIconButtonElement).isNotNull()
        assertThat(mobileHeader.headerComponent!!.trailingIconButtonElement!!.iconButtonUIElement!!.icon!!.type)
            .isEqualTo(FaireIcon.Type.CHAT_BUBBLE)

        val tabletHeader = headerComponents.single {
            it.viewports == listOf(WebClientSize.TABLET, WebClientSize.DESKTOP, WebClientSize.XLARGE_DESKTOP)
        }
        assertThat(tabletHeader.headerComponent!!.buttonList)
            .anyMatch { it.variant == ButtonElement.ButtonVariant.SECONDARY }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `more from brand products log correct realtime ranking scores in raw ranking candidate`() {
        settingsMutator.writeSingleValue(
            CoreSearchQueryUnderstandingAndRetrievalSetting.VISION_V2_1_IN_PDP_260330,
            false,
        )
        settingsMutator.writeSingleValue(
            CoreSearchQueryUnderstandingAndRetrievalSetting.VISION_V2_1_IN_FBT_260702,
            false,
        )

        // Set up more from brand
        repeat(2) { testSetupHelper.createProductForBrand(brandToken = brand.token) }
        testSetupHelper.createBrandProductCount(
            brandToken = brand.token,
            countType = CountType.PUBLISHED,
            identifier = null,
            categoryTreeType = null,
            categoryTreeUserGroup = null,
            totalCount = 2,
        )

        val expectedScores = testSetupHelper.createMoreFromBrandDataForSwingRecommendationsProvider(brand.token, product.token)

        usaRetailerUser.getProductPageSDUIComponents(product.token)

        rawRankingCandidatesRecorder.flush()
        val rawRankingCandidates = kinesisFirehoseClient.getRecordsOrThrow(RAW_RANKING_CANDIDATES_STREAM)
            .map { it as RawRankingCandidate }
        val recordedScores = rawRankingCandidates.filter { candidate ->
            candidate.source == RankingSource.MORE_FROM_BRAND.toString()
                && candidate.candidateIdentifierType == FeatureIdentifierUtil.TYPE_PRODUCT
        }.associate { candidate ->
            candidate.candidateIdentifier.toToken<PRODUCT>() to candidate.overallScore!!
        }
        assertThat(recordedScores).isNotNull()
        assertThat(recordedScores).isEqualTo(expectedScores)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `more from brand products log realtime ranking scores with vision V2_1 in raw ranking candidate`() {
        settingsMutator.writeSingleValue(
            CoreSearchQueryUnderstandingAndRetrievalSetting.VISION_V2_1_IN_PDP_260330,
            true,
        )

        repeat(2) { testSetupHelper.createProductForBrand(brandToken = brand.token) }
        testSetupHelper.createBrandProductCount(
            brandToken = brand.token,
            countType = CountType.PUBLISHED,
            identifier = null,
            categoryTreeType = null,
            categoryTreeUserGroup = null,
            totalCount = 2,
        )

        val expectedScores = testSetupHelper.createMoreFromBrandDataForSwingRecommendationsProvider(brand.token, product.token)

        usaRetailerUser.getProductPageSDUIComponents(product.token)

        rawRankingCandidatesRecorder.flush()
        val rawRankingCandidates = kinesisFirehoseClient.getRecordsOrThrow(RAW_RANKING_CANDIDATES_STREAM)
            .map { it as RawRankingCandidate }
        val moreFromBrandCandidates = rawRankingCandidates.filter { candidate ->
            candidate.source == RankingSource.MORE_FROM_BRAND.toString()
                && candidate.candidateIdentifierType == FeatureIdentifierUtil.TYPE_PRODUCT
        }
        val recordedScores = moreFromBrandCandidates.associate { candidate ->
            candidate.candidateIdentifier.toToken<PRODUCT>() to candidate.overallScore!!
        }

        assertThat(recordedScores.keys).containsExactlyInAnyOrderElementsOf(expectedScores.keys)
        assertThat(recordedScores.values).allSatisfy { score ->
            assertThat(score).isBetween(0.0, 1.0)
        }
        assertThat(moreFromBrandCandidates).allSatisfy { candidate ->
            assertThat(candidate.modelPredictions?.keys)
                .contains(VISION_V21_SCORER_NAME_IN_RAW_RANKING_LOGS)
        }
    }

    private fun assertMiniShopInitiallyVisibleProducts(components: List<Component>) {
        assertThat(components.flatMap { initiallyVisibleProductTokens(it) }).doesNotHaveDuplicates()
        assertThat(components).allSatisfy { component ->
            assertThat(initiallyVisibleProductTokens(component))
                .hasSizeGreaterThanOrEqualTo(MINI_SHOP_VISIBLE_ROW_SIZE)
        }
    }

    private fun initiallyVisibleProductTokens(component: Component): List<String> {
        val tokens = component.productTokens()
        return if (component.gridComponent != null) tokens else tokens.take(MINI_SHOP_VISIBLE_ROW_SIZE)
    }

    private data class BuyModeMiniShopSeed(
        val retailer: RetailerUserTester,
        val source: ProductEvent,
        val journeyProducts: List<ProductEvent>,
        val journeyCandidates: List<ProductEvent>,
        val collectionProducts: List<ProductEvent>,
        val gridProducts: List<ProductEvent>,
    )

    private data class BuyModeCysPage(
        val cysProducts: List<ProductEvent>,
        val components: List<Component>,
        val cys: Component,
        val miniShop: List<Component>,
        val grid: Component,
    )

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `hidden CYS assigns on view without reserving any mini shop products`() {
        val page = buyModeMiniShopWithCys(showCys = false)

        assertCysOwnsItsExperiment(page.cys)
        assertThat(page.cys.carouselComponent).isNull()
        assertThat(cysProductImpressions()).isEmpty()
        assertThat(page.miniShop).hasSize(3).allSatisfy {
            assertThat(it.productTokens()).hasSize(MINI_SHOP_VISIBLE_ROW_SIZE)
            assertThat(it.onView.mapNotNull { action -> action.assignSetting?.settingName })
                .contains(PDP_BUY_MODE_JOURNEY_AWARE_MINI_SHOP_261106.name)
        }
        assertThat(page.miniShop.flatMap { it.productTokens() })
            .hasSize(18).doesNotHaveDuplicates()
            .containsAll(page.cysProducts.map { it.token.id })
        assertThat(page.components.indexOf(page.cys)).isLessThan(page.components.indexOf(page.grid))
    }

    private fun buyModeMiniShopWithCys(
        sectionSize: Int = MINI_SHOP_VISIBLE_ROW_SIZE,
        showCys: Boolean = true,
    ): BuyModeCysPage {
        val seed = seedBuyModeMiniShop(sectionSize = sectionSize)
        val cysProducts = seed.journeyProducts.take(2) + seed.collectionProducts.take(2) + seed.gridProducts.take(2)
        settingsMutator.writeSingleValue(PDP_CONTINUE_YOUR_SEARCH_ENABLED, true)
        settingsMutator.writeSingleValue(PDP_CONTINUE_YOUR_SEARCH_BRAND_CAROUSEL_261027, showCys)
        searchServiceClient.overrideProductsByBrand(
            brand = brand.token,
            productTokens = listOf(seed.source.token) + cysProducts.map { it.token },
            retailer = seed.retailer.token,
        )
        searchServiceClient.overrideBrandProductsPostSlottingCandidateSetId(RETURNING_CANDIDATE_SET_ID)
        impressionTester.clear()
        settingAssignmentRecorder.reset()

        val components = actionScopedRequestInformationProvider.asMobileClient {
            seed.retailer.getProductPageSDUIComponents(
                productToken = seed.source.token,
                brandPageSearchContext = BrandPageSearchContext(query = MINI_SHOP_TAXONOMY),
            ).getComponents()
        }
        val miniShop = components.filter {
            it.loggingData?.componentName == MINI_BRAND_BESTSELLERS_CAROUSEL ||
                it.loggingData?.componentName == MINI_BRAND_COLLECTION ||
                it.loggingData?.componentName?.endsWith(PDP_MORE_FROM_MAKER) == true
        }
        return BuyModeCysPage(
            cysProducts = cysProducts,
            components = components,
            cys = components.single { it.loggingData?.componentName == PDP_CONTINUE_YOUR_SEARCH_BRAND_CAROUSEL },
            miniShop = miniShop,
            grid = miniShop.single { it.gridComponent != null },
        )
    }

    private fun assertCysOwnsItsExperiment(cys: Component) {
        assertThat(cys.onView.mapNotNull { it.assignSetting?.settingName })
            .contains(PDP_CONTINUE_YOUR_SEARCH_BRAND_CAROUSEL_261027.name)
            .doesNotContain(PDP_BUY_MODE_JOURNEY_AWARE_MINI_SHOP_261106.name)
        settingAssignmentRecorder.assertNoAssignments(PDP_CONTINUE_YOUR_SEARCH_BRAND_CAROUSEL_261027)
    }

    private fun cysProductImpressions(): List<ProductImpression> {
        return impressionTester.getProductImpressions().filter {
            it.path == "${ProductPageSduiCarousels.IMPRESSION_PATH}/$PDP_CONTINUE_YOUR_SEARCH_BRAND_CAROUSEL"
        }
    }

    private fun assertBuyModeAssignmentAtMiniShop(components: List<Component>, firstMiniShopComponent: Component) {
        val assignment = components.single {
            it.loggingData?.componentName == BuyModePdpAssignmentProducerRecommender.COMPONENT_NAME
        }
        val style = assignment.style!!
        assertThat(components).noneMatch { it.loggingData?.componentName?.endsWith(PDP_MORE_FROM_MAKER_HEADER) == true }
        with(assignment) {
            assertThat(onView).containsExactly(
                Action(assignSetting = AssignSettingAction(settingName = PDP_BUY_MODE_JOURNEY_AWARE_MINI_SHOP_261106.name)),
            )
            assertThat(spacerComponent!!.verticalSpacing).isEqualTo(Spacing.SPACING_NONE)
            assertThat(style.topSpacing).isEqualTo(Spacing.SPACING_NONE)
            assertThat(style.bottomSpacing).isEqualTo(Spacing.SPACING_NONE)
        }
        assertThat(components.indexOf(assignment)).isEqualTo(components.indexOf(firstMiniShopComponent) - 1)
        settingAssignmentRecorder.assertNoAssignments(PDP_BUY_MODE_JOURNEY_AWARE_MINI_SHOP_261106)
    }

    private fun seedBuyModeMiniShop(
        sectionSize: Int = MINI_SHOP_VISIBLE_ROW_SIZE,
        overlappingCandidateCount: Int = OVERLAPPING_CANDIDATE_COUNT,
    ): BuyModeMiniShopSeed {
        settingsMutator.writeSingleValue(PDP_BUY_MODE_JOURNEY_AWARE_MINI_SHOP_261106, true)
        clock.recede(31, TimeUnit.DAYS)
        val retailer = retailerUserTesterFactory.create()
        clock.advance(31, TimeUnit.DAYS)
        val source = testSetupHelper.createProductForBrand(brand.token, taxonomyType = MINI_SHOP_TAXONOMY)
        val bestsellers = List(sectionSize) {
            testSetupHelper.createProductForBrand(brand.token, taxonomyType = MINI_SHOP_TAXONOMY)
        }
        val collectionProducts = List(sectionSize) {
            testSetupHelper.createProductForBrand(brand.token, taxonomyType = MINI_SHOP_TAXONOMY)
        }
        val gridProducts = List(sectionSize) {
            testSetupHelper.createProductForBrand(brand.token, taxonomyType = MINI_SHOP_TAXONOMY)
        }
        val overlappingCollectionProducts = collectionProducts.take(overlappingCandidateCount)
        val overlappingBestsellers = bestsellers.take(overlappingCandidateCount)
        val journeyCandidates = overlappingCollectionProducts + bestsellers
        searchServiceClient.overrideBestSellerProductsByBrand(brand.token, journeyCandidates.map { it.token })
        val collection = testSetupHelper.createProductBasedCollection(
            brandToken = brand.token,
            state = ProductBasedCollectionState.PUBLISHED,
            items = (collectionProducts + source).map {
                ProductBasedCollectionEvent.ItemV2(
                    token = Token.generate<PRODUCT_BASED_COLLECTION_ITEM>().id,
                    productToken = it.token.id,
                    ordering = null,
                )
            },
        )
        testSetupHelper.createProductBasedCollectionLocalizedData(
            parentToken = collection.token,
            brandToken = brand.token,
            localeKey = LocaleKey.ENGLISH,
            name = "Test collection",
        )
        serviceEventFixture.createShopPreferences(brandToken = brand.token, hidePreorderableProducts = false)
        val swingCandidates = overlappingCollectionProducts + overlappingBestsellers + gridProducts
        dataProviderTester.loadFromFileLines<SwingSameBrandRecommendationsProvider>(
            fileLines = swingCandidates.mapIndexed { index, candidate ->
                "${source.token}\t${candidate.token}\t${1.0 - index * 0.01}"
            },
        )

        return BuyModeMiniShopSeed(
            retailer = retailer,
            source = source,
            journeyProducts = bestsellers,
            journeyCandidates = journeyCandidates,
            collectionProducts = collectionProducts,
            gridProducts = gridProducts,
        )
    }
}

private fun Tile.displayedBadgeTypes(): List<String> {
    return renderableProductTile?.badges?.badges?.mapNotNull { it.analyticsString }
        ?: (productTile?.product?.badgeList ?: productWithBrandInfoTile?.product?.badgeList)
            ?.badges.orEmpty().asSequence().filter { it.displayToUser == true }.mapNotNull { it.type?.name }.toList()
}
