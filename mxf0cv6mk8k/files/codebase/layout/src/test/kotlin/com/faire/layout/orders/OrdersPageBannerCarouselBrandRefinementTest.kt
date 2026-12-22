package com.faire.layout.orders

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.conductor.InternalConductorClient
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.core.session.useragent.UserAgent
import com.faire.internal_service.GetConductorComponentsBySurfaceResponse
import com.faire.internal_service.GetRecentBrandOrderShipmentUpdatesRequest
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.localization.StringTranslator
import com.faire.orders.InternalRecentShipmentUpdatesClient
import com.faire.proto.conductor.FeatureName
import com.faire.proto.data.ConductorComponent
import com.faire.proto.data.Image
import com.faire.proto.data.OrdersPageBannerCarouselComponent.OrderTrackingItem
import com.faire.proto.data.OrdersPageBannerCarouselComponent.OrdersPageBanner
import com.faire.proto.data.OrdersPageBannerCarouselComponent.OrdersPageBannerCarouselItem
import com.faire.proto.data.RecentBrandOrderShipmentUpdatesResponse
import com.faire.proto.data.RecentBrandOrderShipmentUpdatesResponse.BrandOrderShipmentUpdate
import com.faire.proto.settings.ThreeVariantXP
import com.faire.settings.CoreOrdersAndReviewsSetting.ORDER_TRACKING_DASHBOARD_FULFILLMENT_ORDER_CARDS_261029
import com.faire.settings.CoreOrdersAndReviewsSetting.ORDER_TRACKING_DASHBOARD_XP_260827
import com.faire.settings.FulfilledByFaireSetting.FAIRE_SOURCE_BATCHED_ORDER_VIEW_ENABLED_270526
import com.faire.settings.MobileBrandRefinementSetting.MOBILE_BRAND_REFINEMENT_ORDERS_XP1_261125
import com.faire.settings.Settings
import com.faire.testing.datadog_product_area_test_tagger.junit4.ProductAreaTestSpanTagRule
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

private const val BANNER_IMAGE_URL = "https://cdn.faire.com/fastly/teams-banner.png"

private val IOS_SAFARI_USER_AGENT = UserAgent.from(
    "Mozilla/5.0 (iPhone; CPU iPhone OS 16_0 like Mac OS X) AppleWebKit/605.1.15 " +
        "(KHTML, like Gecko) Version/16.0 Mobile/15E148 Safari/604.1",
)

@TagProductArea(ProductArea.RETAILER_ORDER_MANAGEMENT)
internal class OrdersPageBannerCarouselBrandRefinementTest {
    @get:Rule
    val tagRule: ProductAreaTestSpanTagRule = ProductAreaTestSpanTagRule()

    private val internalConductorClient = mockk<InternalConductorClient>()
    private val recentShipmentUpdatesClient = mockk<InternalRecentShipmentUpdatesClient>()
    private val shipmentItemMapper = mockk<OrdersPageCarouselShipmentItemMapper>()
    private val requestInformation = mockk<RequestInformation>()
    private val requestInformationProvider = mockk<ActionScopedOptional<RequestInformation>> {
        every { getIfInScope() } returns requestInformation
    }
    private val settings = mockk<Settings>()

    private val recommender = OrdersPageBannerCarouselProducerRecommender(
        internalConductorClient = internalConductorClient,
        recentShipmentUpdatesClient = recentShipmentUpdatesClient,
        shipmentItemMapper = shipmentItemMapper,
        actionScopedRequestInformation = requestInformationProvider,
        stringTranslator = mockk<StringTranslator>(),
        settings = settings,
    )

    private val retailerToken = Token.generate<RETAILER>()
    private val userToken = Token.generate<USER>()
    private val banner = OrdersPageBanner(
        inlineImage = OrdersPageBanner.InlineImageBanner(
            title = "Want your team's help tracking orders?",
            buttonLabel = "Invite your team",
            images = listOf(Image(url = BANNER_IMAGE_URL)),
        ),
    )

    @Before
    fun setUp() {
        every {
            settings.get(any<RetailerSessionData>(), ORDER_TRACKING_DASHBOARD_XP_260827)
        } throws AssertionError("unexpected dashboard bucket read")
        every {
            settings.getAndRecordAssignment(any<RetailerSessionData>(), ORDER_TRACKING_DASHBOARD_XP_260827)
        } throws AssertionError("recorded an assignment")
        every {
            settings.get(any<RetailerSessionData>(), MOBILE_BRAND_REFINEMENT_ORDERS_XP1_261125)
        } throws AssertionError("unexpected brand refinement read")
        every {
            settings.get(any<RetailerSessionData>(), FAIRE_SOURCE_BATCHED_ORDER_VIEW_ENABLED_270526)
        } returns false
        every {
            settings.get(any<RetailerSessionData>(), ORDER_TRACKING_DASHBOARD_FULFILLMENT_ORDER_CARDS_261029)
        } returns false
        stubConductorBanner(banner)
        stubShipmentUpdates(listOf())
    }

    @Test
    fun `dashboard control on the app returns the banner alone when brand refined`() {
        stubAppRequest()
        stubDashboardBucket(ThreeVariantXP.Bucket.CONTROL)
        stubBrandRefinement(true)

        val result = recommender.produces(compilerContext()) as OrdersPageBannerCarouselUpdatedData

        assertThat(result.items.map { it.banner }).containsExactly(banner)
    }

    @Test
    fun `dashboard control with tracking cards records the assignment and returns the banner without them`() {
        stubAppRequest()
        stubBrandRefinement(true)
        val shipmentUpdates = listOf(BrandOrderShipmentUpdate(brandOrderToken = "bo_1"))
        stubShipmentUpdates(shipmentUpdates)
        every { shipmentItemMapper.map(shipmentUpdates) } returns listOf(trackingItem("bo_1"))
        every {
            settings.getAndRecordAssignment(any<RetailerSessionData>(), ORDER_TRACKING_DASHBOARD_XP_260827)
        } returns ThreeVariantXP.Bucket.CONTROL

        val result = recommender.produces(compilerContext()) as OrdersPageBannerCarouselUpdatedData

        assertThat(result.items.map { it.banner }).containsExactly(banner)
        verify(exactly = 1) {
            settings.getAndRecordAssignment(any<RetailerSessionData>(), ORDER_TRACKING_DASHBOARD_XP_260827)
        }
    }

    @Test
    fun `unknown dashboard bucket on the app returns the banner alone when brand refined`() {
        stubAppRequest()
        stubDashboardBucket(ThreeVariantXP.Bucket.BUCKET_UNKNOWN)
        stubBrandRefinement(true)

        val result = recommender.produces(compilerContext()) as OrdersPageBannerCarouselUpdatedData

        assertThat(result.items.map { it.banner }).containsExactly(banner)
    }

    @Test
    fun `dashboard control on the app returns null without brand refinement`() {
        stubAppRequest()
        stubDashboardBucket(ThreeVariantXP.Bucket.CONTROL)
        stubBrandRefinement(false)

        assertThat(recommender.produces(compilerContext())).isNull()
    }

    @Test
    fun `dashboard control on the app returns null without a banner`() {
        stubAppRequest()
        stubDashboardBucket(ThreeVariantXP.Bucket.CONTROL)
        stubConductorBanner()

        assertThat(recommender.produces(compilerContext())).isNull()
    }

    @Test
    fun `dashboard control on desktop returns null without reading brand refinement`() {
        every { requestInformation.isMobileApp } returns false
        every { requestInformation.userAgent } returns null
        stubDashboardBucket(ThreeVariantXP.Bucket.CONTROL)

        assertThat(recommender.produces(compilerContext())).isNull()
    }

    @Test
    fun `dashboard control on mobile web returns null without reading brand refinement`() {
        every { requestInformation.isMobileApp } returns false
        every { requestInformation.userAgent } returns IOS_SAFARI_USER_AGENT
        stubDashboardBucket(ThreeVariantXP.Bucket.CONTROL)

        assertThat(recommender.produces(compilerContext())).isNull()
    }

    @Test
    fun `dashboard treatment on the app keeps the dashboard carousel without reading brand refinement`() {
        stubAppRequest()
        listOf(ThreeVariantXP.Bucket.VARIANT_2, ThreeVariantXP.Bucket.VARIANT_3).forEach { bucket ->
            stubDashboardBucket(bucket)

            val result = recommender.produces(compilerContext()) as OrdersPageBannerCarouselUpdatedData

            assertThat(result.items.map { it.banner }).containsExactly(banner)
        }
    }

    private fun stubAppRequest() {
        every { requestInformation.isMobileApp } returns true
        every { requestInformation.userAgent } returns null
    }

    private fun stubDashboardBucket(bucket: ThreeVariantXP.Bucket) {
        every { settings.get(any<RetailerSessionData>(), ORDER_TRACKING_DASHBOARD_XP_260827) } returns bucket
    }

    private fun stubBrandRefinement(isBrandRefined: Boolean) {
        every {
            settings.get(any<RetailerSessionData>(), MOBILE_BRAND_REFINEMENT_ORDERS_XP1_261125)
        } returns isBrandRefined
    }

    private fun stubConductorBanner(vararg banners: OrdersPageBanner) {
        every { internalConductorClient.getComponentsBySurface(any()) } returns
            GetConductorComponentsBySurfaceResponse(
                components = banners.map {
                    ConductorComponent(ordersPageBanner = it, featureName = FeatureName.TEAMS_ADOPTION)
                },
            )
    }

    private fun stubShipmentUpdates(shipmentUpdates: List<BrandOrderShipmentUpdate>) {
        every {
            recentShipmentUpdatesClient.getRecentShipmentUpdates(
                GetRecentBrandOrderShipmentUpdatesRequest(retailerToken = retailerToken.id),
            )
        } returns RecentBrandOrderShipmentUpdatesResponse(shipmentUpdates = shipmentUpdates)
        every { shipmentItemMapper.map(shipmentUpdates) } returns listOf()
    }

    private fun trackingItem(brandOrderToken: String): OrdersPageCarouselMappedItem {
        return OrdersPageCarouselMappedItem(
            item = OrdersPageBannerCarouselItem(
                orderTracking = OrderTrackingItem(title = "Arriving tomorrow", brandOrderToken = brandOrderToken),
            ),
            brandOrderStatus = null,
            fulfillmentOrderToken = null,
            isInMultiBrandFaireSourceOrder = false,
        )
    }

    private fun compilerContext(): UnimplementedLayoutCompilerContext {
        val contextRetailerToken = retailerToken
        val session = mockk<SessionData>(relaxed = true)
        every { session.retailerToken } returns contextRetailerToken
        every { session.userToken } returns userToken
        return object : UnimplementedLayoutCompilerContext() {
            override val sessionData: SessionData = session
            override val retailerTokenOptional: Token<RETAILER>? = contextRetailerToken
        }
    }
}
