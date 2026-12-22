package com.faire.shop_integration.faire.brand.order_match

import com.faire.common.test.ResettableFake
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.ProductBuilder
import com.faire.proto.data.BrandOrder
import com.faire.proto.data.BrandOrderFulfillmentState
import com.faire.retailers.internal_service.InternalBrandOrder
import com.faire.retailers.internal_service.InternalOrderItem
import com.faire.shop_integration.client.ApiFailureReason
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch.SyncState.CREATE_FAILED
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch.SyncState.CREATE_MAYBE_FAILED
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch.SyncState.CREATE_PERSISTED
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch.SyncState.NOT_READY_FOR_CREATE
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch.SyncState.PRE_SEND
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch.SyncState.START
import com.faire.shop_integration.link.brand.sync.shopify.brandorder.ShopifyBrandOrderPusherTask
import com.faire.tasks.TestTaskRunner
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.clients.faire.configureIndexedFaireProduct
import com.faire.test.shop_integration.clients.shopify.TestShopifyProductFactory
import com.faire.test.shop_integration.integration.ShopifyIntegrationTester
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

private val FAILURE_STATES = setOf(PRE_SEND, CREATE_MAYBE_FAILED, CREATE_FAILED)
private val BRAND_ORDER_SHIPPED_STATES = setOf(BrandOrder.State.SHIPPED, BrandOrder.State.DELIVERED)

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_SYNC)
internal class BrandShopifyOrderMatchTestHelper @Inject internal constructor(
    private val brandFaireInternalClient: FakeBrandFaireInternalClient,
    private val clock: TestClock,
    private val shopifyIntegrationTester: ShopifyIntegrationTester,
    private val transactor: Transactor,
    private val taskRunner: TestTaskRunner,
    private val productBuilderProvider: Provider<ProductBuilder>,
) : ResettableFake {
    private val currentProductId = AtomicInteger(1)

    override fun reset() {
        currentProductId.set(1)
    }

    fun setUpFailedOrderMatchData(
        brandsPosTester: BrandsPosTester,
        syncState: DbFaireBrandOrderMatch.SyncState,
        failureReason: ApiFailureReason = ApiFailureReason.RATE_LIMITED,
    ): InternalBrandOrder {
        require(syncState in FAILURE_STATES)
        return setUpOrderMatchDataInternal(
            brandsPosTester = brandsPosTester,
            syncState = syncState,
            orderState = BrandOrder.State.PROCESSING,
            failureReason = failureReason,
            numberOfOrderItems = 1,
        )
    }

    fun setUpOrderMatchData(
        brandsPosTester: BrandsPosTester,
        syncState: DbFaireBrandOrderMatch.SyncState = CREATE_PERSISTED,
        orderState: BrandOrder.State = BrandOrder.State.PROCESSING,
        numberOfOrderItems: Int = 1,
    ): InternalBrandOrder {
        require(syncState !in FAILURE_STATES)
        return setUpOrderMatchDataInternal(
            brandsPosTester = brandsPosTester,
            syncState = syncState,
            orderState = orderState,
            failureReason = null,
            numberOfOrderItems = numberOfOrderItems,
        )
    }

    private fun setUpOrderMatchDataInternal(
        brandsPosTester: BrandsPosTester,
        syncState: DbFaireBrandOrderMatch.SyncState,
        orderState: BrandOrder.State,
        failureReason: ApiFailureReason?,
        numberOfOrderItems: Int,
    ): InternalBrandOrder {
        val shopifyClient = brandsPosTester.getShopifyClient()
        clock.advance(1, TimeUnit.DAYS)
        shopifyClient.createOrderErrorResult = failureReason

        val faireProducts = List(numberOfOrderItems) {
            productBuilderProvider.get()
                .configureIndexedFaireProduct(productIndex = currentProductId.getAndIncrement())
                .build(brandsPosTester.brandToken)
        }

        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()

        // Create shopify product and variant
        val shopifyProducts = List(numberOfOrderItems) {
            shopifyClient.addProduct(
                TestShopifyProductFactory.buildShopifyProduct(
                    productIndex = currentProductId.getAndIncrement(),
                ),
            )
        }

        clock.advance(2, TimeUnit.HOURS)
        shopifyIntegrationTester.runPullTasks()

        // Create option match
        for ((faireProduct, shopifyProduct) in faireProducts zip shopifyProducts) {
            brandsPosTester.matchSingle(
                faireProduct.options.single().token!!.toToken(),
                shopifyProduct.variants.single().id!!.toString(),

                releaseConflictingMatches = true,
            )
        }

        val fulfillmentState = if (orderState in BRAND_ORDER_SHIPPED_STATES) {
            BrandOrderFulfillmentState.FULFILLED
        } else {
            BrandOrderFulfillmentState.UNFULFILLED
        }

        // Having a negative price makes the order sync state to be NOT_READY_FOR_CREATE
        val priceMultiplier = if (syncState == NOT_READY_FOR_CREATE) -1L else 1L

        val items = List(numberOfOrderItems) { index ->
            val token = if (index == 0) { "oi_default" } else { "oi_default$index" }
            val sku = if (index == 0) { "default-sku" } else { "default-sku$index" }
            InternalOrderItem(
                token = token,
                productToken = faireProducts[index].token,
                productName = faireProducts[index].name,
                productOptionToken = faireProducts[index].options[0].token,
                productOptionName = faireProducts[index].options[0].name,
                quantity = 42,
                brandPriceCents = 420 * priceMultiplier,
                sku = sku,
                includesTester = true,
                testerPriceCents = 420_00 * priceMultiplier,
            )
        }

        // Create Faire brand order
        val order = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                retailerToken = "r_defaulttoken",
                retailerName = "Best company ever!",
                state = orderState,
                fulfillmentState = fulfillmentState,
                processingAt = clock.currentTimeMillis(),
                expectedShipDate = clock.currentTimeMillis(),
                items = items,
            ),
        )
        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()

        if (syncState != START) {
            taskRunner.runTask<ShopifyBrandOrderPusherTask>()
        }

        if (syncState == CREATE_FAILED) {
            transactor.callPrimary { session ->
                session.withoutIndexChecking {
                    session.createYawnCriteria(DbFaireBrandOrderMatchTable).list().map { dbBrandOrderMatch ->
                        dbBrandOrderMatch.syncStateManager.createFailed()
                        session.save(dbBrandOrderMatch)
                    }
                }
            }
        }

        return order
    }
}
