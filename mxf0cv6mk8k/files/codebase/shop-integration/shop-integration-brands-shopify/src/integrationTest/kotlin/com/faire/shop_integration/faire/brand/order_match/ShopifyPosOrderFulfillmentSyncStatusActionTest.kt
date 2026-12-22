package com.faire.shop_integration.faire.brand.order_match

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.SHIPMENT
import com.faire.common.UrlFactory
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.retailers.internal_service.ShopifyFulfillmentSyncSkipReason
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_FULFILLMENT_SYNC_260106
import com.faire.shop_integration.FulfillmentSyncPreference
import com.faire.shop_integration.FulfillmentSyncPreference.FULFILLMENT_SYNC_FAIRE_TO_INTEGRATION
import com.faire.shop_integration.FulfillmentSyncPreference.FULFILLMENT_SYNC_INTEGRATION_TO_FAIRE
import com.faire.shop_integration.FulfillmentSyncPreference.FULFILLMENT_SYNC_OFF
import com.faire.shop_integration.GetPosOrderFulfillmentSyncStatusResponse
import com.faire.shop_integration.PosOrderFulfillmentStatus
import com.faire.shop_integration.PosOrderFulfillmentSyncStatus
import com.faire.shop_integration.client.ApiFailure
import com.faire.shop_integration.client.ApiFailureException
import com.faire.shop_integration.client.ApiFailureReason
import com.faire.shop_integration.faire.brand.DbFaireBrandShipment
import com.faire.shop_integration.faire.brand.order_match.DbBrandOrderFulfillmentSyncStatus.FulfillmentSyncStatus
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.shopify_sales_channel.ShopifyPosOrderFulfillmentSyncStatusAction
import com.faire.shop_integration.syncpos.common.persistence.DbPosOrderFulfillment
import com.faire.test.Requirement
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.exceptions.NotFoundException
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import java.util.concurrent.TimeUnit
import com.faire.proto.currency.CurrencyUnit as ProtoCurrencyUnit

private const val EXISTING_TRACKING_CODE = "1Z999AA10123456784"

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_FULFILLMENT_SYNC)
internal class ShopifyPosOrderFulfillmentSyncStatusActionTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var brandShopifyOrderMatchTestHelper: BrandShopifyOrderMatchTestHelper

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var action: ShopifyPosOrderFulfillmentSyncStatusAction

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var urlFactoryBuilderProvider: UrlFactory.Builder.Provider
    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandsPosTester.togglePushOrderSetting(true)
        clock.advance(1, TimeUnit.MINUTES)
    }

    @Test
    fun `throws NotFoundException when no order match found for shopify order id`() {
        assertThatThrownBy {
            getStatus("nonexistent-shopify-order-id")
        }.isInstanceOf(NotFoundException::class.java)
    }

    @Test
    @Requirement("SCS-22-2")
    fun `returns PENDING when order match exists but no sync status row`() {
        brandShopifyOrderMatchTestHelper.setUpOrderMatchData(brandsPosTester)

        val shopifyOrderExternalId = getFirstPosOrderExternalId()

        val response = getStatus(shopifyOrderExternalId)

        assertThat(response.status).isEqualTo(PosOrderFulfillmentSyncStatus.SYNC_STATUS_PENDING)
        assertThat(response.skipReason).isNull()
        assertThat(response.faireBrandOrderToken).isNull()
    }

    @Test
    @Requirement("SCS-22-2")
    fun `returns SYNCED when sync status is SUCCEEDED`() {
        val brandOrder = brandShopifyOrderMatchTestHelper.setUpOrderMatchData(brandsPosTester)
        val shopifyOrderExternalId = getFirstPosOrderExternalId()
        val brandOrderToken = brandOrder.token!!.toToken<BRAND_ORDER>()

        insertSyncStatus(
            brandOrderToken = brandOrderToken,
            status = FulfillmentSyncStatus.SUCCEEDED,
            skipReason = null,
        )

        val response = getStatus(shopifyOrderExternalId)

        assertThat(response.status).isEqualTo(PosOrderFulfillmentSyncStatus.SYNC_STATUS_SYNCED)
        assertThat(response.skipReason).isNull()
        assertThat(response.faireBrandOrderToken).isNull()
    }

    @Test
    @Requirement("SCS-22-2")
    fun `returns MANUAL_RESOLVED when sync status is MANUAL_RESOLVED (no shipments needed)`() {
        val brandOrder = brandShopifyOrderMatchTestHelper.setUpOrderMatchData(brandsPosTester)
        val shopifyOrderExternalId = getFirstPosOrderExternalId()
        val brandOrderToken = brandOrder.token!!.toToken<BRAND_ORDER>()

        insertSyncStatus(
            brandOrderToken = brandOrderToken,
            status = FulfillmentSyncStatus.MANUAL_RESOLVED,
            skipReason = null,
        )

        val response = getStatus(shopifyOrderExternalId)

        assertThat(response.status).isEqualTo(PosOrderFulfillmentSyncStatus.SYNC_STATUS_MANUAL_RESOLVED)
        assertThat(response.skipReason).isNull()
        assertThat(response.faireBrandOrderToken).isNull()
    }

    @Test
    @Requirement("SCS-22-2")
    fun `returns MANUAL_RESOLVED when sync status is SKIPPED and shipments exist`() {
        val brandOrder = brandShopifyOrderMatchTestHelper.setUpOrderMatchData(brandsPosTester)
        val shopifyOrderExternalId = getFirstPosOrderExternalId()
        val brandOrderToken = brandOrder.token!!.toToken<BRAND_ORDER>()

        insertSyncStatus(
            brandOrderToken = brandOrderToken,
            status = FulfillmentSyncStatus.SKIPPED,
            skipReason = ShopifyFulfillmentSyncSkipReason.PAYMENT_INITIATED,
        )
        insertFaireBrandShipment(brandOrderToken)

        val response = getStatus(shopifyOrderExternalId)

        assertThat(response.status).isEqualTo(PosOrderFulfillmentSyncStatus.SYNC_STATUS_MANUAL_RESOLVED)
        assertThat(response.skipReason).isNull()
        assertThat(response.faireBrandOrderToken).isNull()
    }

    @Test
    @Requirement("SCS-22-2")
    fun `returns MANUAL_RESOLVED when sync status is ERRORED and shipments exist`() {
        val brandOrder = brandShopifyOrderMatchTestHelper.setUpOrderMatchData(brandsPosTester)
        val shopifyOrderExternalId = getFirstPosOrderExternalId()
        val brandOrderToken = brandOrder.token!!.toToken<BRAND_ORDER>()

        insertSyncStatus(
            brandOrderToken = brandOrderToken,
            status = FulfillmentSyncStatus.ERRORED,
            skipReason = null,
        )
        insertFaireBrandShipment(brandOrderToken)

        val response = getStatus(shopifyOrderExternalId)

        assertThat(response.status).isEqualTo(PosOrderFulfillmentSyncStatus.SYNC_STATUS_MANUAL_RESOLVED)
        assertThat(response.skipReason).isNull()
        assertThat(response.faireBrandOrderToken).isNull()
    }

    @Test
    @Requirement("SCS-22-2")
    fun `returns MANUAL_RESOLVED when no sync status row and shipments exist`() {
        val brandOrder = brandShopifyOrderMatchTestHelper.setUpOrderMatchData(brandsPosTester)
        val shopifyOrderExternalId = getFirstPosOrderExternalId()
        val brandOrderToken = brandOrder.token!!.toToken<BRAND_ORDER>()

        insertFaireBrandShipment(brandOrderToken)

        val response = getStatus(shopifyOrderExternalId)

        assertThat(response.status).isEqualTo(PosOrderFulfillmentSyncStatus.SYNC_STATUS_MANUAL_RESOLVED)
        assertThat(response.skipReason).isNull()
        assertThat(response.faireBrandOrderToken).isNull()
    }

    @Test
    @Requirement("SCS-22-2")
    fun `returns INFO_ONLY for terminal skip reason PAYMENT_INITIATED`() {
        val brandOrder = brandShopifyOrderMatchTestHelper.setUpOrderMatchData(brandsPosTester)
        val shopifyOrderExternalId = getFirstPosOrderExternalId()
        val brandOrderToken = brandOrder.token!!.toToken<BRAND_ORDER>()

        insertSyncStatus(
            brandOrderToken = brandOrderToken,
            status = FulfillmentSyncStatus.SKIPPED,
            skipReason = ShopifyFulfillmentSyncSkipReason.PAYMENT_INITIATED,
        )

        val response = getStatus(shopifyOrderExternalId)

        assertThat(response.status).isEqualTo(PosOrderFulfillmentSyncStatus.SYNC_STATUS_INFO_ONLY)
        assertThat(response.skipReason).isEqualTo("PAYMENT_INITIATED")
        assertThat(response.faireBrandOrderToken).isNotNull()
        assertThat(response.faireBrandOrderUrl).isEqualTo(expectedBrandOrderUrl(brandOrderToken))
    }

    @Test
    @Requirement("SCS-22-2")
    fun `returns INFO_ONLY for terminal skip reason DELIVERED`() {
        val brandOrder = brandShopifyOrderMatchTestHelper.setUpOrderMatchData(brandsPosTester)
        val shopifyOrderExternalId = getFirstPosOrderExternalId()
        val brandOrderToken = brandOrder.token!!.toToken<BRAND_ORDER>()

        insertSyncStatus(
            brandOrderToken = brandOrderToken,
            status = FulfillmentSyncStatus.SKIPPED,
            skipReason = ShopifyFulfillmentSyncSkipReason.DELIVERED,
        )

        val response = getStatus(shopifyOrderExternalId)

        assertThat(response.status).isEqualTo(PosOrderFulfillmentSyncStatus.SYNC_STATUS_INFO_ONLY)
        assertThat(response.skipReason).isEqualTo("DELIVERED")
        assertThat(response.faireBrandOrderToken).isNotNull()
    }

    @Test
    fun `returns INFO_ONLY for terminal skip reason ORDER_ALREADY_SHIPPED`() {
        val brandOrder = brandShopifyOrderMatchTestHelper.setUpOrderMatchData(brandsPosTester)
        val shopifyOrderExternalId = getFirstPosOrderExternalId()
        val brandOrderToken = brandOrder.token!!.toToken<BRAND_ORDER>()

        insertSyncStatus(
            brandOrderToken = brandOrderToken,
            status = FulfillmentSyncStatus.SKIPPED,
            skipReason = ShopifyFulfillmentSyncSkipReason.ORDER_ALREADY_SHIPPED,
        )

        val response = getStatus(shopifyOrderExternalId)

        assertThat(response.status).isEqualTo(PosOrderFulfillmentSyncStatus.SYNC_STATUS_INFO_ONLY)
        assertThat(response.skipReason).isEqualTo("ORDER_ALREADY_SHIPPED")
        assertThat(response.faireBrandOrderToken).isNotNull()
        assertThat(response.faireBrandOrderUrl).isEqualTo(expectedBrandOrderUrl(brandOrderToken))
    }

    @Test
    @Requirement("SCS-22-2")
    fun `returns INFO_ONLY for terminal skip reason CANCELED`() {
        val brandOrder = brandShopifyOrderMatchTestHelper.setUpOrderMatchData(brandsPosTester)
        val shopifyOrderExternalId = getFirstPosOrderExternalId()
        val brandOrderToken = brandOrder.token!!.toToken<BRAND_ORDER>()

        insertSyncStatus(
            brandOrderToken = brandOrderToken,
            status = FulfillmentSyncStatus.SKIPPED,
            skipReason = ShopifyFulfillmentSyncSkipReason.CANCELED,
        )

        val response = getStatus(shopifyOrderExternalId)

        assertThat(response.status).isEqualTo(PosOrderFulfillmentSyncStatus.SYNC_STATUS_INFO_ONLY)
        assertThat(response.skipReason).isEqualTo("CANCELED")
        assertThat(response.faireBrandOrderToken).isNotNull()
    }

    @Test
    fun `returns INFO_ONLY for terminal skip reason MIXED_FULFILLMENT_METHODS`() {
        val brandOrder = brandShopifyOrderMatchTestHelper.setUpOrderMatchData(brandsPosTester)
        val shopifyOrderExternalId = getFirstPosOrderExternalId()
        val brandOrderToken = brandOrder.token!!.toToken<BRAND_ORDER>()

        insertSyncStatus(
            brandOrderToken = brandOrderToken,
            status = FulfillmentSyncStatus.SKIPPED,
            skipReason = ShopifyFulfillmentSyncSkipReason.MIXED_FULFILLMENT_METHODS,
        )

        val response = getStatus(shopifyOrderExternalId)

        assertThat(response.status).isEqualTo(PosOrderFulfillmentSyncStatus.SYNC_STATUS_INFO_ONLY)
        assertThat(response.skipReason).isEqualTo("MIXED_FULFILLMENT_METHODS")
        assertThat(response.faireBrandOrderToken).isNotNull()
    }

    @Test
    @Requirement("SCS-22-2")
    fun `returns ACTIONABLE for actionable skip reason VARIABLE_RATE_NO_COST`() {
        val brandOrder = brandShopifyOrderMatchTestHelper.setUpOrderMatchData(brandsPosTester)
        val shopifyOrderExternalId = getFirstPosOrderExternalId()
        val brandOrderToken = brandOrder.token!!.toToken<BRAND_ORDER>()

        insertSyncStatus(
            brandOrderToken = brandOrderToken,
            status = FulfillmentSyncStatus.SKIPPED,
            skipReason = ShopifyFulfillmentSyncSkipReason.VARIABLE_RATE_NO_COST,
        )

        val response = getStatus(shopifyOrderExternalId)

        assertThat(response.status).isEqualTo(PosOrderFulfillmentSyncStatus.SYNC_STATUS_ACTIONABLE)
        assertThat(response.skipReason).isEqualTo("VARIABLE_RATE_NO_COST")
        assertThat(response.faireBrandOrderToken).isNotNull()
    }

    @Test
    @Requirement("SCS-22-2")
    fun `returns ACTIONABLE for actionable skip reason FAIRE_FUNDED_FREE_SHIPPING`() {
        val brandOrder = brandShopifyOrderMatchTestHelper.setUpOrderMatchData(brandsPosTester)
        val shopifyOrderExternalId = getFirstPosOrderExternalId()
        val brandOrderToken = brandOrder.token!!.toToken<BRAND_ORDER>()

        insertSyncStatus(
            brandOrderToken = brandOrderToken,
            status = FulfillmentSyncStatus.SKIPPED,
            skipReason = ShopifyFulfillmentSyncSkipReason.FAIRE_FUNDED_FREE_SHIPPING,
        )

        val response = getStatus(shopifyOrderExternalId)

        assertThat(response.status).isEqualTo(PosOrderFulfillmentSyncStatus.SYNC_STATUS_ACTIONABLE)
        assertThat(response.skipReason).isEqualTo("FAIRE_FUNDED_FREE_SHIPPING")
        assertThat(response.faireBrandOrderToken).isNotNull()
    }

    @Test
    @Requirement("SCS-22-2")
    fun `returns ERRORED when sync status is ERRORED and no shipments exist`() {
        val brandOrder = brandShopifyOrderMatchTestHelper.setUpOrderMatchData(brandsPosTester)
        val shopifyOrderExternalId = getFirstPosOrderExternalId()
        val brandOrderToken = brandOrder.token!!.toToken<BRAND_ORDER>()

        insertSyncStatus(
            brandOrderToken = brandOrderToken,
            status = FulfillmentSyncStatus.ERRORED,
            skipReason = null,
        )

        val response = getStatus(shopifyOrderExternalId)

        assertThat(response.status).isEqualTo(PosOrderFulfillmentSyncStatus.SYNC_STATUS_ERRORED)
        assertThat(response.skipReason).isNull()
        assertThat(response.faireBrandOrderToken).isNotNull()
        assertThat(response.faireBrandOrderUrl).isEqualTo(expectedBrandOrderUrl(brandOrderToken))
    }

    @Test
    @Requirement("SCS-22-2")
    fun `returns SYNC_NOT_ENABLED when fulfillment sync is off and Shopify fulfillments exist`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_FULFILLMENT_SYNC_260106, true)
        val brandOrder = brandShopifyOrderMatchTestHelper.setUpOrderMatchData(brandsPosTester)
        val shopifyOrderExternalId = getFirstPosOrderExternalId()
        val brandOrderToken = brandOrder.token!!.toToken<BRAND_ORDER>()

        setFulfillmentSyncPreference(FULFILLMENT_SYNC_OFF)
        insertPosOrderFulfillment()

        val response = getStatus(shopifyOrderExternalId)

        assertThat(response.status).isEqualTo(PosOrderFulfillmentSyncStatus.SYNC_STATUS_SYNC_NOT_ENABLED)
        assertThat(response.skipReason).isNull()
        assertThat(response.faireBrandOrderToken).isEqualTo(brandOrderToken.id)
        assertThat(response.faireBrandOrderUrl).isEqualTo(expectedBrandOrderUrl(brandOrderToken))
    }

    @Test
    @Requirement("SCS-22-2")
    fun `returns SYNC_NOT_ENABLED when only Faire to Shopify sync is enabled and Shopify fulfillments exist`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_FULFILLMENT_SYNC_260106, true)
        val brandOrder = brandShopifyOrderMatchTestHelper.setUpOrderMatchData(brandsPosTester)
        val shopifyOrderExternalId = getFirstPosOrderExternalId()
        val brandOrderToken = brandOrder.token!!.toToken<BRAND_ORDER>()

        setFulfillmentSyncPreference(FULFILLMENT_SYNC_FAIRE_TO_INTEGRATION)
        insertPosOrderFulfillment()

        val response = getStatus(shopifyOrderExternalId)

        assertThat(response.status).isEqualTo(PosOrderFulfillmentSyncStatus.SYNC_STATUS_SYNC_NOT_ENABLED)
        assertThat(response.skipReason).isNull()
        assertThat(response.faireBrandOrderToken).isEqualTo(brandOrderToken.id)
        assertThat(response.faireBrandOrderUrl).isEqualTo(expectedBrandOrderUrl(brandOrderToken))
    }

    @Test
    @Requirement("SCS-22-2")
    fun `returns PENDING when Shopify to Faire sync is enabled and fulfillments exist but no sync row`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_FULFILLMENT_SYNC_260106, true)
        brandShopifyOrderMatchTestHelper.setUpOrderMatchData(brandsPosTester)
        val shopifyOrderExternalId = getFirstPosOrderExternalId()

        setFulfillmentSyncPreference(FULFILLMENT_SYNC_INTEGRATION_TO_FAIRE)
        insertPosOrderFulfillment()

        val response = getStatus(shopifyOrderExternalId)

        assertThat(response.status).isEqualTo(PosOrderFulfillmentSyncStatus.SYNC_STATUS_PENDING)
        assertThat(response.skipReason).isNull()
        assertThat(response.faireBrandOrderToken).isNull()
        assertThat(response.faireBrandOrderUrl).isNull()
    }

    @Test
    @Requirement("SCS-22-2")
    fun `returns SYNC_NOT_ENABLED when push orders is disabled and Shopify fulfillments exist`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_FULFILLMENT_SYNC_260106, true)
        val brandOrder = brandShopifyOrderMatchTestHelper.setUpOrderMatchData(brandsPosTester)
        val shopifyOrderExternalId = getFirstPosOrderExternalId()
        val brandOrderToken = brandOrder.token!!.toToken<BRAND_ORDER>()

        setFulfillmentSyncPreference(FULFILLMENT_SYNC_INTEGRATION_TO_FAIRE)
        brandsPosTester.togglePushOrderSetting(false)
        insertPosOrderFulfillment()

        val response = getStatus(shopifyOrderExternalId)

        assertThat(response.status).isEqualTo(PosOrderFulfillmentSyncStatus.SYNC_STATUS_SYNC_NOT_ENABLED)
        assertThat(response.skipReason).isNull()
        assertThat(response.faireBrandOrderToken).isEqualTo(brandOrderToken.id)
        assertThat(response.faireBrandOrderUrl).isEqualTo(expectedBrandOrderUrl(brandOrderToken))
    }

    @Test
    @Requirement("SCS-22-2")
    fun `returns PENDING when fulfillment sync is off and no Shopify fulfillments exist`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_FULFILLMENT_SYNC_260106, true)
        brandShopifyOrderMatchTestHelper.setUpOrderMatchData(brandsPosTester)
        val shopifyOrderExternalId = getFirstPosOrderExternalId()

        setFulfillmentSyncPreference(FULFILLMENT_SYNC_OFF)

        val response = getStatus(shopifyOrderExternalId)

        assertThat(response.status).isEqualTo(PosOrderFulfillmentSyncStatus.SYNC_STATUS_PENDING)
        assertThat(response.skipReason).isNull()
        assertThat(response.faireBrandOrderToken).isNull()
        assertThat(response.faireBrandOrderUrl).isNull()
    }

    @Test
    @Requirement("SCS-22-2")
    fun `returns SYNC_NOT_ENABLED when fulfillment sync feature flag is off and Shopify fulfillments exist`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_FULFILLMENT_SYNC_260106, false)
        val brandOrder = brandShopifyOrderMatchTestHelper.setUpOrderMatchData(brandsPosTester)
        val shopifyOrderExternalId = getFirstPosOrderExternalId()
        val brandOrderToken = brandOrder.token!!.toToken<BRAND_ORDER>()

        setFulfillmentSyncPreference(FULFILLMENT_SYNC_INTEGRATION_TO_FAIRE)
        insertPosOrderFulfillment()

        val response = getStatus(shopifyOrderExternalId)

        assertThat(response.status).isEqualTo(PosOrderFulfillmentSyncStatus.SYNC_STATUS_SYNC_NOT_ENABLED)
        assertThat(response.skipReason).isNull()
        assertThat(response.faireBrandOrderToken).isEqualTo(brandOrderToken.id)
        assertThat(response.faireBrandOrderUrl).isEqualTo(expectedBrandOrderUrl(brandOrderToken))
    }

    @Test
    @Requirement("SCS-22-2")
    fun `returns INFO_ONLY with null skip reason when skip reason is null`() {
        val brandOrder = brandShopifyOrderMatchTestHelper.setUpOrderMatchData(brandsPosTester)
        val shopifyOrderExternalId = getFirstPosOrderExternalId()
        val brandOrderToken = brandOrder.token!!.toToken<BRAND_ORDER>()

        insertSyncStatus(
            brandOrderToken = brandOrderToken,
            status = FulfillmentSyncStatus.SKIPPED,
            skipReason = null,
        )

        val response = getStatus(shopifyOrderExternalId)

        assertThat(response.status).isEqualTo(PosOrderFulfillmentSyncStatus.SYNC_STATUS_INFO_ONLY)
        assertThat(response.skipReason).isNull()
        assertThat(response.faireBrandOrderToken).isNotNull()
    }

    @Test
    fun `throws NotFoundException when shopify order belongs to a different brand link`() {
        brandShopifyOrderMatchTestHelper.setUpOrderMatchData(brandsPosTester)
        val shopifyOrderExternalId = getFirstPosOrderExternalId()

        val secondBrandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get()
            .shopifyStoreId("second-brand-shop")
            .completeIntegrationOnboarding()
            .buildBrandTester()

        assertThatThrownBy {
            secondBrandsPosTester.inBrandLinkScope {
                action.getOrderFulfillmentSyncStatus(shopifyOrderExternalId)
            }
        }.isInstanceOf(NotFoundException::class.java)
    }

    @ParameterizedTest
    @EnumSource(FulfillmentSyncStatus::class, names = ["SKIPPED", "ERRORED"])
    @Requirement("SCS-19-3", "SCS-22-2")
    fun `cost needed lists only currently new packages without prefilled costs`(syncStatus: FulfillmentSyncStatus) {
        val order = brandShopifyOrderMatchTestHelper.setUpOrderMatchData(brandsPosTester)
        val orderToken = order.token!!.toToken<BRAND_ORDER>()
        insertFaireBrandShipment(orderToken)
        insertPosOrderFulfillment(trackingNumbers = listOf(EXISTING_TRACKING_CODE, "NEW_VALID", "NEW_INVALID"))
        insertSyncStatus(orderToken, syncStatus, ShopifyFulfillmentSyncSkipReason.SHIPPING_COST_NEEDED)
        val response = getStatus(getFirstPosOrderExternalId())
        with(response) {
            assertThat(status).isEqualTo(PosOrderFulfillmentSyncStatus.SYNC_STATUS_SHIPPING_COST_NEEDED)
            assertThat(brandCurrency).isEqualTo(ProtoCurrencyUnit.USD)
            assertThat(shippingCostNeededShipments.map { it.trackingNumber }).containsExactly("NEW_VALID", "NEW_INVALID")
            assertThat(shippingCostNeededShipments.map { it.carrier }).containsOnly("UPS")
        }
    }

    @Test
    @Requirement("SCS-22-2")
    fun `cost needed does not show a form when portal shipments are replicated`() {
        val order = brandShopifyOrderMatchTestHelper.setUpOrderMatchData(brandsPosTester)
        insertFaireBrandShipment(order.token!!.toToken())
        insertPosOrderFulfillment()
        insertSyncStatus(
            order.token!!.toToken(),
            FulfillmentSyncStatus.SKIPPED,
            ShopifyFulfillmentSyncSkipReason.SHIPPING_COST_NEEDED,
        )
        val response = getStatus(getFirstPosOrderExternalId())
        assertThat(response.status).isEqualTo(PosOrderFulfillmentSyncStatus.SYNC_STATUS_MANUAL_RESOLVED)
        assertThat(response.shippingCostNeededShipments).isEmpty()
    }

    @Test
    @Requirement("SCS-19-3", "SCS-21-2")
    fun `tracking case and whitespace variants produce one cost input`() {
        val order = brandShopifyOrderMatchTestHelper.setUpOrderMatchData(brandsPosTester)

        insertPosOrderFulfillment(
            trackingNumbers = listOf(EXISTING_TRACKING_CODE, " ${EXISTING_TRACKING_CODE.lowercase()} "),
        )
        insertSyncStatus(order.token!!.toToken(), FulfillmentSyncStatus.SKIPPED, ShopifyFulfillmentSyncSkipReason.SHIPPING_COST_NEEDED)
        assertThat(getStatus(getFirstPosOrderExternalId()).shippingCostNeededShipments).hasSize(1)
    }

    @Test
    @Requirement("SCS-22-2", "SCS-24-1")
    fun `cancelled Shopify fulfillments without Faire tracking do not show a submitted state`() {
        val order = brandShopifyOrderMatchTestHelper.setUpOrderMatchData(brandsPosTester)
        insertPosOrderFulfillment(status = PosOrderFulfillmentStatus.CANCELLED)
        insertSyncStatus(order.token!!.toToken(), FulfillmentSyncStatus.SKIPPED, ShopifyFulfillmentSyncSkipReason.SHIPPING_COST_NEEDED)
        val response = getStatus(getFirstPosOrderExternalId())
        with(response) {
            assertThat(status).isEqualTo(PosOrderFulfillmentSyncStatus.SYNC_STATUS_INFO_ONLY)
            assertThat(shippingCostNeededShipments).isEmpty()
        }
    }

    @Test
    @Requirement("SCS-19-3", "SCS-22-2")
    fun `cost needed uses replica currency when Orders is unavailable`() {
        val order = brandShopifyOrderMatchTestHelper.setUpOrderMatchData(brandsPosTester)
        insertPosOrderFulfillment()
        insertSyncStatus(order.token!!.toToken(), FulfillmentSyncStatus.SKIPPED, ShopifyFulfillmentSyncSkipReason.SHIPPING_COST_NEEDED)
        val externalId = getFirstPosOrderExternalId()
        brandFaireInternalClient.getBrandOrderApiFailureException = ApiFailureException(
            ApiFailure(
                requestMethod = "GET",
                requestUrl = "/internal/brand-orders",
                reason = ApiFailureReason.INTERNAL_SERVER_ERROR,
                httpCode = 500,
            ),
        )
        with(getStatus(externalId)) {
            assertThat(status).isEqualTo(PosOrderFulfillmentSyncStatus.SYNC_STATUS_SHIPPING_COST_NEEDED)
            assertThat(brandCurrency).isEqualTo(ProtoCurrencyUnit.USD)
            assertThat(shippingCostNeededShipments.map { it.trackingNumber }).containsExactly(EXISTING_TRACKING_CODE)
        }
    }

    private fun getStatus(shopifyOrderExternalId: String): GetPosOrderFulfillmentSyncStatusResponse =
        brandsPosTester.inBrandLinkScope { action.getOrderFulfillmentSyncStatus(shopifyOrderExternalId) }

    private fun getFirstPosOrderExternalId(): String {
        return transactor.callPrimaryReadOnly { session ->
            val match = session.createYawnCriteria(DbFaireBrandOrderMatchTable).uniqueResult()!!
            match.pos_order?.external_id
                ?: error("No pos_order on match — did setUpOrderMatchData complete CREATE_PERSISTED?")
        }
    }

    private fun insertSyncStatus(
        brandOrderToken: Token<BRAND_ORDER>,
        status: FulfillmentSyncStatus,
        skipReason: ShopifyFulfillmentSyncSkipReason? = null,
    ) {
        transactor.callPrimary { session ->
            val match = session.createYawnCriteria(DbFaireBrandOrderMatchTable)
                .list()
                .first { it.brand_order.token == brandOrderToken }
            session.save(
                DbBrandOrderFulfillmentSyncStatus.create(
                    brandOrderMatchId = match.id,
                    fulfillmentSyncStatus = status,
                    fulfillmentSyncSkipReason = skipReason,
                ),
            )
        }
    }

    private fun insertFaireBrandShipment(brandOrderToken: Token<BRAND_ORDER>) {
        transactor.callPrimary { session ->
            val match = session.createYawnCriteria(DbFaireBrandOrderMatchTable)
                .list()
                .first { it.brand_order.token == brandOrderToken }
            val dbFaireBrandOrder = match.brand_order
            val shipment = DbFaireBrandShipment(
                token = Token.generate<SHIPMENT>(),
                dbBrandOrder = dbFaireBrandOrder,
                trackingCode = EXISTING_TRACKING_CODE,
                provider = "UPS",
            )
            session.save(shipment)
        }
    }

    private fun insertPosOrderFulfillment(
        trackingNumbers: List<String>? = null,
        status: PosOrderFulfillmentStatus = PosOrderFulfillmentStatus.SUCCESS,
    ) {
        transactor.callPrimary { session ->
            val match = session.createYawnCriteria(DbFaireBrandOrderMatchTable).uniqueResult()!!
            val posOrder = match.pos_order ?: error("No pos_order on match")
            val posLink = posOrder.pos_link
            DbPosOrderFulfillment.Factory.create(
                session = session,
                posLink = posLink,
                posOrder = posOrder,
                externalId = "fulfillment-1",
                trackingCompany = "UPS",
                trackingNumber = EXISTING_TRACKING_CODE,
                trackingNumbers = trackingNumbers,
                status = status,
                externalUpdatedAt = clock.currentInstant(),
            )
        }
    }

    private fun setFulfillmentSyncPreference(fulfillmentSyncPreference: FulfillmentSyncPreference) {
        transactor.callPrimary { session ->
            val brandLink = BrandLinkQueries.findActiveByBrandToken(session, brandsPosTester.brandToken)!!
            brandLink.updateFulfillmentSyncPreference(fulfillmentSyncPreference)
            session.update(brandLink)
        }
    }

    private fun expectedBrandOrderUrl(brandOrderToken: Token<BRAND_ORDER>): String {
        return urlFactoryBuilderProvider.get()
            .build(viewOnTheWeb = true)
            .brandOrderPage(brandOrderToken)
            .toString()
    }
}
