package com.faire.layout.actions

import com.faire.api.isUnauthorized
import com.faire.common.toToken
import com.faire.conductor.FakeInternalConductorServiceApi
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.internal_service.GetConductorComponentsBySurfaceResponse
import com.faire.internal_service.GetRecentBrandOrderShipmentUpdatesRequest
import com.faire.internal_service.GetRecentShipmentUpdatesRequest
import com.faire.layout.OnClickEventNames.ORDERS_PAGE_BANNER_CAROUSEL
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.getComponentByName
import com.faire.layout.users.AnonymousUserTester
import com.faire.layout.users.BrandUserTester
import com.faire.layout.users.RetailerUserTester
import com.faire.orders.FakeInternalRecentShipmentUpdatesServiceApi
import com.faire.proto.data.BrandOrderStateInfoV3
import com.faire.proto.data.BrandOrderStateInfoV3.BrandOrderClientState
import com.faire.proto.data.ConductorComponent
import com.faire.proto.data.ConductorSurface
import com.faire.proto.data.DeliveryWindow
import com.faire.proto.data.OrdersPageBannerCarouselComponent.OrdersPageBanner
import com.faire.proto.data.RecentBrandOrderShipmentUpdatesResponse
import com.faire.proto.data.RecentBrandOrderShipmentUpdatesResponse.BrandOrderShipmentUpdate
import com.faire.proto.data.RecentShipmentUpdatesResponse
import com.faire.proto.data.RecentShipmentUpdatesResponse.BrandOrderUpdate
import com.faire.proto.data.RecentShipmentUpdatesResponse.RecentShipmentUpdate
import com.faire.proto.data.ViewLayout
import com.faire.proto.settings.ThreeVariantXP
import com.faire.settings.CoreOrdersAndReviewsSetting.ORDERS_VIEW_LAYOUT_API_ENABLED_260821
import com.faire.settings.CoreOrdersAndReviewsSetting.ORDER_TRACKING_DASHBOARD_FULFILLMENT_ORDER_CARDS_261029
import com.faire.settings.CoreOrdersAndReviewsSetting.ORDER_TRACKING_DASHBOARD_XP_260827
import com.faire.settings.FakeSettingAssignmentRecorder
import com.faire.settings.FulfilledByFaireSetting.FAIRE_SOURCE_BATCHED_ORDER_VIEW_ENABLED_270526
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val BANNER_TITLE = "Invite your team"
private const val ORDER_TOKEN = "o_token"
private const val BRAND_TOKEN = "b_token"
private const val SHIPPED_BRAND_ORDER_TOKEN = "bo_shipped"
private const val DELIVERED_BRAND_ORDER_TOKEN = "bo_delivered"

@MiskTest(startService = true)
@TagProductArea(ProductArea.RETAILER_ORDER_MANAGEMENT)
internal class GetLayoutV3OrdersActionTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var settingAssignmentRecorder: FakeSettingAssignmentRecorder

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var internalConductorServiceApi: FakeInternalConductorServiceApi

    @Inject
    private lateinit var internalRecentShipmentUpdatesServiceApi: FakeInternalRecentShipmentUpdatesServiceApi

    private lateinit var retailer: RetailerUserTester

    @BeforeEach
    fun setup() {
        retailer = retailerUserTesterFactory.create()
        testSetupHelper.createUser(
            userToken = retailer.getBasicUser().token!!.toToken(),
            retailerToken = retailer.token,
        )
        settingsMutator.writeSingleValue(ORDERS_VIEW_LAYOUT_API_ENABLED_260821, true)
        settingsMutator.writeSingleValue(ORDER_TRACKING_DASHBOARD_FULFILLMENT_ORDER_CARDS_261029, false)
        internalConductorServiceApi.reset()
        internalRecentShipmentUpdatesServiceApi.reset()
        settingAssignmentRecorder.reset()
    }

    @Test
    fun `returns empty view layout and skips downstream work when kill switch is disabled`() {
        settingsMutator.writeSingleValue(ORDERS_VIEW_LAYOUT_API_ENABLED_260821, false)
        configureExperiment(ThreeVariantXP.Bucket.VARIANT_2)
        internalConductorServiceApi.getComponentsBySurfaceResponse = bannerResponse()
        internalRecentShipmentUpdatesServiceApi.getRecentShipmentUpdatesResponse =
            RecentBrandOrderShipmentUpdatesResponse(shipmentUpdates = listOf(shippedUpdate()))

        val viewLayout = retailer.getOrdersViewLayout()

        assertThat(viewLayout).isEqualTo(ViewLayout())
        assertThat(viewLayout.getComponentByName(ORDERS_PAGE_BANNER_CAROUSEL)).isNull()
        assertNoAssignment()
        assertThat(internalConductorServiceApi.getComponentsBySurfaceRequests).isEmpty()
        assertThat(internalRecentShipmentUpdatesServiceApi.getRecentShipmentUpdatesRequests).isEmpty()
    }

    @Test
    fun `returns empty view layout and does not assign when both banner and shipment updates are absent`() {
        configureExperiment(ThreeVariantXP.Bucket.VARIANT_2)

        val viewLayout = retailer.getOrdersViewLayout()

        assertThat(viewLayout).isEqualTo(ViewLayout())
        assertThat(viewLayout.getComponentByName(ORDERS_PAGE_BANNER_CAROUSEL)).isNull()
        assertNoAssignment()
    }

    @Test
    fun `banner-only treatment returns compact carousel and does not assign`() {
        configureExperiment(ThreeVariantXP.Bucket.VARIANT_2)
        internalConductorServiceApi.getComponentsBySurfaceResponse = bannerResponse()

        val component = retailer.getOrdersViewLayout().getComponentByName(ORDERS_PAGE_BANNER_CAROUSEL)!!
        val items = component.ordersPageBannerCarouselComponent!!.items

        assertThat(items).hasSize(1)
        assertThat(items.single().banner?.inlineImage?.title).isEqualTo(BANNER_TITLE)
        assertThat(internalConductorServiceApi.getComponentsBySurfaceRequests.single().limit).isEqualTo(1)
        assertThat(internalConductorServiceApi.getComponentsBySurfaceRequests.single().surface)
            .isEqualTo(ConductorSurface.RETAILER_ORDERS_PAGE_BANNER_CAROUSEL)
        assertNoAssignment()
    }

    @Test
    fun `banner-only control returns empty view layout without assigning`() {
        configureExperiment(ThreeVariantXP.Bucket.CONTROL)
        internalConductorServiceApi.getComponentsBySurfaceResponse = bannerResponse()

        val viewLayout = retailer.getOrdersViewLayout()

        assertThat(viewLayout).isEqualTo(ViewLayout())
        assertThat(viewLayout.getComponentByName(ORDERS_PAGE_BANNER_CAROUSEL)).isNull()
        assertNoAssignment()
        assertThat(internalConductorServiceApi.getComponentsBySurfaceRequests).hasSize(1)
    }

    @Test
    fun `discarded raw updates do not assign and may still show banner-only treatment carousel`() {
        configureExperiment(ThreeVariantXP.Bucket.VARIANT_2)
        internalConductorServiceApi.getComponentsBySurfaceResponse = bannerResponse()
        internalRecentShipmentUpdatesServiceApi.getRecentShipmentUpdatesResponse =
            RecentBrandOrderShipmentUpdatesResponse(shipmentUpdates = listOf(discardedUpdate()))

        val component = retailer.getOrdersViewLayout().getComponentByName(ORDERS_PAGE_BANNER_CAROUSEL)!!
        val items = component.ordersPageBannerCarouselComponent!!.items

        assertThat(items).hasSize(1)
        assertThat(items.single().banner?.inlineImage?.title).isEqualTo(BANNER_TITLE)
        assertNoAssignment()
    }

    @Test
    fun `eligible control assigns and returns no treatment carousel`() {
        configureExperiment(ThreeVariantXP.Bucket.CONTROL)
        internalConductorServiceApi.getComponentsBySurfaceResponse = bannerResponse()
        internalRecentShipmentUpdatesServiceApi.getRecentShipmentUpdatesResponse =
            RecentBrandOrderShipmentUpdatesResponse(shipmentUpdates = listOf(shippedUpdate()))

        val viewLayout = retailer.getOrdersViewLayout()

        assertThat(viewLayout).isEqualTo(ViewLayout())
        assertThat(viewLayout.getComponentByName(ORDERS_PAGE_BANNER_CAROUSEL)).isNull()
        assertAssigned(bucketName = "control")
        assertThat(internalConductorServiceApi.getComponentsBySurfaceRequests).hasSize(1)
    }

    @Test
    fun `eligible treatment assigns and returns tracking and review cards`() {
        configureExperiment(ThreeVariantXP.Bucket.VARIANT_2)
        internalRecentShipmentUpdatesServiceApi.getRecentShipmentUpdatesResponse =
            RecentBrandOrderShipmentUpdatesResponse(shipmentUpdates = listOf(shippedUpdate(), deliveredUpdate()))

        val component = retailer.getOrdersViewLayout().getComponentByName(ORDERS_PAGE_BANNER_CAROUSEL)!!
        val items = component.ordersPageBannerCarouselComponent!!.items

        assertThat(items).hasSize(2)
        assertThat(items[0].orderTracking?.brandOrderToken).isEqualTo(SHIPPED_BRAND_ORDER_TOKEN)
        assertThat(items[1].orderReview?.brandOrderToken).isEqualTo(DELIVERED_BRAND_ORDER_TOKEN)
        assertAssigned(bucketName = "upsell_first")
        assertThat(internalRecentShipmentUpdatesServiceApi.getRecentShipmentUpdatesRequests).containsExactly(
            GetRecentBrandOrderShipmentUpdatesRequest(retailerToken = retailer.token.id),
        )
        assertThat(internalRecentShipmentUpdatesServiceApi.getRecentShipmentUpdatesV2Requests).isEmpty()
    }

    @Test
    fun `batched view and fulfillment order card toggle call v2 without assigning either`() {
        configureExperiment(ThreeVariantXP.Bucket.VARIANT_2)
        settingsMutator.writeConfiguration(FAIRE_SOURCE_BATCHED_ORDER_VIEW_ENABLED_270526) {
            abTest(controlValue = false, treatmentValue = true) {
                traffic = ONE_HUNDRED_PERCENT
                treatmentRatio = ONE_HUNDRED_PERCENT
            }
        }
        settingsMutator.writeSingleValue(ORDER_TRACKING_DASHBOARD_FULFILLMENT_ORDER_CARDS_261029, true)
        internalRecentShipmentUpdatesServiceApi.getRecentShipmentUpdatesV2Response = RecentShipmentUpdatesResponse(
            shipmentUpdates = listOf(RecentShipmentUpdate(brandOrder = shippedV2Update())),
        )

        val component = retailer.getOrdersViewLayout().getComponentByName(ORDERS_PAGE_BANNER_CAROUSEL)!!
        val items = component.ordersPageBannerCarouselComponent!!.items

        assertThat(items.single().orderTracking?.brandOrderToken).isEqualTo(SHIPPED_BRAND_ORDER_TOKEN)
        assertThat(internalRecentShipmentUpdatesServiceApi.getRecentShipmentUpdatesV2Requests).containsExactly(
            GetRecentShipmentUpdatesRequest(retailerToken = retailer.token.id),
        )
        assertThat(internalRecentShipmentUpdatesServiceApi.getRecentShipmentUpdatesRequests).isEmpty()
        settingAssignmentRecorder.assertNoAssignments(FAIRE_SOURCE_BATCHED_ORDER_VIEW_ENABLED_270526)
        settingAssignmentRecorder.assertNoAssignments(ORDER_TRACKING_DASHBOARD_FULFILLMENT_ORDER_CARDS_261029)
        assertAssigned(bucketName = "upsell_first")
    }

    @Test
    fun `delivered review card alone is eligible for assignment and treatment carousel`() {
        configureExperiment(ThreeVariantXP.Bucket.VARIANT_2)
        internalRecentShipmentUpdatesServiceApi.getRecentShipmentUpdatesResponse =
            RecentBrandOrderShipmentUpdatesResponse(shipmentUpdates = listOf(deliveredUpdate()))

        val component = retailer.getOrdersViewLayout().getComponentByName(ORDERS_PAGE_BANNER_CAROUSEL)!!
        val items = component.ordersPageBannerCarouselComponent!!.items

        assertThat(items).hasSize(1)
        assertThat(items.single().orderReview?.brandOrderToken).isEqualTo(DELIVERED_BRAND_ORDER_TOKEN)
        assertAssigned(bucketName = "upsell_first")
    }

    @Test
    fun `Conductor never independently triggers assignment`() {
        configureExperiment(ThreeVariantXP.Bucket.VARIANT_2)
        internalConductorServiceApi.getComponentsBySurfaceResponse = bannerResponse()

        val component = retailer.getOrdersViewLayout().getComponentByName(ORDERS_PAGE_BANNER_CAROUSEL)!!
        val items = component.ordersPageBannerCarouselComponent!!.items

        assertThat(items).hasSize(1)
        assertThat(items.single().banner?.inlineImage?.title).isEqualTo(BANNER_TITLE)
        assertNoAssignment()
    }

    @Test
    fun `recent-shipment timeout fails open to empty layout without assigning`() {
        configureExperiment(ThreeVariantXP.Bucket.VARIANT_2)
        internalRecentShipmentUpdatesServiceApi.shouldTimeout = true

        val viewLayout = retailer.getOrdersViewLayout()

        assertThat(viewLayout).isEqualTo(ViewLayout())
        assertThat(viewLayout.getComponentByName(ORDERS_PAGE_BANNER_CAROUSEL)).isNull()
        assertNoAssignment()
    }

    @Test
    fun `recent-shipment 5xx fails open to empty layout without assigning`() {
        configureExperiment(ThreeVariantXP.Bucket.VARIANT_2)
        internalRecentShipmentUpdatesServiceApi.errorStatusCode = 503

        val viewLayout = retailer.getOrdersViewLayout()

        assertThat(viewLayout).isEqualTo(ViewLayout())
        assertThat(viewLayout.getComponentByName(ORDERS_PAGE_BANNER_CAROUSEL)).isNull()
        assertNoAssignment()
    }

    @Test
    fun `Conductor 5xx for eligible treatment still returns shipment cards and assigns`() {
        configureExperiment(ThreeVariantXP.Bucket.VARIANT_2)
        internalConductorServiceApi.shouldThrowError = true
        internalRecentShipmentUpdatesServiceApi.getRecentShipmentUpdatesResponse =
            RecentBrandOrderShipmentUpdatesResponse(shipmentUpdates = listOf(shippedUpdate()))

        val component = retailer.getOrdersViewLayout().getComponentByName(ORDERS_PAGE_BANNER_CAROUSEL)!!
        val items = component.ordersPageBannerCarouselComponent!!.items

        assertThat(items).hasSize(1)
        assertThat(items.single().orderTracking?.brandOrderToken).isEqualTo(SHIPPED_BRAND_ORDER_TOKEN)
        assertThat(items.single().banner).isNull()
        assertAssigned(bucketName = "upsell_first")
    }

    @Test
    fun `places conductor banner first then shipment updates in server order for variant 2`() {
        configureExperiment(ThreeVariantXP.Bucket.VARIANT_2)
        internalConductorServiceApi.getComponentsBySurfaceResponse = bannerResponse()
        internalRecentShipmentUpdatesServiceApi.getRecentShipmentUpdatesResponse =
            RecentBrandOrderShipmentUpdatesResponse(
                shipmentUpdates = listOf(deliveredUpdate(), shippedUpdate()),
            )

        val component = retailer.getOrdersViewLayout().getComponentByName(ORDERS_PAGE_BANNER_CAROUSEL)!!
        val items = component.ordersPageBannerCarouselComponent!!.items

        assertThat(items).hasSize(3)
        assertThat(items[0].banner?.inlineImage?.title).isEqualTo(BANNER_TITLE)
        assertThat(items[1].orderReview?.brandOrderToken).isEqualTo(DELIVERED_BRAND_ORDER_TOKEN)
        assertThat(items[2].orderTracking?.brandOrderToken).isEqualTo(SHIPPED_BRAND_ORDER_TOKEN)
        assertThat(internalConductorServiceApi.getComponentsBySurfaceRequests.single().limit).isEqualTo(1)
        assertThat(internalConductorServiceApi.getComponentsBySurfaceRequests.single().surface)
            .isEqualTo(ConductorSurface.RETAILER_ORDERS_PAGE_BANNER_CAROUSEL)
        assertAssigned(bucketName = "upsell_first")
    }

    @Test
    fun `places shipment updates first then conductor banner last for variant 3`() {
        configureExperiment(ThreeVariantXP.Bucket.VARIANT_3)
        internalConductorServiceApi.getComponentsBySurfaceResponse = bannerResponse()
        internalRecentShipmentUpdatesServiceApi.getRecentShipmentUpdatesResponse =
            RecentBrandOrderShipmentUpdatesResponse(
                shipmentUpdates = listOf(deliveredUpdate(), shippedUpdate()),
            )

        val component = retailer.getOrdersViewLayout().getComponentByName(ORDERS_PAGE_BANNER_CAROUSEL)!!
        val items = component.ordersPageBannerCarouselComponent!!.items

        assertThat(items).hasSize(3)
        assertThat(items[0].orderReview?.brandOrderToken).isEqualTo(DELIVERED_BRAND_ORDER_TOKEN)
        assertThat(items[1].orderTracking?.brandOrderToken).isEqualTo(SHIPPED_BRAND_ORDER_TOKEN)
        assertThat(items[2].banner?.inlineImage?.title).isEqualTo(BANNER_TITLE)
        assertThat(internalConductorServiceApi.getComponentsBySurfaceRequests.single().limit).isEqualTo(1)
        assertThat(internalConductorServiceApi.getComponentsBySurfaceRequests.single().surface)
            .isEqualTo(ConductorSurface.RETAILER_ORDERS_PAGE_BANNER_CAROUSEL)
        assertAssigned(bucketName = "upsell_last")
    }

    @Test
    fun `rejects unauthenticated callers`() {
        val anonymousUserTester = anonymousUserTesterFactory.create()

        assertThatThrownBy {
            anonymousUserTester.getOrdersViewLayout()
        }.isUnauthorized()
    }

    @Test
    fun `rejects brand users`() {
        val brandUserTester = brandUserTesterFactory.create(testSetupHelper.createBrand().token)

        assertThatThrownBy {
            brandUserTester.getOrdersViewLayout()
        }.isUnauthorized()
    }

    private fun configureExperiment(bucket: ThreeVariantXP.Bucket) {
        settingsMutator.writeConfiguration(ORDER_TRACKING_DASHBOARD_XP_260827) {
            experiment {
                traffic = ONE_HUNDRED_PERCENT
                control("control") {
                    ratio = if (bucket == ThreeVariantXP.Bucket.CONTROL) ONE_HUNDRED_PERCENT else ZERO_PERCENT
                    value = ThreeVariantXP.Bucket.CONTROL
                }
                treatment("upsell_first") {
                    ratio = if (bucket == ThreeVariantXP.Bucket.VARIANT_2) ONE_HUNDRED_PERCENT else ZERO_PERCENT
                    value = ThreeVariantXP.Bucket.VARIANT_2
                }
                treatment("upsell_last") {
                    ratio = if (bucket == ThreeVariantXP.Bucket.VARIANT_3) ONE_HUNDRED_PERCENT else ZERO_PERCENT
                    value = ThreeVariantXP.Bucket.VARIANT_3
                }
            }
        }
        settingAssignmentRecorder.reset()
    }

    private fun assertAssigned(bucketName: String) {
        settingAssignmentRecorder.assertBucketed(
            setting = ORDER_TRACKING_DASHBOARD_XP_260827,
            experimentIdentifier = retailer.token.id,
            bucketName = bucketName,
        )
    }

    private fun assertNoAssignment() {
        settingAssignmentRecorder.assertNoAssignments(ORDER_TRACKING_DASHBOARD_XP_260827)
    }

    private fun bannerResponse(): GetConductorComponentsBySurfaceResponse {
        return GetConductorComponentsBySurfaceResponse(
            components = listOf(
                ConductorComponent(
                    ordersPageBanner = OrdersPageBanner(
                        inlineImage = OrdersPageBanner.InlineImageBanner(
                            title = BANNER_TITLE,
                            buttonLabel = "Invite",
                        ),
                    ),
                ),
            ),
        )
    }

    private fun shippedUpdate(): BrandOrderShipmentUpdate {
        return BrandOrderShipmentUpdate(
            orderToken = ORDER_TOKEN,
            brandOrderToken = SHIPPED_BRAND_ORDER_TOKEN,
            brandToken = BRAND_TOKEN,
            brandName = "Shipped Brand",
            brandOrderStateInfo = BrandOrderStateInfoV3(
                state = BrandOrderClientState.SHIPPED,
            ),
            expectedDeliveryWindow = DeliveryWindow(
                startDate = clock.currentTimeMillis() + 86_400_000L,
                windowDays = 1L,
            ),
            productOptionImages = listOf(),
            totalProducts = 1,
        )
    }

    private fun shippedV2Update(): BrandOrderUpdate {
        val update = shippedUpdate()
        return BrandOrderUpdate(
            orderToken = update.orderToken,
            brandOrderToken = update.brandOrderToken,
            brandToken = update.brandToken,
            brandName = update.brandName,
            stateInfo = update.brandOrderStateInfo,
            expectedDeliveryWindow = update.expectedDeliveryWindow,
            productOptionImages = update.productOptionImages,
            totalProducts = update.totalProducts,
        )
    }

    private fun deliveredUpdate(): BrandOrderShipmentUpdate {
        return BrandOrderShipmentUpdate(
            orderToken = ORDER_TOKEN,
            brandOrderToken = DELIVERED_BRAND_ORDER_TOKEN,
            brandToken = BRAND_TOKEN,
            brandName = "Delivered Brand",
            brandOrderStateInfo = BrandOrderStateInfoV3(
                state = BrandOrderClientState.DELIVERED,
                changedAt = clock.currentTimeMillis(),
            ),
            productOptionImages = listOf(),
            totalProducts = 1,
        )
    }

    private fun discardedUpdate(): BrandOrderShipmentUpdate {
        return BrandOrderShipmentUpdate(
            orderToken = ORDER_TOKEN,
            brandOrderToken = "bo_discarded",
            brandToken = BRAND_TOKEN,
            brandName = "Discarded Brand",
            brandOrderStateInfo = BrandOrderStateInfoV3(
                state = BrandOrderClientState.BRAND_PROCESSING_DELAYED,
            ),
            productOptionImages = listOf(),
            totalProducts = 1,
        )
    }
}
