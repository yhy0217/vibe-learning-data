package com.faire.layout.orders

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.conductor.InternalConductorClient
import com.faire.core.env.Env
import com.faire.core.env.FakeEnv
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.core.session.useragent.UserAgent
import com.faire.core.time.Clock
import com.faire.internal_service.GetConductorComponentsBySurfaceRequest
import com.faire.internal_service.GetConductorComponentsBySurfaceResponse
import com.faire.internal_service.GetRecentBrandOrderShipmentUpdatesRequest
import com.faire.internal_service.GetRecentShipmentUpdatesRequest
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.OnClickEventNames
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.fillComponentIdentifiers
import com.faire.layout.server_driven_ui_converters.utils.SDUIMessagingBannerFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIOrdersPageBannerCarouselFactory
import com.faire.layout_compiler.TileBatch
import com.faire.localization.StringTranslator
import com.faire.orders.InternalRecentShipmentUpdatesClient
import com.faire.proto.conductor.FeatureName
import com.faire.proto.data.Action
import com.faire.proto.data.BrandOrderStateInfoV3.BrandOrderClientState
import com.faire.proto.data.ConductorComponent
import com.faire.proto.data.ConductorComponentType
import com.faire.proto.data.ConductorSurface
import com.faire.proto.data.Image
import com.faire.proto.data.MessagingBannerComponent
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.OrdersPageBannerCarouselComponent.OrderReviewItem
import com.faire.proto.data.OrdersPageBannerCarouselComponent.OrderTrackingItem
import com.faire.proto.data.OrdersPageBannerCarouselComponent.OrdersPageBanner
import com.faire.proto.data.OrdersPageBannerCarouselComponent.OrdersPageBannerCarouselItem
import com.faire.proto.data.RecentBrandOrderShipmentUpdatesResponse
import com.faire.proto.data.RecentBrandOrderShipmentUpdatesResponse.BrandOrderShipmentUpdate
import com.faire.proto.data.RecentShipmentUpdatesResponse
import com.faire.proto.data.RecentShipmentUpdatesResponse.BrandOrderUpdate
import com.faire.proto.data.RecentShipmentUpdatesResponse.FulfillmentOrderUpdate
import com.faire.proto.data.RecentShipmentUpdatesResponse.RecentShipmentUpdate
import com.faire.proto.settings.ThreeVariantXP
import com.faire.settings.CoreOrdersAndReviewsSetting.ORDER_TRACKING_DASHBOARD_FULFILLMENT_ORDER_CARDS_261029
import com.faire.settings.CoreOrdersAndReviewsSetting.ORDER_TRACKING_DASHBOARD_XP_260827
import com.faire.settings.FulfilledByFaireSetting.FAIRE_SOURCE_BATCHED_ORDER_VIEW_ENABLED_270526
import com.faire.settings.Settings
import com.faire.test.LogLevel
import com.faire.testing.datadog_product_area_test_tagger.junit4.ProductAreaTestSpanTagRule
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test

private const val COMPACT_SHOPIFY_TITLE_KEY =
    "pos_banners.order_page.carousel.onboarding_cta.connect_shopify.title"
private const val COMPACT_SQUARE_TITLE_KEY =
    "pos_banners.order_page.carousel.onboarding_cta.connect_square.title"
private const val COMPACT_LIGHTSPEED_TITLE_KEY =
    "pos_banners.order_page.carousel.onboarding_cta.connect_lightspeed.title"
private const val COMPACT_CLOVER_TITLE_KEY =
    "pos_banners.order_page.carousel.onboarding_cta.connect_clover.title"
private const val COMPACT_GENERIC_TITLE_KEY =
    "pos_banners.order_page.carousel.onboarding_cta.connect.title"
private const val BANNER_ONLY_GENERIC_TITLE_KEY =
    "pos_banners.order_page.promo_message.save_time"

private const val LOCALIZED_COMPACT_GENERIC_TITLE = "Add your orders to your POS"
private const val LOCALIZED_BANNER_ONLY_GENERIC_TITLE =
    "Save time on your next order by linking your POS."

private const val INLINE_IMAGE_URL = "https://cdn.faire.com/fastly/teams-banner.png"
private const val FULL_HEIGHT_IMAGE_URL = "https://cdn.faire.com/fastly/app-download.png"
private const val EXCLUSIVE_MESSAGING_BANNER_CAMPAIGN_NAME =
    "orders_page_opening_soon_idv_orders_on_hold_banner_carousel"

private val IOS_SAFARI_USER_AGENT = UserAgent.from(
    "Mozilla/5.0 (iPhone; CPU iPhone OS 16_0 like Mac OS X) AppleWebKit/605.1.15 " +
        "(KHTML, like Gecko) Version/16.0 Mobile/15E148 Safari/604.1",
)

@TagProductArea(ProductArea.RETAILER_ORDER_MANAGEMENT)
internal class OrdersPageBannerCarouselProducerRecommenderTest {
    @get:Rule
    val tagRule: ProductAreaTestSpanTagRule = ProductAreaTestSpanTagRule()

    private val internalConductorClient = mockk<InternalConductorClient>()
    private val recentShipmentUpdatesClient = mockk<InternalRecentShipmentUpdatesClient>()
    private val shipmentItemMapper = mockk<OrdersPageCarouselShipmentItemMapper>()
    private val requestInformation = mockk<RequestInformation>()
    private val requestInformationProvider = mockk<ActionScopedOptional<RequestInformation>> {
        every { getIfInScope() } returns requestInformation
    }
    private val stringTranslator = mockk<StringTranslator>()
    private val settings = mockk<Settings>()

    private val recommender = OrdersPageBannerCarouselProducerRecommender(
        internalConductorClient = internalConductorClient,
        recentShipmentUpdatesClient = recentShipmentUpdatesClient,
        shipmentItemMapper = shipmentItemMapper,
        actionScopedRequestInformation = requestInformationProvider,
        stringTranslator = stringTranslator,
        settings = settings,
    )

    private val retailerToken = Token.generate<RETAILER>()
    private val userToken = Token.generate<USER>()
    private var lastConductorRequest: GetConductorComponentsBySurfaceRequest? = null
    private var assignmentCallCount = 0
    private var previousLogLevel = Logger.filterLogLevel

    @Before
    fun setUp() {
        Logger.setInstances(
            env = FakeEnv(Env.TEST),
            clock = Clock(),
            gson = null,
            externalLoggerFactories = setOf(TestWarningAppender.getFactory()),
            logMetadataEnhancer = null,
        )
        previousLogLevel = Logger.filterLogLevel
        Logger.filterLogLevel = LogLevel.ERROR
        TestWarningAppender.reset()
        lastConductorRequest = null
        assignmentCallCount = 0
        every {
            settings.getAndRecordAssignment(any<RetailerSessionData>(), ORDER_TRACKING_DASHBOARD_XP_260827)
        } throws AssertionError("recorded an assignment")
        every {
            settings.get(any<RetailerSessionData>(), ORDER_TRACKING_DASHBOARD_XP_260827)
        } throws AssertionError("unexpected settings.get")
        every {
            internalConductorClient.getComponentsBySurface(any())
        } throws AssertionError("unexpected conductor fetch")
        stubFaireSourceGating(batchedOrderView = true, fulfillmentOrderCards = false)
    }

    @After
    fun tearDown() {
        Logger.filterLogLevel = previousLogLevel
        TestWarningAppender.reset()
    }

    @Test
    fun `produces returns null when both banner and shipment updates are absent`() {
        stubNonAssigningExperiment(ThreeVariantXP.Bucket.VARIANT_2)
        stubDesktopRequest()
        stubConductorBanners()
        stubShipmentUpdates()
        every { shipmentItemMapper.map(listOf()) } returns listOf()

        assertThat(recommender.produces(compilerContext())).isNull()
        assertThat(assignmentCallCount).isEqualTo(0)
    }

    @Test
    fun `produces returns banner-only carousel when shipment updates are empty`() {
        stubNonAssigningExperiment(ThreeVariantXP.Bucket.VARIANT_2)
        stubDesktopRequest()
        val banner = sampleBanner()
        stubConductorBanners(banner)
        stubShipmentUpdates()
        every { shipmentItemMapper.map(listOf()) } returns listOf()

        val result = (recommender.produces(compilerContext()) as OrdersPageBannerCarouselUpdatedData)

        assertThat(result.onClickEventName).isEqualTo(OnClickEventNames.ORDERS_PAGE_BANNER_CAROUSEL)
        assertThat(result.items).containsExactly(OrdersPageBannerCarouselItem(banner = banner))
        assertThat(capturedConductorRequest()).isEqualTo(
            GetConductorComponentsBySurfaceRequest(
                retailerToken = retailerToken.id,
                userToken = userToken.id,
                surface = ConductorSurface.RETAILER_ORDERS_PAGE_BANNER_CAROUSEL,
                limit = 1,
            ),
        )
    }

    @Test
    fun `produces returns updates-only carousel preserving mapper order and analytics`() {
        stubAssigningExperiment(ThreeVariantXP.Bucket.VARIANT_2)
        stubDesktopRequest()
        val shipmentUpdates = listOf(
            BrandOrderShipmentUpdate(brandOrderToken = "bo_1"),
            BrandOrderShipmentUpdate(brandOrderToken = "bo_2"),
        )
        val mappedItems = listOf(
            sampleMappedTrackingItem("bo_1", BrandOrderClientState.SHIPPED),
            sampleMappedReviewItem("bo_2", BrandOrderClientState.DELIVERED),
        )
        stubConductorBanners()
        stubShipmentUpdates(shipmentUpdates)
        every { shipmentItemMapper.map(shipmentUpdates) } returns mappedItems

        val result = (recommender.produces(compilerContext()) as OrdersPageBannerCarouselUpdatedData)

        assertThat(assignmentCallCount).isEqualTo(1)
        assertThat(result.onClickEventName).isEqualTo(OnClickEventNames.ORDERS_PAGE_BANNER_CAROUSEL)
        assertThat(result.items.map { it.orderTracking?.brandOrderToken ?: it.orderReview?.brandOrderToken })
            .containsExactly("bo_1", "bo_2")
        assertThat(result.items).hasSize(2)
        assertThat(result.items[0].orderTracking!!.onView).isNotEmpty()
        assertThat(result.items[1].orderReview!!.onView).isNotEmpty()
    }

    @Test
    fun `produces still returns mapped shipment items when conductor fetch throws`() {
        stubAssigningExperiment(ThreeVariantXP.Bucket.VARIANT_2)
        stubDesktopRequest()
        val shipmentUpdates = listOf(BrandOrderShipmentUpdate(brandOrderToken = "bo_1"))
        val mappedItems = listOf(sampleMappedTrackingItem("bo_1", BrandOrderClientState.SHIPPED))
        every {
            internalConductorClient.getComponentsBySurface(any())
        } throws RuntimeException("conductor unavailable")
        stubShipmentUpdates(shipmentUpdates)
        every { shipmentItemMapper.map(shipmentUpdates) } returns mappedItems

        val result = (recommender.produces(compilerContext()) as OrdersPageBannerCarouselUpdatedData)

        assertThat(result.onClickEventName).isEqualTo(OnClickEventNames.ORDERS_PAGE_BANNER_CAROUSEL)
        assertThat(result.items.single().orderTracking!!.brandOrderToken).isEqualTo("bo_1")
        assertThat(result.items.single().orderTracking!!.onView).isNotEmpty()
    }

    @Test
    fun `produces returns banner-only carousel when shipment updates fetch throws`() {
        stubNonAssigningExperiment(ThreeVariantXP.Bucket.VARIANT_2)
        Logger.filterLogLevel = LogLevel.WARN
        stubDesktopRequest()
        val banner = sampleBanner()
        stubConductorBanners(banner)
        stubShipmentUpdatesThrows()
        every { shipmentItemMapper.map(listOf()) } returns listOf()

        val result = (recommender.produces(compilerContext()) as OrdersPageBannerCarouselUpdatedData)

        assertThat(result.onClickEventName).isEqualTo(OnClickEventNames.ORDERS_PAGE_BANNER_CAROUSEL)
        assertThat(result.items).containsExactly(OrdersPageBannerCarouselItem(banner = banner))

        with(TestWarningAppender.takeEntries().single()) {
            assertThat(message)
                .isEqualTo("Failed to fetch optional orders page shipment updates; failing open without shipment items")
            assertThat(metadata[LogMetadataKeys.SLOW_LOG_KEY])
                .isEqualTo("orders-page-banner-carousel-shipment-updates-fetch-failure")
            assertThat(metadata[CustomLogDetails.key("retailerToken")]).isEqualTo(retailerToken.id)
        }
    }

    @Test
    fun `produces returns null when shipment updates fetch throws and banner is absent`() {
        stubNonAssigningExperiment(ThreeVariantXP.Bucket.VARIANT_2)
        stubConductorBanners()
        stubShipmentUpdatesThrows()
        every { shipmentItemMapper.map(listOf()) } returns listOf()

        assertThat(recommender.produces(compilerContext())).isNull()
    }

    @Test
    fun `produces returns null when both conductor and shipment updates fetch throw`() {
        stubNonAssigningExperiment(ThreeVariantXP.Bucket.VARIANT_2)
        every {
            internalConductorClient.getComponentsBySurface(any())
        } throws RuntimeException("conductor unavailable")
        stubShipmentUpdatesThrows()
        every { shipmentItemMapper.map(listOf()) } returns listOf()

        assertThat(recommender.produces(compilerContext())).isNull()
    }

    @Test
    fun `produces places optional banner first then mapped shipment updates with shifted positions for variant 2`() {
        stubAssigningExperiment(ThreeVariantXP.Bucket.VARIANT_2)
        stubDesktopRequest()
        val banner = sampleBanner()
        val shipmentUpdates = listOf(BrandOrderShipmentUpdate(brandOrderToken = "bo_1"))
        val mappedItems = listOf(sampleMappedTrackingItem("bo_1", BrandOrderClientState.SHIPPED))
        stubConductorBanners(banner)
        stubShipmentUpdates(shipmentUpdates)
        every { shipmentItemMapper.map(shipmentUpdates) } returns mappedItems

        val result = (recommender.produces(compilerContext()) as OrdersPageBannerCarouselUpdatedData)

        assertThat(result.items).hasSize(2)
        assertThat(result.items[0].banner).isEqualTo(banner)
        assertThat(result.items[1].orderTracking!!.brandOrderToken).isEqualTo("bo_1")
        assertThat(result.items[1].orderTracking!!.onView.single().logEvent!!.parameters[1]).isEqualTo("1")
        assertThat(result.items[0].banner!!.inlineImage!!.onView.mapNotNull { it.logEvent?.eventName })
            .doesNotContain(OrdersPageCarouselAnalytics.ITEM_IMPRESSION_EVENT)
    }

    @Test
    fun `produces places mapped shipment updates first then optional banner with zero-based positions for variant 3`() {
        stubAssigningExperiment(ThreeVariantXP.Bucket.VARIANT_3)
        stubDesktopRequest()
        val banner = sampleBanner()
        val shipmentUpdates = listOf(BrandOrderShipmentUpdate(brandOrderToken = "bo_1"))
        val mappedItems = listOf(sampleMappedTrackingItem("bo_1", BrandOrderClientState.SHIPPED))
        stubConductorBanners(banner)
        stubShipmentUpdates(shipmentUpdates)
        every { shipmentItemMapper.map(shipmentUpdates) } returns mappedItems

        val result = (recommender.produces(compilerContext()) as OrdersPageBannerCarouselUpdatedData)

        assertThat(result.items).hasSize(2)
        assertThat(result.items[0].orderTracking!!.brandOrderToken).isEqualTo("bo_1")
        assertThat(result.items[0].orderTracking!!.onView.single().logEvent!!.parameters[1]).isEqualTo("0")
        assertThat(result.items[1].banner).isEqualTo(banner)
        assertThat(result.items[1].banner!!.inlineImage!!.onView.mapNotNull { it.logEvent?.eventName })
            .doesNotContain(OrdersPageCarouselAnalytics.ITEM_IMPRESSION_EVENT)
    }

    @Test
    fun `produces returns null for bucket unknown when exclusive banner is absent`() {
        stubAssigningExperiment(ThreeVariantXP.Bucket.BUCKET_UNKNOWN)
        stubDesktopRequest()
        stubConductorBanners()
        val shipmentUpdates = listOf(BrandOrderShipmentUpdate(brandOrderToken = "bo_1"))
        val mappedItems = listOf(sampleMappedTrackingItem("bo_1", BrandOrderClientState.SHIPPED))
        stubShipmentUpdates(shipmentUpdates)
        every { shipmentItemMapper.map(shipmentUpdates) } returns mappedItems

        assertThat(recommender.produces(compilerContext())).isNull()
        assertThat(assignmentCallCount).isEqualTo(1)
        assertThat(lastConductorRequest).isNotNull()
    }

    @Test
    fun `produces uses at most one conductor banner even when multiple are returned`() {
        stubNonAssigningExperiment(ThreeVariantXP.Bucket.VARIANT_2)
        stubDesktopRequest()
        val firstBanner = sampleBanner(title = "First")
        val secondBanner = sampleBanner(title = "Second")
        stubConductorBanners(firstBanner, secondBanner)
        stubShipmentUpdates()
        every { shipmentItemMapper.map(listOf()) } returns listOf()

        val result = (recommender.produces(compilerContext()) as OrdersPageBannerCarouselUpdatedData)

        assertThat(result.items).containsExactly(OrdersPageBannerCarouselItem(banner = firstBanner))
        assertThat(capturedConductorRequest()?.limit).isEqualTo(1)
    }

    @Test
    fun `banner-only control returns null without assigning`() {
        stubDesktopRequest()
        stubNonAssigningExperiment(ThreeVariantXP.Bucket.CONTROL)
        stubConductorBanners()
        stubShipmentUpdates()
        every { shipmentItemMapper.map(listOf()) } returns listOf()

        assertThat(recommender.produces(compilerContext())).isNull()
        assertThat(assignmentCallCount).isEqualTo(0)
        assertThat(lastConductorRequest).isNotNull()
    }

    @Test
    fun `discarded raw updates do not assign`() {
        stubDesktopRequest()
        stubNonAssigningExperiment(ThreeVariantXP.Bucket.VARIANT_2)
        val shipmentUpdates = listOf(BrandOrderShipmentUpdate(brandOrderToken = "bo_discarded"))
        stubConductorBanners()
        stubShipmentUpdates(shipmentUpdates)
        every { shipmentItemMapper.map(shipmentUpdates) } returns listOf()

        assertThat(recommender.produces(compilerContext())).isNull()
        assertThat(assignmentCallCount).isEqualTo(0)
    }

    @Test
    fun `eligible control assigns once and returns no treatment carousel`() {
        stubDesktopRequest()
        stubConductorBanners()
        val shipmentUpdates = listOf(BrandOrderShipmentUpdate(brandOrderToken = "bo_1"))
        val mappedItems = listOf(sampleMappedTrackingItem("bo_1", BrandOrderClientState.SHIPPED))
        stubShipmentUpdates(shipmentUpdates)
        every { shipmentItemMapper.map(shipmentUpdates) } returns mappedItems
        stubAssigningExperiment(ThreeVariantXP.Bucket.CONTROL)

        assertThat(recommender.produces(compilerContext())).isNull()
        assertThat(assignmentCallCount).isEqualTo(1)
        assertThat(lastConductorRequest).isNotNull()
    }

    @Test
    fun `delivered review card alone is eligible for treatment`() {
        stubDesktopRequest()
        val shipmentUpdates = listOf(BrandOrderShipmentUpdate(brandOrderToken = "bo_2"))
        val mappedItems = listOf(sampleMappedReviewItem("bo_2", BrandOrderClientState.DELIVERED))
        stubConductorBanners()
        stubShipmentUpdates(shipmentUpdates)
        every { shipmentItemMapper.map(shipmentUpdates) } returns mappedItems
        stubAssigningExperiment(ThreeVariantXP.Bucket.VARIANT_2)

        val result = (recommender.produces(compilerContext()) as OrdersPageBannerCarouselUpdatedData)

        assertThat(assignmentCallCount).isEqualTo(1)
        assertThat(result.items.single().orderReview!!.brandOrderToken).isEqualTo("bo_2")
        assertThat(result.items.single().orderReview!!.onView).isNotEmpty()
    }

    @Test
    fun `Conductor banner never triggers assignment`() {
        stubDesktopRequest()
        stubNonAssigningExperiment(ThreeVariantXP.Bucket.VARIANT_2)
        stubConductorBanners(sampleBanner())
        stubShipmentUpdates()
        every { shipmentItemMapper.map(listOf()) } returns listOf()

        assertThat(recommender.produces(compilerContext())).isNotNull()
        assertThat(assignmentCallCount).isEqualTo(0)
    }

    @Test
    fun `produces returns null without downstream work when user token is missing`() {
        val contextRetailerToken = retailerToken
        val session = mockk<SessionData>(relaxed = true)
        every { session.retailerToken } returns contextRetailerToken
        every { session.userToken } returns null
        val context = object : UnimplementedLayoutCompilerContext() {
            override val sessionData: SessionData = session
            override val retailerTokenOptional: Token<RETAILER>? = contextRetailerToken
        }

        assertThat(recommender.produces(context)).isNull()
        assertThat(assignmentCallCount).isEqualTo(0)
    }

    @Test
    fun `produces returns null when retailer session is missing`() {
        val contextRetailerToken = retailerToken
        val session = mockk<SessionData>(relaxed = true)
        every { session.retailerToken } returns null
        val context = object : UnimplementedLayoutCompilerContext() {
            override val sessionData: SessionData = session
            override val retailerTokenOptional: Token<RETAILER>? = contextRetailerToken
        }

        assertThat(recommender.produces(context)).isNull()
    }

    @Test
    fun `mobile banner-only preserves non-app-download images`() {
        stubNonAssigningExperiment(ThreeVariantXP.Bucket.VARIANT_2)
        stubMobileAppRequest()
        val inlineBanner = sampleBanner(
            title = "Send updates to your team",
            images = listOf(Image(url = INLINE_IMAGE_URL)),
        )
        stubConductorBanners(inlineBanner, featureName = FeatureName.TEAMS_ADOPTION)
        stubShipmentUpdates()
        every { shipmentItemMapper.map(listOf()) } returns listOf()

        val inlineResult = (recommender.produces(compilerContext()) as OrdersPageBannerCarouselUpdatedData)
        assertThat(inlineResult.items.single().banner!!.inlineImage!!.images.single().url)
            .isEqualTo(INLINE_IMAGE_URL)
    }

    @Test
    fun `desktop app-download banner-only keeps QR image`() {
        stubNonAssigningExperiment(ThreeVariantXP.Bucket.VARIANT_2)
        stubDesktopRequest()
        stubConductorBanners(sampleAppDownloadBanner(), featureName = FeatureName.APP_DOWNLOAD)
        stubShipmentUpdates()
        every { shipmentItemMapper.map(listOf()) } returns listOf()

        val result = (recommender.produces(compilerContext()) as OrdersPageBannerCarouselUpdatedData)
        assertThat(result.items.single().banner!!.fullHeightImage!!.image!!.url)
            .isEqualTo(FULL_HEIGHT_IMAGE_URL)
    }

    @Test
    fun `mobile web app-download banner-only suppresses QR image`() {
        stubNonAssigningExperiment(ThreeVariantXP.Bucket.VARIANT_2)
        stubMobileWebRequest(IOS_SAFARI_USER_AGENT)
        stubConductorBanners(sampleAppDownloadBanner(), featureName = FeatureName.APP_DOWNLOAD)
        stubShipmentUpdates()
        every { shipmentItemMapper.map(listOf()) } returns listOf()

        val result = (recommender.produces(compilerContext()) as OrdersPageBannerCarouselUpdatedData)
        with(result.items.single().banner!!.fullHeightImage!!) {
            assertThat(title).isEqualTo("Track on the go with the app")
            assertThat(buttonLabel).isEqualTo("Download app")
            assertThat(image).isNull()
        }
    }

    @Test
    fun `mobile mixed with tracking suppresses banner images and preserves actions`() {
        stubAssigningExperiment(ThreeVariantXP.Bucket.VARIANT_2)
        stubMobileAppRequest()
        val onClick = listOf(Action(navigate = NavigateAction(link = "https://faire.com/teams")))
        val onView = listOf(Action(navigate = NavigateAction(link = "https://faire.com/impression")))
        val banner = OrdersPageBanner(
            inlineImage = OrdersPageBanner.InlineImageBanner(
                title = "Send updates to your team",
                buttonLabel = "Invite teammate",
                images = listOf(Image(url = INLINE_IMAGE_URL)),
                onClick = onClick,
                onView = onView,
            ),
        )
        val shipmentUpdates = listOf(BrandOrderShipmentUpdate(brandOrderToken = "bo_1"))
        val mappedItems = listOf(sampleMappedTrackingItem("bo_1", BrandOrderClientState.SHIPPED))
        stubConductorBanners(banner, featureName = FeatureName.TEAMS_ADOPTION)
        stubShipmentUpdates(shipmentUpdates)
        every { shipmentItemMapper.map(shipmentUpdates) } returns mappedItems

        val result = (recommender.produces(compilerContext()) as OrdersPageBannerCarouselUpdatedData)

        with(result.items.first().banner!!.inlineImage!!) {
            assertThat(title).isEqualTo("Send updates to your team")
            assertThat(buttonLabel).isEqualTo("Invite teammate")
            assertThat(images).isEmpty()
            assertThat(this.onClick).isEqualTo(onClick)
            assertThat(this.onView).isEqualTo(onView)
        }
        assertThat(result.items.drop(1).map { it.orderTracking?.brandOrderToken ?: it.orderReview?.brandOrderToken })
            .containsExactlyElementsOf(
                mappedItems.map { it.item.orderTracking?.brandOrderToken ?: it.item.orderReview?.brandOrderToken },
            )
    }

    @Test
    fun `mobile mixed with review suppresses banner images`() {
        stubAssigningExperiment(ThreeVariantXP.Bucket.VARIANT_2)
        stubMobileAppRequest()
        val banner = sampleBanner(
            title = "Send updates to your team",
            images = listOf(Image(url = INLINE_IMAGE_URL)),
        )
        val shipmentUpdates = listOf(BrandOrderShipmentUpdate(brandOrderToken = "bo_2"))
        val mappedItems = listOf(sampleMappedReviewItem("bo_2", BrandOrderClientState.DELIVERED))
        stubConductorBanners(banner, featureName = FeatureName.TEAMS_ADOPTION)
        stubShipmentUpdates(shipmentUpdates)
        every { shipmentItemMapper.map(shipmentUpdates) } returns mappedItems

        val result = (recommender.produces(compilerContext()) as OrdersPageBannerCarouselUpdatedData)

        assertThat(result.items.first().banner!!.inlineImage!!.images).isEmpty()
        assertThat(result.items.drop(1).map { it.orderTracking?.brandOrderToken ?: it.orderReview?.brandOrderToken })
            .containsExactlyElementsOf(
                mappedItems.map { it.item.orderTracking?.brandOrderToken ?: it.item.orderReview?.brandOrderToken },
            )
    }

    @Test
    fun `desktop mixed keeps banner images`() {
        stubAssigningExperiment(ThreeVariantXP.Bucket.VARIANT_2)
        stubDesktopRequest()
        val banner = sampleBanner(
            title = "Send updates to your team",
            images = listOf(Image(url = INLINE_IMAGE_URL)),
        )
        val shipmentUpdates = listOf(BrandOrderShipmentUpdate(brandOrderToken = "bo_1"))
        val mappedItems = listOf(sampleMappedTrackingItem("bo_1", BrandOrderClientState.SHIPPED))
        stubConductorBanners(banner, featureName = FeatureName.TEAMS_ADOPTION)
        stubShipmentUpdates(shipmentUpdates)
        every { shipmentItemMapper.map(shipmentUpdates) } returns mappedItems

        val result = (recommender.produces(compilerContext()) as OrdersPageBannerCarouselUpdatedData)

        assertThat(result.items.first().banner!!.inlineImage!!.images.single().url)
            .isEqualTo(INLINE_IMAGE_URL)
    }

    @Test
    fun `mobile web user agent mixed suppresses banner images`() {
        stubAssigningExperiment(ThreeVariantXP.Bucket.VARIANT_2)
        stubMobileWebRequest(IOS_SAFARI_USER_AGENT)
        val banner = sampleBanner(
            title = "Send updates to your team",
            images = listOf(Image(url = INLINE_IMAGE_URL)),
        )
        val shipmentUpdates = listOf(BrandOrderShipmentUpdate(brandOrderToken = "bo_1"))
        val mappedItems = listOf(sampleMappedTrackingItem("bo_1", BrandOrderClientState.SHIPPED))
        stubConductorBanners(banner, featureName = FeatureName.TEAMS_ADOPTION)
        stubShipmentUpdates(shipmentUpdates)
        every { shipmentItemMapper.map(shipmentUpdates) } returns mappedItems

        val result = (recommender.produces(compilerContext()) as OrdersPageBannerCarouselUpdatedData)

        assertThat(result.items.first().banner!!.inlineImage!!.images).isEmpty()
    }

    @Test
    fun `desktop POS banner-only uses long title and mixed stays compact`() {
        stubNonAssigningExperiment(ThreeVariantXP.Bucket.VARIANT_2)
        stubDesktopRequest()
        stubPosTitleKeys()
        val posBanner = sampleBanner(
            title = LOCALIZED_COMPACT_GENERIC_TITLE,
            images = listOf(Image(url = INLINE_IMAGE_URL)),
        )
        stubConductorBanners(posBanner, featureName = FeatureName.POS_INTEGRATION)
        stubShipmentUpdates()
        every { shipmentItemMapper.map(listOf()) } returns listOf()

        val bannerOnly = (recommender.produces(compilerContext()) as OrdersPageBannerCarouselUpdatedData)
        assertThat(bannerOnly.items.single().banner!!.inlineImage!!.title)
            .isEqualTo(LOCALIZED_BANNER_ONLY_GENERIC_TITLE)
        assertThat(bannerOnly.items.single().banner!!.inlineImage!!.images.single().url)
            .isEqualTo(INLINE_IMAGE_URL)
        assertThat(assignmentCallCount).isEqualTo(0)

        val shipmentUpdates = listOf(BrandOrderShipmentUpdate(brandOrderToken = "bo_1"))
        val mappedItems = listOf(sampleMappedTrackingItem("bo_1", BrandOrderClientState.SHIPPED))
        stubAssigningExperiment(ThreeVariantXP.Bucket.VARIANT_2)
        stubConductorBanners(posBanner, featureName = FeatureName.POS_INTEGRATION)
        stubShipmentUpdates(shipmentUpdates)
        every { shipmentItemMapper.map(shipmentUpdates) } returns mappedItems

        val mixed = (recommender.produces(compilerContext()) as OrdersPageBannerCarouselUpdatedData)
        assertThat(mixed.items.first().banner!!.inlineImage!!.title)
            .isEqualTo(LOCALIZED_COMPACT_GENERIC_TITLE)
        assertThat(mixed.items.first().banner!!.inlineImage!!.images.single().url)
            .isEqualTo(INLINE_IMAGE_URL)
    }

    @Test
    fun `POS banner-only fails open when compact title is unknown`() {
        stubNonAssigningExperiment(ThreeVariantXP.Bucket.VARIANT_2)
        stubDesktopRequest()
        stubPosTitleKeys()
        val posBanner = sampleBanner(
            title = "Unrecognized POS campaign title",
            images = listOf(Image(url = INLINE_IMAGE_URL)),
        )
        stubConductorBanners(posBanner, featureName = FeatureName.POS_INTEGRATION)
        stubShipmentUpdates()
        every { shipmentItemMapper.map(listOf()) } returns listOf()

        val result = (recommender.produces(compilerContext()) as OrdersPageBannerCarouselUpdatedData)

        assertThat(result.items.single().banner!!.inlineImage!!.title)
            .isEqualTo("Unrecognized POS campaign title")
    }

    @Test
    fun `native mobile and mobile-web POS banner-only keep compact title and images`() {
        stubNonAssigningExperiment(ThreeVariantXP.Bucket.VARIANT_2)
        stubPosTitleKeys()
        val posBanner = sampleBanner(
            title = LOCALIZED_COMPACT_GENERIC_TITLE,
            images = listOf(Image(url = INLINE_IMAGE_URL)),
        )
        stubConductorBanners(posBanner, featureName = FeatureName.POS_INTEGRATION)
        stubShipmentUpdates()
        every { shipmentItemMapper.map(listOf()) } returns listOf()

        stubMobileAppRequest()
        with((recommender.produces(compilerContext()) as OrdersPageBannerCarouselUpdatedData).items.single().banner!!.inlineImage!!) {
            assertThat(title).isEqualTo(LOCALIZED_COMPACT_GENERIC_TITLE)
            assertThat(images.single().url).isEqualTo(INLINE_IMAGE_URL)
        }

        stubMobileWebRequest(IOS_SAFARI_USER_AGENT)
        stubConductorBanners(posBanner, featureName = FeatureName.POS_INTEGRATION)
        with((recommender.produces(compilerContext()) as OrdersPageBannerCarouselUpdatedData).items.single().banner!!.inlineImage!!) {
            assertThat(title).isEqualTo(LOCALIZED_COMPACT_GENERIC_TITLE)
            assertThat(images.single().url).isEqualTo(INLINE_IMAGE_URL)
        }
    }

    @Test
    fun `mobile mixed POS keeps compact title and suppresses images`() {
        stubAssigningExperiment(ThreeVariantXP.Bucket.VARIANT_2)
        stubMobileAppRequest()
        stubPosTitleKeys()
        val posBanner = sampleBanner(
            title = LOCALIZED_COMPACT_GENERIC_TITLE,
            images = listOf(Image(url = INLINE_IMAGE_URL)),
        )
        val shipmentUpdates = listOf(BrandOrderShipmentUpdate(brandOrderToken = "bo_1"))
        val mappedItems = listOf(sampleMappedTrackingItem("bo_1", BrandOrderClientState.SHIPPED))
        stubConductorBanners(posBanner, featureName = FeatureName.POS_INTEGRATION)
        stubShipmentUpdates(shipmentUpdates)
        every { shipmentItemMapper.map(shipmentUpdates) } returns mappedItems

        val result = (recommender.produces(compilerContext()) as OrdersPageBannerCarouselUpdatedData)

        with(result.items.first().banner!!.inlineImage!!) {
            assertThat(title).isEqualTo(LOCALIZED_COMPACT_GENERIC_TITLE)
            assertThat(images).isEmpty()
        }
        assertThat(result.items.drop(1).map { it.orderTracking?.brandOrderToken ?: it.orderReview?.brandOrderToken })
            .containsExactlyElementsOf(
                mappedItems.map { it.item.orderTracking?.brandOrderToken ?: it.item.orderReview?.brandOrderToken },
            )
    }

    @Test
    fun `Teams banner-only preserves supplied copy and images`() {
        stubNonAssigningExperiment(ThreeVariantXP.Bucket.VARIANT_2)
        stubMobileAppRequest()
        val teamsBanner = sampleBanner(
            title = "Send updates to your team",
            images = listOf(Image(url = INLINE_IMAGE_URL)),
        )
        stubConductorBanners(teamsBanner, featureName = FeatureName.TEAMS_ADOPTION)
        stubShipmentUpdates()
        every { shipmentItemMapper.map(listOf()) } returns listOf()

        val result = (recommender.produces(compilerContext()) as OrdersPageBannerCarouselUpdatedData)

        with(result.items.single().banner!!.inlineImage!!) {
            assertThat(title).isEqualTo("Send updates to your team")
            assertThat(images.single().url).isEqualTo(INLINE_IMAGE_URL)
        }
    }

    @Test
    fun `keeps images when request information is unavailable on mixed carousel`() {
        stubAssigningExperiment(ThreeVariantXP.Bucket.VARIANT_2)
        every { requestInformationProvider.getIfInScope() } returns null
        val banner = sampleBanner(
            title = "Send updates to your team",
            images = listOf(Image(url = INLINE_IMAGE_URL)),
        )
        val shipmentUpdates = listOf(BrandOrderShipmentUpdate(brandOrderToken = "bo_1"))
        val mappedItems = listOf(sampleMappedTrackingItem("bo_1", BrandOrderClientState.SHIPPED))
        stubConductorBanners(banner, featureName = FeatureName.TEAMS_ADOPTION)
        stubShipmentUpdates(shipmentUpdates)
        every { shipmentItemMapper.map(shipmentUpdates) } returns mappedItems

        val result = (recommender.produces(compilerContext()) as OrdersPageBannerCarouselUpdatedData)

        assertThat(result.items.first().banner!!.inlineImage!!.images.single().url)
            .isEqualTo(INLINE_IMAGE_URL)
    }

    @Test
    fun `produces emits exclusive Opening Soon IDV messaging banner without assigning`() {
        stubDesktopRequest()
        val exclusive = sampleExclusiveMessagingBanner()
        stubExclusiveMessagingBanner(exclusive)

        val result = (recommender.produces(compilerContext()) as OrdersPageBannerCarouselUpdatedData)

        assertThat(result.exclusiveMessagingBanner).isEqualTo(exclusive)
        assertThat(result.items).isEmpty()
        assertThat(assignmentCallCount).isEqualTo(0)
        assertThat(capturedConductorRequest()?.limit).isEqualTo(1)
    }

    @Test
    fun `produces emits exclusive Opening Soon IDV messaging banner without assigning when tracking cards exist`() {
        stubDesktopRequest()
        val exclusive = sampleExclusiveMessagingBanner()
        stubExclusiveMessagingBanner(exclusive)
        val shipmentUpdates = listOf(BrandOrderShipmentUpdate(brandOrderToken = "bo_1"))
        val mappedItems = listOf(sampleMappedTrackingItem("bo_1", BrandOrderClientState.SHIPPED))
        stubShipmentUpdates(shipmentUpdates)
        every { shipmentItemMapper.map(shipmentUpdates) } returns mappedItems

        val result = (recommender.produces(compilerContext()) as OrdersPageBannerCarouselUpdatedData)

        assertThat(result.exclusiveMessagingBanner).isEqualTo(exclusive)
        assertThat(result.items).isEmpty()
        assertThat(assignmentCallCount).isEqualTo(0)
    }

    @Test
    fun `produces returns exclusive messaging banner when conductor returns only a messaging banner`() {
        stubDesktopRequest()
        val exclusive = sampleExclusiveMessagingBanner()
        stubExclusiveMessagingBanner(exclusive)

        val result = (recommender.produces(compilerContext()) as OrdersPageBannerCarouselUpdatedData)

        assertThat(result.exclusiveMessagingBanner).isEqualTo(exclusive)
        assertThat(result.items).isEmpty()
        assertThat(assignmentCallCount).isEqualTo(0)
    }

    @Test
    fun `produces emits exclusive messaging banner regardless of feature name`() {
        stubDesktopRequest()
        val exclusive = sampleExclusiveMessagingBanner()
        stubExclusiveMessagingBanner(
            exclusive,
            featureName = FeatureName.POS_INTEGRATION,
        )

        val result = (recommender.produces(compilerContext()) as OrdersPageBannerCarouselUpdatedData)

        assertThat(result.exclusiveMessagingBanner).isEqualTo(exclusive)
        assertThat(result.items).isEmpty()
        assertThat(assignmentCallCount).isEqualTo(0)
    }

    @Test
    fun `convert returns empty list when items are empty`() {
        val components = recommender.convert(
            context = compilerContext(),
            data = OrdersPageBannerCarouselUpdatedData(
                onClickEventName = OnClickEventNames.ORDERS_PAGE_BANNER_CAROUSEL,
                items = listOf(),
            ),
            batch = mockk<TileBatch>(relaxed = true),
        )

        assertThat(components).isEmpty()
    }

    @Test
    fun `convert returns factory component with baked-in carousel impression`() {
        val items = listOf(
            OrdersPageBannerCarouselItem(banner = sampleBanner()),
            sampleTrackingItem("bo_1"),
        )

        val components = recommender.convert(
            context = compilerContext(),
            data = OrdersPageBannerCarouselUpdatedData(
                onClickEventName = OnClickEventNames.ORDERS_PAGE_BANNER_CAROUSEL,
                items = items,
            ),
            batch = mockk<TileBatch>(relaxed = true),
        )

        assertThat(components).hasSize(1)
        with(components.single()) {
            assertThat(loggingData?.componentName).isEqualTo(OnClickEventNames.ORDERS_PAGE_BANNER_CAROUSEL)
            assertThat(ordersPageBannerCarouselComponent?.items).isEqualTo(items)
            val impressionEvent = onView.single().logEvent!!
            assertThat(impressionEvent.eventName).isEqualTo(SDUIOrdersPageBannerCarouselFactory.CAROUSEL_IMPRESSION_EVENT)
            assertThat(impressionEvent.parameters).containsExactly("2")
        }
    }

    @Test
    fun `convert returns exclusive messaging banner instead of carousel`() {
        val exclusive = sampleExclusiveMessagingBanner()
        val onViewActions = listOf(Action(navigate = NavigateAction(link = "/orders")))
        val leftoverItems = listOf(
            OrdersPageBannerCarouselItem(banner = sampleBanner()),
            sampleTrackingItem("bo_1"),
        )

        val components = recommender.convert(
            context = compilerContext(),
            data = OrdersPageBannerCarouselUpdatedData(
                onClickEventName = OnClickEventNames.ORDERS_PAGE_BANNER_CAROUSEL,
                items = leftoverItems,
                exclusiveMessagingBanner = exclusive,
                exclusiveMessagingBannerOnViewActions = onViewActions,
            ),
            batch = mockk<TileBatch>(relaxed = true),
        )

        assertThat(components).hasSize(1)
        val component = components.single()
        with(component) {
            assertThat(id).isEqualTo(EXCLUSIVE_MESSAGING_BANNER_CAMPAIGN_NAME)
            assertThat(messagingBannerComponent).isEqualTo(exclusive)
            assertThat(onView).isEqualTo(onViewActions)
            assertThat(ordersPageBannerCarouselComponent).isNull()
            assertThat(isRequiredForInteractivity).isTrue()
        }
        with(component.loggingData!!) {
            assertThat(componentType).isEqualTo(ConductorComponentType.MESSAGING_BANNER.name)
            assertThat(componentName).isEqualTo(EXCLUSIVE_MESSAGING_BANNER_CAMPAIGN_NAME)
            assertThat(componentInstanceIdentifier).isEqualTo(EXCLUSIVE_MESSAGING_BANNER_CAMPAIGN_NAME)
            assertThat(componentContainerDefinition).isEqualTo(
                ComponentContainerDefinitionConverter.getComponentContainerDefinition(
                    EXCLUSIVE_MESSAGING_BANNER_CAMPAIGN_NAME,
                ),
            )
        }

        val filled = listOf(component).fillComponentIdentifiers().single()
        assertThat(filled.id).isNotEqualTo(EXCLUSIVE_MESSAGING_BANNER_CAMPAIGN_NAME)
        with(filled.loggingData!!) {
            assertThat(componentType).isEqualTo(ConductorComponentType.MESSAGING_BANNER.name)
            assertThat(componentName).isEqualTo(EXCLUSIVE_MESSAGING_BANNER_CAMPAIGN_NAME)
            assertThat(componentInstanceIdentifier).isEqualTo(EXCLUSIVE_MESSAGING_BANNER_CAMPAIGN_NAME)
            assertThat(componentPosition).isEqualTo(1)
        }
    }

    @Test
    fun `produces copies onViewActions from conductor component for exclusive messaging banner`() {
        stubDesktopRequest()
        val exclusive = sampleExclusiveMessagingBanner()
        val onViewActions = listOf(Action(navigate = NavigateAction(link = "/orders")))
        stubExclusiveMessagingBanner(exclusive, onViewActions = onViewActions)

        val result = (recommender.produces(compilerContext()) as OrdersPageBannerCarouselUpdatedData)

        assertThat(result.exclusiveMessagingBanner).isEqualTo(exclusive)
        assertThat(result.exclusiveMessagingBannerOnViewActions).isEqualTo(onViewActions)
        assertThat(result.items).isEmpty()
    }

    @Test
    fun `calls today's endpoint when the fulfillment order cards toggle is off`() {
        assertCallsTodaysEndpoint(batchedOrderView = true, fulfillmentOrderCards = false)
    }

    @Test
    fun `calls today's endpoint when the batched order view is off`() {
        assertCallsTodaysEndpoint(batchedOrderView = false, fulfillmentOrderCards = true)
    }

    @Test
    fun `v2 updates are mapped when grouping is on`() {
        stubDesktopRequest()
        stubConductorBanners()
        stubAssigningExperiment(ThreeVariantXP.Bucket.VARIANT_2)
        stubFaireSourceGating(batchedOrderView = true, fulfillmentOrderCards = true)
        val shipmentUpdates = listOf(
            RecentShipmentUpdate(brandOrder = BrandOrderUpdate(brandOrderToken = "bo_1")),
            RecentShipmentUpdate(fulfillmentOrder = FulfillmentOrderUpdate(fulfillmentOrderToken = "fo_1")),
        )
        stubV2ShipmentUpdates(shipmentUpdates)
        every {
            shipmentItemMapper.mapV2(shipmentUpdates)
        } returns listOf(sampleMappedTrackingItem("bo_1", BrandOrderClientState.SHIPPED))

        val result = (recommender.produces(compilerContext()) as OrdersPageBannerCarouselUpdatedData)

        assertThat(result.items.single().orderTracking!!.brandOrderToken).isEqualTo("bo_1")
        verify(exactly = 0) { recentShipmentUpdatesClient.getRecentShipmentUpdates(any()) }
    }

    @Test
    fun `v2 fetch happens before the dashboard experiment check for control retailers`() {
        stubDesktopRequest()
        stubConductorBanners()
        stubAssigningExperiment(ThreeVariantXP.Bucket.CONTROL)
        stubFaireSourceGating(batchedOrderView = true, fulfillmentOrderCards = true)
        val shipmentUpdates = listOf(
            RecentShipmentUpdate(brandOrder = BrandOrderUpdate(brandOrderToken = "bo_1")),
        )
        stubV2ShipmentUpdates(shipmentUpdates)
        every {
            shipmentItemMapper.mapV2(shipmentUpdates)
        } returns listOf(sampleMappedTrackingItem("bo_1", BrandOrderClientState.SHIPPED))

        assertThat(recommender.produces(compilerContext())).isNull()
        assertThat(assignmentCallCount).isEqualTo(1)
    }

    @Test
    fun `v2 fetch failure fails open without shipment items`() {
        Logger.filterLogLevel = LogLevel.WARN
        stubDesktopRequest()
        stubNonAssigningExperiment(ThreeVariantXP.Bucket.VARIANT_2)
        stubConductorBanners()
        stubFaireSourceGating(batchedOrderView = true, fulfillmentOrderCards = true)
        every {
            recentShipmentUpdatesClient.getRecentShipmentUpdatesV2(any())
        } throws RuntimeException("shipment updates unavailable")
        every { shipmentItemMapper.mapV2(listOf()) } returns listOf()

        assertThat(recommender.produces(compilerContext())).isNull()
        with(TestWarningAppender.takeEntries().single()) {
            assertThat(message).isEqualTo(
                "Failed to fetch optional orders page v2 shipment updates; failing open without shipment items",
            )
            assertThat(metadata[LogMetadataKeys.SLOW_LOG_KEY])
                .isEqualTo("orders-page-banner-carousel-shipment-updates-v2-fetch-failure")
        }
    }

    private fun assertCallsTodaysEndpoint(batchedOrderView: Boolean, fulfillmentOrderCards: Boolean) {
        stubDesktopRequest()
        stubNonAssigningExperiment(ThreeVariantXP.Bucket.VARIANT_2)
        stubConductorBanners()
        stubShipmentUpdates()
        every { shipmentItemMapper.map(listOf()) } returns listOf()
        stubFaireSourceGating(batchedOrderView = batchedOrderView, fulfillmentOrderCards = fulfillmentOrderCards)

        recommender.produces(compilerContext())

        verify(exactly = 1) {
            recentShipmentUpdatesClient.getRecentShipmentUpdates(
                GetRecentBrandOrderShipmentUpdatesRequest(retailerToken = retailerToken.id),
            )
        }
        verify(exactly = 0) { recentShipmentUpdatesClient.getRecentShipmentUpdatesV2(any()) }
    }

    private fun stubAssigningExperiment(bucket: ThreeVariantXP.Bucket) {
        every {
            settings.getAndRecordAssignment(any<RetailerSessionData>(), ORDER_TRACKING_DASHBOARD_XP_260827)
        } answers {
            assignmentCallCount += 1
            bucket
        }
    }

    private fun stubNonAssigningExperiment(bucket: ThreeVariantXP.Bucket) {
        every {
            settings.get(any<RetailerSessionData>(), ORDER_TRACKING_DASHBOARD_XP_260827)
        } returns bucket
    }

    private fun stubConductorBanners(
        vararg banners: OrdersPageBanner,
        featureName: FeatureName? = null,
    ) {
        every {
            internalConductorClient.getComponentsBySurface(any())
        } answers {
            lastConductorRequest = firstArg()
            GetConductorComponentsBySurfaceResponse(
                components = banners.map {
                    ConductorComponent(
                        ordersPageBanner = it,
                        featureName = featureName,
                    )
                },
            )
        }
    }

    private fun stubExclusiveMessagingBanner(
        exclusive: MessagingBannerComponent,
        featureName: FeatureName = FeatureName.OPENING_SOON_IDV_ORDERS_ON_HOLD,
        onViewActions: List<Action> = listOf(),
    ) {
        every {
            internalConductorClient.getComponentsBySurface(any())
        } answers {
            lastConductorRequest = firstArg()
            GetConductorComponentsBySurfaceResponse(
                components = listOf(
                    ConductorComponent(
                        featureName = featureName,
                        messagingBanner = exclusive,
                        onViewActions = onViewActions,
                    ),
                ),
            )
        }
    }

    private fun capturedConductorRequest(): GetConductorComponentsBySurfaceRequest? = lastConductorRequest

    private fun stubShipmentUpdates(
        shipmentUpdates: List<BrandOrderShipmentUpdate> = listOf(),
    ) {
        every {
            recentShipmentUpdatesClient.getRecentShipmentUpdates(
                GetRecentBrandOrderShipmentUpdatesRequest(retailerToken = retailerToken.id),
            )
        } returns RecentBrandOrderShipmentUpdatesResponse(shipmentUpdates = shipmentUpdates)
    }

    private fun stubV2ShipmentUpdates(shipmentUpdates: List<RecentShipmentUpdate> = listOf()) {
        every {
            recentShipmentUpdatesClient.getRecentShipmentUpdatesV2(
                GetRecentShipmentUpdatesRequest(retailerToken = retailerToken.id),
            )
        } returns RecentShipmentUpdatesResponse(shipmentUpdates = shipmentUpdates)
    }

    private fun stubFaireSourceGating(batchedOrderView: Boolean, fulfillmentOrderCards: Boolean) {
        every {
            settings.get(any<RetailerSessionData>(), FAIRE_SOURCE_BATCHED_ORDER_VIEW_ENABLED_270526)
        } returns batchedOrderView
        every {
            settings.get(any<RetailerSessionData>(), ORDER_TRACKING_DASHBOARD_FULFILLMENT_ORDER_CARDS_261029)
        } returns fulfillmentOrderCards
    }

    private fun stubShipmentUpdatesThrows() {
        every {
            recentShipmentUpdatesClient.getRecentShipmentUpdates(any())
        } throws RuntimeException("shipment updates unavailable")
    }

    private fun stubDesktopRequest() {
        every { requestInformation.isMobileApp } returns false
        every { requestInformation.userAgent } returns null
        every { requestInformationProvider.getIfInScope() } returns requestInformation
    }

    private fun stubMobileAppRequest() {
        every { requestInformation.isMobileApp } returns true
        every { requestInformation.userAgent } returns null
        every { requestInformationProvider.getIfInScope() } returns requestInformation
    }

    private fun stubMobileWebRequest(userAgent: UserAgent) {
        every { requestInformation.isMobileApp } returns false
        every { requestInformation.userAgent } returns userAgent
        every { requestInformationProvider.getIfInScope() } returns requestInformation
    }

    private fun stubPosTitleKeys() {
        every {
            stringTranslator.get(COMPACT_GENERIC_TITLE_KEY)
        } returns LOCALIZED_COMPACT_GENERIC_TITLE
        every {
            stringTranslator.get(COMPACT_SHOPIFY_TITLE_KEY)
        } returns "shopify-compact-title"
        every {
            stringTranslator.get(COMPACT_SQUARE_TITLE_KEY)
        } returns "square-compact-title"
        every {
            stringTranslator.get(COMPACT_LIGHTSPEED_TITLE_KEY)
        } returns "lightspeed-compact-title"
        every {
            stringTranslator.get(COMPACT_CLOVER_TITLE_KEY)
        } returns "clover-compact-title"
        every {
            stringTranslator.get(BANNER_ONLY_GENERIC_TITLE_KEY)
        } returns LOCALIZED_BANNER_ONLY_GENERIC_TITLE
    }

    private fun compilerContext(): UnimplementedLayoutCompilerContext {
        val contextRetailerToken = retailerToken
        val contextUserToken = userToken
        val session = mockk<SessionData>(relaxed = true)
        every { session.retailerToken } returns contextRetailerToken
        every { session.userToken } returns contextUserToken
        return object : UnimplementedLayoutCompilerContext() {
            override val sessionData: SessionData = session
            override val retailerTokenOptional: Token<RETAILER>? = contextRetailerToken
        }
    }

    private fun sampleBanner(
        title: String = "Invite your team",
        images: List<Image> = listOf(),
    ): OrdersPageBanner {
        return OrdersPageBanner(
            inlineImage = OrdersPageBanner.InlineImageBanner(
                title = title,
                buttonLabel = "Invite",
                images = images,
            ),
        )
    }

    private fun sampleExclusiveMessagingBanner(): MessagingBannerComponent {
        return SDUIMessagingBannerFactory.buildBanner(
            variant = SDUIMessagingBannerFactory.VariantSpec.VariantNeutral(),
            label = "Orders on hold",
        )
    }

    private fun sampleAppDownloadBanner(): OrdersPageBanner {
        return OrdersPageBanner(
            fullHeightImage = OrdersPageBanner.FullHeightImageBanner(
                title = "Track on the go with the app",
                buttonLabel = "Download app",
                image = Image(url = FULL_HEIGHT_IMAGE_URL),
            ),
        )
    }

    private fun sampleMappedTrackingItem(
        brandOrderToken: String,
        status: BrandOrderClientState,
    ): OrdersPageCarouselMappedItem {
        return OrdersPageCarouselMappedItem(
            item = sampleTrackingItem(brandOrderToken),
            brandOrderStatus = status,
            fulfillmentOrderToken = null,
            isInMultiBrandFaireSourceOrder = false,
        )
    }

    private fun sampleMappedReviewItem(
        brandOrderToken: String,
        status: BrandOrderClientState,
    ): OrdersPageCarouselMappedItem {
        return OrdersPageCarouselMappedItem(
            item = sampleReviewItem(brandOrderToken),
            brandOrderStatus = status,
            fulfillmentOrderToken = null,
            isInMultiBrandFaireSourceOrder = false,
        )
    }

    private fun sampleTrackingItem(brandOrderToken: String): OrdersPageBannerCarouselItem {
        return OrdersPageBannerCarouselItem(
            orderTracking = OrderTrackingItem(
                title = "Arriving tomorrow",
                brandOrderToken = brandOrderToken,
            ),
        )
    }

    private fun sampleReviewItem(brandOrderToken: String): OrdersPageBannerCarouselItem {
        return OrdersPageBannerCarouselItem(
            orderReview = OrderReviewItem(
                title = "Delivered today",
                brandOrderToken = brandOrderToken,
            ),
        )
    }
}
