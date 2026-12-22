// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.products.inventory

import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.InternalMoveProductOptionsToMultiLocationInventoryRequest
import com.faire.catalogs.proto.InternalMoveProductOptionsToMultiLocationInventoryRequest.OptionMove
import com.faire.catalogs.proto.UpdateProductRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.http.executeCatching
import com.faire.core.jobqueue.JobLocker
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.fieldmask.MessageWithUpdateMaskBuilder
import com.faire.orders.DbOrderItemTable
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.product.ProductCreationSource
import com.faire.product.ProductQueries
import com.faire.product.fulfillment.BackendProductOptionFulfillmentStrategyQueries
import com.faire.products.inventory.committed_inventory.UnfulfilledOrderItemRestrictions
import com.faire.products.inventory.metrics.FulfilledByFaireMultiLocationProductMetric
import com.faire.products.inventory.metrics.FulfilledByFaireMultiLocationProductMetric.ProductResult
import com.faire.proto.data.BrandOrder.FulfilledBy
import com.faire.proto.product.BrandProductUpdate
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE_MULTI_LOCATION
import com.faire.shipping.client.fulfillment.ShippingServiceFulfillmentClient
import com.faire.shipping.proto.PauseInventorySyncRpcRequest
import com.faire.shipping.proto.ResumeInventorySyncRpcRequest
import com.faire.yawn.project.YawnProjections
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.FULFILLED_BY_FAIRE)

private const val PRODUCT_PAGE_SIZE = 100

@Singleton
internal class FulfilledByFaireMultiLocationProductMigrator @Inject constructor(
    private val transactor: Transactor,
    private val inventoryServiceRouter: BackendInventoryServiceRouter,
    private val catalogsServiceClient: CatalogsServiceClient,
    private val catalogsRPCServiceClient: CatalogsRPCServiceClient,
    private val shippingServiceFulfillmentClient: ShippingServiceFulfillmentClient,
) {
    fun migrateBrand(
        brandToken: Token<BRAND>,
        brandLocationToken: Token<INVENTORY_LOCATION>,
        dryRun: Boolean,
        lockRefresher: JobLocker.LockRefresher,
    ) {
        if (!dryRun) {
            shippingServiceFulfillmentClient.pauseInventorySync(PauseInventorySyncRpcRequest(brandToken = brandToken.id))
        }
        val optionCountsByRule = mutableMapOf<OptionRule, Int>()
        var productsUpdatedCount = 0
        val failedProductTokens = mutableListOf<Token<PRODUCT>>()
        var page = 1
        do {
            val productTokens = transactor.callPrimaryReadOnly { session ->
                ProductQueries.getPaginatedProductTokensByBrandToken(
                    session = session,
                    brandToken = brandToken,
                    includeDeleted = false,
                    page = page,
                    limit = PRODUCT_PAGE_SIZE,
                )
            }
            for (productToken in productTokens) {
                lockRefresher.refreshLockOrThrow()
                try {
                    val appliedPlan = migrateProduct(
                        brandToken = brandToken,
                        productToken = productToken,
                        brandLocationToken = brandLocationToken,
                        dryRun = dryRun,
                    )
                    appliedPlan.optionCountsByRule.forEach { (rule, count) ->
                        optionCountsByRule.merge(rule, count, Int::plus)
                    }
                    val productResult = if (appliedPlan.hasWrites) {
                        productsUpdatedCount++
                        ProductResult.UPDATED
                    } else {
                        ProductResult.UNCHANGED
                    }
                    FulfilledByFaireMultiLocationProductMetric.increment(productResult, dryRun)
                } catch (e: Exception) {
                    logger.error(
                        e,
                        "Failed to move product to multi-location inventory",
                        mapOf(
                            LogMetadataKeys.BRAND_TOKEN to brandToken.id,
                            LogMetadataKeys.PRODUCT_TOKEN to productToken.id,
                        ),
                    )
                    failedProductTokens += productToken
                    FulfilledByFaireMultiLocationProductMetric.increment(ProductResult.FAILED, dryRun)
                }
            }
            page++
        } while (productTokens.size >= PRODUCT_PAGE_SIZE)

        logger.info(
            "Moved brand's products to multi-location inventory",
            mapOf(LogMetadataKeys.BRAND_TOKEN to brandToken.id) + CustomLogDetails.metadata(
                "dryRun" to dryRun,
                "optionCountsByRule" to optionCountsByRule,
                "productsUpdatedCount" to productsUpdatedCount,
                "failedProductTokens" to failedProductTokens,
            ),
        )
        check(failedProductTokens.isEmpty()) {
            "Failed to move ${failedProductTokens.size} products of $brandToken to multi-location inventory"
        }
        if (!dryRun) {
            shippingServiceFulfillmentClient.resumeInventorySync(ResumeInventorySyncRpcRequest(brandToken = brandToken.id))
        }
    }

    private fun migrateProduct(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        brandLocationToken: Token<INVENTORY_LOCATION>,
        dryRun: Boolean,
    ): ProductMigrationPlan {
        val plan = transactor.callPrimaryReadOnly { session ->
            readPlan(session, brandToken, productToken, brandLocationToken)
        }

        if (dryRun) {
            logger.info(
                "Resolved multi-location move for product",
                mapOf(
                    LogMetadataKeys.BRAND_TOKEN to brandToken.id,
                    LogMetadataKeys.PRODUCT_TOKEN to productToken.id,
                ) + CustomLogDetails.metadata("plan" to plan),
            )
            return plan
        }
        if (!plan.hasWrites) {
            return plan
        }

        if (plan.optionMoves.isNotEmpty()) {
            // Temporary catalogs RPC that exists only for this backfill; delete it in catalogs alongside this class.
            catalogsRPCServiceClient.InternalMoveProductOptionsToMultiLocationInventory().executeCatching(
                InternalMoveProductOptionsToMultiLocationInventoryRequest(
                    productToken = productToken.id,
                    optionMoves = plan.optionMoves,
                ),
            ).getOrThrow()
        }
        if (plan.turnOffContinueSelling) {
            turnOffContinueSelling(brandToken, productToken)
        }
        return plan
    }

    /**
     * Reads one product and applies the multi-location backfill table to it.
     *
     * Before the swap, the warehouse sync keeps the warehouse count on the BRAND location of every
     * FULFILLED_BY_FAIRE option, so that count is what moves to the FAIRE location.
     * Catalogs writes both locations and the new strategy in one transaction, so an option is either fully
     * moved, and skipped from then on, or not moved at all and read again from the BRAND location.
     *
     * | Product          | Continue selling | Option         | FAIRE on-hand   | BRAND on-hand  | Continue selling after |
     * |------------------|------------------|----------------|-----------------|----------------|------------------------|
     * | All FbF          | On               | FbF            | warehouse count | Untracked      | Off                    |
     * | All FbF          | Off              | FbF            | warehouse count | open FbB units | Off                    |
     * | All FbB          | On               | FbB            | 0               | unchanged      | On                     |
     * | All FbB          | Off              | FbB            | 0               | unchanged      | Off                    |
     * | Mixed            | On               | FbF            | warehouse count | Untracked      | Off                    |
     * | Mixed            | On               | FbB            | 0               | unchanged      | Off                    |
     * | Mixed            | Off              | FbF            | warehouse count | open FbB units | Off                    |
     * | Mixed            | Off              | FbB            | 0               | unchanged      | Off                    |
     *
     * A stopped-selling FbF option keeps on the BRAND location the units its open FbB orders hold, because the
     * brand ships those orders from its own stock; once they ship, the BRAND location lands at 0 instead of below.
     *
     * Each option's on-hand depends only on its own strategy and the product's continue selling flag.
     * Whether the product is all FbF, all FbB or mixed only decides continue selling: it is turned off
     * when it was on, the product has at least one FbF option, and this run moves at least one of its options.
     *
     * Options already on FULFILLED_BY_FAIRE_MULTI_LOCATION were swapped by an earlier run or by the
     * warehouse sync, so they are left untouched but still count as FbF for the product. A product whose
     * options were all moved already is left untouched, continue selling included.
     */
    private fun readPlan(
        session: ReadSession,
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        brandLocationToken: Token<INVENTORY_LOCATION>,
    ): ProductMigrationPlan {
        val dbProduct = checkNotNull(
            ProductQueries.singleOrNullByTokenForBrand(
                session = session,
                productToken = productToken,
                brandToken = brandToken,
                includeDeleted = false,
            ),
        ) { "Product $productToken of $brandToken not found" }
        val optionTokens = dbProduct.getNonDeletedOptions().map { it.token }
        val strategyByOptionToken = BackendProductOptionFulfillmentStrategyQueries
            .findStrategyByOptionTokens(session, optionTokens)
        val brandLocationQuantitiesByOptionToken = inventoryServiceRouter.getQuantitiesInSession(
            session = session,
            productOptionTokens = optionTokens.toSet(),
            inventoryLocationToken = brandLocationToken,
        )
        val openBrandOrderUnitsByOptionToken = findOpenBrandOrderUnits(session, brandToken, optionTokens)

        val allowSalesWhenOutOfStock = dbProduct.brandAvailability.allowSalesWhenOutOfStock
        val options = optionTokens.map { optionToken ->
            OptionState(
                productOptionToken = optionToken,
                fulfillmentStrategy = strategyByOptionToken[optionToken],
                brandLocationOnHand = brandLocationQuantitiesByOptionToken[optionToken]?.onHand,
                openBrandOrderUnits = openBrandOrderUnitsByOptionToken[optionToken] ?: 0L,
            )
        }
        val ruleByOption = options.associateWith { resolveRule(it, allowSalesWhenOutOfStock) }
        val optionsToMove = ruleByOption.filterValues { it != OptionRule.ALREADY_MULTI_LOCATION }

        return ProductMigrationPlan(
            optionMoves = optionsToMove.map { (option, rule) ->
                OptionMove(
                    productOptionToken = option.productOptionToken.id,
                    faireLocationOnHand = if (rule == OptionRule.FULFILLED_BY_BRAND) {
                        InventoryQuantity.Quantity.Zero
                    } else {
                        faireCount(option)
                    }.toProto(),
                    brandLocationOnHand = when (rule) {
                        OptionRule.FULFILLED_BY_FAIRE_CONTINUE_SELLING -> InventoryQuantity.Untracked
                        OptionRule.FULFILLED_BY_FAIRE_STOP_SELLING -> InventoryQuantity.Quantity(option.openBrandOrderUnits)
                        OptionRule.FULFILLED_BY_BRAND, OptionRule.ALREADY_MULTI_LOCATION -> null
                    }?.toProto(),
                )
            },
            turnOffContinueSelling = allowSalesWhenOutOfStock &&
                optionsToMove.isNotEmpty() &&
                options.any { it.isFulfilledByFaire() },
            optionCountsByRule = ruleByOption.values.groupingBy { it }.eachCount(),
        )
    }

    private fun findOpenBrandOrderUnits(
        session: ReadSession,
        brandToken: Token<BRAND>,
        optionTokens: List<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, Long> {
        if (optionTokens.isEmpty()) {
            return mapOf()
        }
        return session.createYawnProjectedCriteria(DbOrderItemTable) { orderItems ->
            val brandOrders = UnfulfilledOrderItemRestrictions.addUnfulfilledOrderItemRestrictions(this, orderItems)
            addEq(brandOrders.brandToken, brandToken)
            addEq(brandOrders.fulfilledBy, FulfilledBy.BRAND)
            addIn(orderItems.productOptionToken, optionTokens)
            project(
                YawnProjections.pair(
                    YawnProjections.groupBy(orderItems.productOptionToken),
                    YawnProjections.sum(orderItems.quantity),
                ),
            )
        }.list().associate { (optionToken, units) -> optionToken to units }
    }

    private fun resolveRule(option: OptionState, allowSalesWhenOutOfStock: Boolean): OptionRule {
        return when {
            option.fulfillmentStrategy == FULFILLED_BY_FAIRE_MULTI_LOCATION -> OptionRule.ALREADY_MULTI_LOCATION
            option.fulfillmentStrategy != FULFILLED_BY_FAIRE -> OptionRule.FULFILLED_BY_BRAND
            allowSalesWhenOutOfStock -> OptionRule.FULFILLED_BY_FAIRE_CONTINUE_SELLING
            else -> OptionRule.FULFILLED_BY_FAIRE_STOP_SELLING
        }
    }

    private fun OptionState.isFulfilledByFaire(): Boolean =
        fulfillmentStrategy == FULFILLED_BY_FAIRE || fulfillmentStrategy == FULFILLED_BY_FAIRE_MULTI_LOCATION

    private fun faireCount(option: OptionState): InventoryQuantity.Quantity {
        return when (val onHand = option.brandLocationOnHand) {
            is InventoryQuantity.Quantity -> onHand.coerceAtLeast(0L)
            InventoryQuantity.Untracked, null -> InventoryQuantity.Quantity.Zero
        }
    }

    private fun turnOffContinueSelling(brandToken: Token<BRAND>, productToken: Token<PRODUCT>) {
        val (update, updateMask) = MessageWithUpdateMaskBuilder(
            BrandProductUpdate(token = productToken.id, brandToken = brandToken.id),
        )
            .addProperty(BrandProductUpdate::allowSalesWhenOutOfStock).withValue(false)
            .build()
        catalogsServiceClient.updateProduct(
            UpdateProductRequest(
                product = update.copy(updateMask = updateMask),
                source = ProductCreationSource.FULFILLED_BY_FAIRE_SOURCE.toProto(),
            ),
        )
    }

    enum class OptionRule {
        FULFILLED_BY_FAIRE_CONTINUE_SELLING,
        FULFILLED_BY_FAIRE_STOP_SELLING,
        FULFILLED_BY_BRAND,
        ALREADY_MULTI_LOCATION,
    }

    private data class OptionState(
        val productOptionToken: Token<PRODUCT_OPTION>,
        val fulfillmentStrategy: ProductOptionFulfillmentStrategy?,
        val brandLocationOnHand: InventoryQuantity?,
        val openBrandOrderUnits: Long,
    )

    private data class ProductMigrationPlan(
        val optionMoves: List<OptionMove>,
        val turnOffContinueSelling: Boolean,
        val optionCountsByRule: Map<OptionRule, Int>,
    ) {
        val hasWrites: Boolean
            get() = optionMoves.isNotEmpty() || turnOffContinueSelling
    }
}
