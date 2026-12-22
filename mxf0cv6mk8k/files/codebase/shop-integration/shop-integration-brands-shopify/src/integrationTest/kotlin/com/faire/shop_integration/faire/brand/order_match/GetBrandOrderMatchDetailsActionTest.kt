package com.faire.shop_integration.faire.brand.order_match

import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.BrandOrder
import com.faire.retailers.internal_service.InternalBrandOrder
import com.faire.retailers.internal_service.InternalOrderItem
import com.faire.shop_integration.BrandOrderMatchDetail
import com.faire.shop_integration.ShopifyOrderType
import com.faire.shop_integration.faire.brand.BrandShopifyIntegrationTestHelper
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch.SyncState.CREATE_FAILED
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch.SyncState.CREATE_MAYBE_FAILED
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch.SyncState.NOT_READY_FOR_CREATE
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch.SyncState.PRE_SEND
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch.SyncState.START
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.clients.shopify.ShopifyAppLinker
import com.faire.test.shop_integration.isBadRequestContaining
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.assertj.core.api.containsExactly
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_INTEGRATIONS)
internal class GetBrandOrderMatchDetailsActionTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var brandShopifyOrderMatchTestHelper: BrandShopifyOrderMatchTestHelper

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var brandShopifyIntegrationTestHelper: BrandShopifyIntegrationTestHelper

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var shopifyAppLinker: ShopifyAppLinker

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()

        brandsPosTester.togglePushOrderSetting(true)
        clock.advance(1, TimeUnit.MINUTES)
    }

    @Test
    fun `throws error on empty order tokens`() {
        assertThatThrownBy { brandsPosTester.getBrandOrderMatchDetails(listOf()) }
            .isBadRequestContaining("brand_order_tokens is required")
    }

    @Test
    fun `get match details in START state`() {
        val brandOrderToken = brandShopifyOrderMatchTestHelper.setUpOrderMatchData(brandsPosTester, START).token!!

        val orderMatchDetails = brandsPosTester.getBrandOrderMatchDetails(listOf(brandOrderToken))
        assertThat(orderMatchDetails).containsExactly(
            brandOrderToken
                to
                BrandOrderMatchDetail(
                    brand_order_token = brandOrderToken,
                    synced_to_faire_sync_at = clock.currentInstant().toEpochMilli(),
                    sync_state = BrandOrderMatchDetail.SyncState.PENDING,
                ),
        )
    }

    @Test
    fun `get match details in NOT_READY_FOR_CREATE state`() {
        val brandOrderToken = brandShopifyOrderMatchTestHelper.setUpOrderMatchData(brandsPosTester, NOT_READY_FOR_CREATE)
            .token!!

        val orderMatchDetails = brandsPosTester.getBrandOrderMatchDetails(listOf(brandOrderToken))
        assertThat(orderMatchDetails).containsExactly(
            brandOrderToken
                to
                BrandOrderMatchDetail(
                    brand_order_token = brandOrderToken,
                    synced_to_faire_sync_at = clock.currentInstant().toEpochMilli(),
                    sync_state = BrandOrderMatchDetail.SyncState.CAN_NOT_PUSH,
                    error_message = "Cannot convert $brandOrderToken - Total price must be non-negative",
                    error_reason = BrandOrderMatchDetail.ErrorReason.MISSING_OPTION_MATCH,
                ),
        )
        assertThat(TestErrorAppender.removeMessagesContaining("Total price after discounts must be non-negative")).isTrue()
    }

    @Test
    fun `get match details in PRE_SEND state`() {
        val brandOrderToken = brandShopifyOrderMatchTestHelper.setUpFailedOrderMatchData(brandsPosTester, PRE_SEND)
            .token!!

        val orderMatchDetails = brandsPosTester.getBrandOrderMatchDetails(listOf(brandOrderToken))
        assertThat(orderMatchDetails).containsExactly(
            brandOrderToken
                to
                BrandOrderMatchDetail(
                    brand_order_token = brandOrderToken,
                    synced_to_faire_sync_at = clock.currentInstant().toEpochMilli(),
                    sync_state = BrandOrderMatchDetail.SyncState.PENDING,
                ),
        )
    }

    @Test
    fun `get match details in CREATE_MAYBE_FAILED state`() {
        val brandOrderToken = brandShopifyOrderMatchTestHelper.setUpFailedOrderMatchData(
            brandsPosTester,
            CREATE_MAYBE_FAILED,
        ).token!!

        val orderMatchDetails = brandsPosTester.getBrandOrderMatchDetails(listOf(brandOrderToken))
        assertThat(orderMatchDetails).containsExactly(
            brandOrderToken
                to
                BrandOrderMatchDetail(
                    brand_order_token = brandOrderToken,
                    synced_to_faire_sync_at = clock.currentInstant().toEpochMilli(),
                    sync_state = BrandOrderMatchDetail.SyncState.PENDING,
                ),
        )
    }

    @Test
    fun `get match details in CREATE_FAILED state`() {
        val brandOrderToken = brandShopifyOrderMatchTestHelper.setUpFailedOrderMatchData(
            brandsPosTester,
            CREATE_FAILED,
        ).token!!

        val orderMatchDetails = brandsPosTester.getBrandOrderMatchDetails(listOf(brandOrderToken))
        assertThat(orderMatchDetails).containsExactly(
            brandOrderToken
                to
                BrandOrderMatchDetail(
                    brand_order_token = brandOrderToken,
                    synced_to_faire_sync_at = clock.currentInstant().toEpochMilli(),
                    sync_state = BrandOrderMatchDetail.SyncState.FAILED,
                    error_reason = BrandOrderMatchDetail.ErrorReason.API_FAILURE,
                ),
        )
    }

    @Test
    fun `get match details in CANCELLED state`() {
        val brandOrderToken = brandShopifyOrderMatchTestHelper.setUpOrderMatchData(brandsPosTester, START).token!!

        transactor.callPrimary { session ->
            val dbMatch = session.withoutIndexChecking {
                session.createYawnCriteria(DbFaireBrandOrderMatchTable).list().single()
            }
            dbMatch.syncStateManager.cancel()
            session.save(dbMatch)
        }

        val orderMatchDetails = brandsPosTester.getBrandOrderMatchDetails(listOf(brandOrderToken))
        assertThat(orderMatchDetails).containsExactly(
            brandOrderToken
                to
                BrandOrderMatchDetail(
                    brand_order_token = brandOrderToken,
                    synced_to_faire_sync_at = clock.currentInstant().toEpochMilli(),
                    sync_state = BrandOrderMatchDetail.SyncState.CANCELLED,
                ),
        )
    }

    @Test
    fun `get match details in CREATE_PERSISTED state`() {
        val brandOrderToken = brandShopifyOrderMatchTestHelper.setUpOrderMatchData(brandsPosTester).token!!

        val orderMatchDetails = brandsPosTester.getBrandOrderMatchDetails(listOf(brandOrderToken))
        assertThat(orderMatchDetails).containsExactly(
            brandOrderToken
                to
                BrandOrderMatchDetail(
                    brand_order_token = brandOrderToken,
                    integration_order_id = "1",
                    integration_order_url = "https://pos-merchant-id.myshopify.com/admin/orders/1",
                    synced_to_faire_sync_at = clock.currentInstant().toEpochMilli(),
                    synced_to_integration_at = clock.currentInstant().toEpochMilli(),
                    sync_state = BrandOrderMatchDetail.SyncState.SUCCESS,
                    shopify_order_type = ShopifyOrderType.REGULAR,
                ),
        )
    }

    @Test
    fun `get match details for unaccepted order`() {
        val faireProduct = brandShopifyIntegrationTestHelper.seedFaireProduct(brandsPosTester.brandToken)
        val brandOrderToken = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = listOf(
                    InternalOrderItem(
                        productToken = faireProduct.token,
                        productOptionToken = faireProduct.options[0].token,
                        quantity = 42,
                        brandPriceCents = 420,
                    ),
                ),
                state = BrandOrder.State.NEW,
            ),
        ).token!!
        brandsPosTester.runFaireBrandPullTasks()

        brandsPosTester.togglePushOrderSetting(true) // With the setting ON, should return sync state UNACCEPTED
        assertThat(brandsPosTester.getBrandOrderMatchDetails(listOf(brandOrderToken))).containsExactly(
            brandOrderToken
                to
                BrandOrderMatchDetail(
                    brand_order_token = brandOrderToken,
                    synced_to_faire_sync_at = clock.currentInstant().toEpochMilli(),
                    sync_state = BrandOrderMatchDetail.SyncState.UNACCEPTED,
                ),
        )

        brandsPosTester.togglePushOrderSetting(false) // With the setting OFF, should return sync state WONT_AUTO_CREATE
        assertThat(brandsPosTester.getBrandOrderMatchDetails(listOf(brandOrderToken))).containsExactly(
            brandOrderToken
                to
                BrandOrderMatchDetail(
                    brand_order_token = brandOrderToken,
                    synced_to_faire_sync_at = clock.currentInstant().toEpochMilli(),
                    sync_state = BrandOrderMatchDetail.SyncState.WONT_AUTO_CREATE,
                    wontAutoCreateReason = BrandOrderMatchDetail.WontAutoCreateReason.ORDER_PUSH_DISABLED,
                ),
        )
    }

    @Test
    fun `BACKORDERED orders should be in UNACCEPTED sync state`() {
        val faireProduct = brandShopifyIntegrationTestHelper.seedFaireProduct(brandsPosTester.brandToken)
        val brandOrderToken = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = listOf(
                    InternalOrderItem(
                        productToken = faireProduct.token,
                        productOptionToken = faireProduct.options[0].token,
                        quantity = 42,
                        brandPriceCents = 420,
                    ),
                ),
                state = BrandOrder.State.BACKORDERED,
            ),
        ).token!!
        brandsPosTester.runFaireBrandPullTasks()

        brandsPosTester.togglePushOrderSetting(true) // With the setting ON, should return sync state UNACCEPTED
        assertThat(brandsPosTester.getBrandOrderMatchDetails(listOf(brandOrderToken))).containsExactly(
            brandOrderToken
                to
                BrandOrderMatchDetail(
                    brand_order_token = brandOrderToken,
                    synced_to_faire_sync_at = clock.currentInstant().toEpochMilli(),
                    sync_state = BrandOrderMatchDetail.SyncState.UNACCEPTED,
                ),
        )
    }

    @Test
    fun `get match details for orders in post-PROCESSING states`() {
        val brandOrderTokens = mutableListOf<String>()
        val faireProduct = brandShopifyIntegrationTestHelper.seedFaireProduct(brandsPosTester.brandToken)
        val statesToExclude = setOf(
            BrandOrder.State.NEW,
            BrandOrder.State.BRAND_CONTACTED,
            BrandOrder.State.PROCESSING,
            BrandOrder.State.WAITING_ON_REVIEW,
            BrandOrder.State.BACKORDERED,
            BrandOrder.State.PENDING_RETAILER_CONFIRMATION,
            BrandOrder.State.PENDING_RETAILER_SHIPPING_COST_ADJUSTMENT_CONFIRMATION,
            BrandOrder.State.WAITING_ON_RELEASE,
        )
        for (orderState in BrandOrder.State.entries.toSet() - statesToExclude) {
            brandOrderTokens.add(
                brandFaireInternalClient.createOrderWithDefaults(
                    InternalBrandOrder(
                        items = listOf(
                            InternalOrderItem(
                                productToken = faireProduct.token,
                                productOptionToken = faireProduct.options[0].token,
                                quantity = 42,
                                brandPriceCents = 420,
                            ),
                        ),
                        state = orderState,
                        processingAt = clock.currentTimeMillis(),
                    ),
                ).token!!,
            )
        }
        brandsPosTester.runFaireBrandPullTasks()

        with(brandsPosTester.getBrandOrderMatchDetails(brandOrderTokens)) {
            assertThat(keys).containsExactlyInAnyOrderElementsOf(brandOrderTokens)
            assertThat(values.mapToSet { it.sync_state })
                .containsExactlyInAnyOrder(BrandOrderMatchDetail.SyncState.PENDING)
        }
    }

    @Test
    fun `get match details for order accepted by brand with push orders setting turned OFF`() {
        brandsPosTester.togglePushOrderSetting(false)
        clock.advance(1, TimeUnit.DAYS)

        val faireProduct = brandShopifyIntegrationTestHelper.seedFaireProduct(brandsPosTester.brandToken)
        val brandOrderToken = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = listOf(
                    InternalOrderItem(
                        productToken = faireProduct.token,
                        productOptionToken = faireProduct.options[0].token,
                        quantity = 42,
                        brandPriceCents = 420,
                    ),
                ),
                state = BrandOrder.State.PROCESSING,
                processingAt = clock.currentInstant().toEpochMilli(),
            ),
        ).token!!
        brandsPosTester.runFaireBrandPullTasks()
        val orderPulledAt = clock.currentInstant()

        clock.advance(1, TimeUnit.DAYS)
        brandsPosTester.togglePushOrderSetting(true)

        val orderMatchDetails = brandsPosTester.getBrandOrderMatchDetails(listOf(brandOrderToken))
        assertThat(orderMatchDetails).containsExactly(
            brandOrderToken
                to
                BrandOrderMatchDetail(
                    brand_order_token = brandOrderToken,
                    synced_to_faire_sync_at = orderPulledAt.toEpochMilli(),
                    sync_state = BrandOrderMatchDetail.SyncState.WONT_AUTO_CREATE,
                    wontAutoCreateReason = BrandOrderMatchDetail.WontAutoCreateReason.ORDER_PUSH_ENABLED_AFTER_ORDER_PROCESSED,
                ),
        )
    }

    @Test
    fun `get match details with some found and some not found`() {
        val brandOrderToken = brandShopifyOrderMatchTestHelper.setUpOrderMatchData(brandsPosTester).token!!
        val orderMatchDetails = brandsPosTester.getBrandOrderMatchDetails(listOf(brandOrderToken, "bo_not_found"))
        assertThat(orderMatchDetails).containsExactly(
            brandOrderToken
                to
                BrandOrderMatchDetail(
                    brand_order_token = brandOrderToken,
                    integration_order_id = "1",
                    integration_order_url = "https://pos-merchant-id.myshopify.com/admin/orders/1",
                    synced_to_faire_sync_at = clock.currentInstant().toEpochMilli(),
                    synced_to_integration_at = clock.currentInstant().toEpochMilli(),
                    sync_state = BrandOrderMatchDetail.SyncState.SUCCESS,
                    shopify_order_type = ShopifyOrderType.REGULAR,
                ),
            // No entry for "bo_not_found"
        )
    }

    @Test
    fun `get match details when push order is disabled`() {
        brandsPosTester.togglePushOrderSetting(false)
        val faireProduct = brandShopifyIntegrationTestHelper.seedFaireProduct(brandsPosTester.brandToken)
        val brandOrderToken = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = listOf(
                    InternalOrderItem(
                        productToken = faireProduct.token,
                        productOptionToken = faireProduct.options[0].token,
                        quantity = 42,
                        brandPriceCents = 420,
                    ),
                ),
                state = BrandOrder.State.PROCESSING,
                processingAt = clock.currentTimeMillis(),
            ),
        ).token!!
        brandsPosTester.runFaireBrandPullTasks()

        // with push order never having turned on, it should return WONT_AUTO_CREATE
        assertThat(brandsPosTester.getBrandOrderMatchDetails(listOf(brandOrderToken))).containsExactly(
            brandOrderToken
                to
                BrandOrderMatchDetail(
                    brand_order_token = brandOrderToken,
                    synced_to_faire_sync_at = clock.currentInstant().toEpochMilli(),
                    sync_state = BrandOrderMatchDetail.SyncState.WONT_AUTO_CREATE,
                    wontAutoCreateReason = BrandOrderMatchDetail.WontAutoCreateReason.ORDER_PUSH_DISABLED,
                ),
        )
    }

    @Test
    fun `get match details in START state after processing after linking to new Shopify store`() {
        val brandOrderToken = brandShopifyOrderMatchTestHelper
            .setUpOrderMatchData(brandsPosTester, START)
            .token!!
        clock.advance(1, TimeUnit.DAYS)
        brandsPosTester.unlinkPos()
        val newShopifyStore = "shopify-store-2"
        shopifyAppLinker.installSalesChannelApp(
            shopifyStoreId = newShopifyStore,
        )
        shopifyAppLinker.linkToShopifySaleChannelApp(brandsPosTester.brandToken, newShopifyStore)
        brandsPosTester.togglePushOrderSetting(true)
        brandFaireInternalClient.moveOrderToProcessing(
            brandFaireInternalClient.getBrandOrdersForBrandWithCursor(
                requestedLimit = 50,
                cursorString = null,
                brandToken = brandsPosTester.brandToken,
                updatedAtMin = null,
                createdAtMin = null,
                brandContactedAtMin = null,
            ).brandOrders.first(),
        )
        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()

        val orderMatchDetails = brandsPosTester.getBrandOrderMatchDetails(listOf(brandOrderToken))
        assertThat(orderMatchDetails).containsExactly(
            brandOrderToken
                to
                BrandOrderMatchDetail(
                    brand_order_token = brandOrderToken,
                    synced_to_faire_sync_at = clock.currentInstant().toEpochMilli(),
                    sync_state = BrandOrderMatchDetail.SyncState.WONT_AUTO_CREATE,
                    wontAutoCreateReason = BrandOrderMatchDetail.WontAutoCreateReason.ORDER_PUSH_ENABLED_AFTER_ORDER_PROCESSED,
                ),
        )
    }

    @Test
    fun `Orders accepted more than 30 days ago should be WONT_AUTO_CREATE`() {
        val startTime = clock.currentInstant()
        val faireProduct = brandShopifyIntegrationTestHelper.seedFaireProduct(brandsPosTester.brandToken)

        clock.advance(45, TimeUnit.DAYS)
        val brandOrderToken = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = listOf(
                    InternalOrderItem(
                        productToken = faireProduct.token,
                        productOptionToken = faireProduct.options[0].token,
                        quantity = 42,
                        brandPriceCents = 420,
                    ),
                ),
                state = BrandOrder.State.PROCESSING,
                processingAt = startTime.toEpochMilli(),
            ),
        ).token!!
        brandsPosTester.runFaireBrandPullTasks()

        assertThat(brandsPosTester.getBrandOrderMatchDetails(listOf(brandOrderToken))).containsExactly(
            brandOrderToken
                to
                BrandOrderMatchDetail(
                    brand_order_token = brandOrderToken,
                    synced_to_faire_sync_at = clock.currentInstant().toEpochMilli(),
                    sync_state = BrandOrderMatchDetail.SyncState.WONT_AUTO_CREATE,
                    wontAutoCreateReason = BrandOrderMatchDetail.WontAutoCreateReason.ORDER_PROCESSED_BEFORE_THRESHOLD,
                ),
        )
    }

    @Test
    fun `wont create reason is LINKED_AFTER_ORDER_PROCESSED if order accepted before pos linked`() {
        brandsPosTester.unlinkPos()

        val faireProduct = brandShopifyIntegrationTestHelper.seedFaireProduct(brandsPosTester.brandToken)
        val brandOrderToken = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = listOf(
                    InternalOrderItem(
                        productToken = faireProduct.token,
                        productOptionToken = faireProduct.options[0].token,
                        quantity = 42,
                        brandPriceCents = 420,
                    ),
                ),
                state = BrandOrder.State.PROCESSING,
                processingAt = clock.currentInstant().toEpochMilli(),
            ),
        ).token!!

        clock.advance(1, TimeUnit.DAYS)

        // relinking uses previous sync settings, so order sync is on
        shopifyAppLinker.installSalesChannelApp(
            shopifyStoreId = brandsPosTester.posMerchantId,
        )
        shopifyAppLinker.linkToShopifySaleChannelApp(
            brandToken = brandsPosTester.brandToken,
            shopifyStoreId = brandsPosTester.posMerchantId,
        )

        clock.advance(1, TimeUnit.DAYS)
        brandsPosTester.runFaireBrandPullTasks()

        val orderMatchDetails = brandsPosTester.getBrandOrderMatchDetails(listOf(brandOrderToken))
        assertThat(orderMatchDetails[brandOrderToken]).isEqualTo(
            BrandOrderMatchDetail(
                brand_order_token = brandOrderToken,
                synced_to_faire_sync_at = clock.currentInstant().toEpochMilli(),
                sync_state = BrandOrderMatchDetail.SyncState.WONT_AUTO_CREATE,
                wontAutoCreateReason = BrandOrderMatchDetail.WontAutoCreateReason.LINKED_AFTER_ORDER_PROCESSED,
            ),
        )
    }
}
