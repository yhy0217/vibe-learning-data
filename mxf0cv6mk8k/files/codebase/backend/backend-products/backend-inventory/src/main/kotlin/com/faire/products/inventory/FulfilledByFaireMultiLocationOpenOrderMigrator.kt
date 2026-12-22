// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.products.inventory

import com.faire.brand_orders.BrandOrderQueries
import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.catalogs.products.inventory.InventoryServiceClient
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.jobqueue.JobLocker
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.orders.DbOrderItemTable
import com.faire.orders.brand_orders.DbBrandOrderTable
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.product.ProductCreationSource
import com.faire.products.inventory.FulfilledByFaireOpenOrderMigrationResolver.OpenOrderItem
import com.faire.products.inventory.committed_inventory.UnfulfilledOrderItemRestrictions
import com.faire.products.inventory.metrics.FulfilledByFaireMultiLocationOpenOrderMetric
import com.faire.products.inventory.metrics.FulfilledByFaireMultiLocationOpenOrderMetric.OpenOrderResult
import com.faire.proto.data.BrandOrder.FulfilledBy
import com.faire.yawn.project.YawnProjections
import com.faire.yawn.query.YawnRestrictions
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.FULFILLED_BY_FAIRE)

private const val BRAND_ORDER_PAGE_SIZE = 100

/**
 * Migrates a brand's open Fulfilled by Faire orders to the FAIRE inventory location, now that the FAIRE location
 * has been created and the inventory counts corrected.
 */
@Singleton
internal class FulfilledByFaireMultiLocationOpenOrderMigrator @Inject constructor(
    private val transactor: Transactor,
    private val inventoryServiceClient: InventoryServiceClient,
) {
    fun migrateBrand(
        brandToken: Token<BRAND>,
        // Null only on a dry run for a brand whose FAIRE location has not been created yet.
        faireLocationToken: Token<INVENTORY_LOCATION>?,
        brandLocationToken: Token<INVENTORY_LOCATION>,
        dryRun: Boolean,
        lockRefresher: JobLocker.LockRefresher,
    ) {
        val (faireBrandOrders, brandBrandOrders) = transactor.callPrimaryReadOnly { session ->
            findOpenBrandOrdersAtBrandLocation(session, brandToken, brandLocationToken)
        }.partition { (_, fulfilledBy, _) -> fulfilledBy == FulfilledBy.FAIRE }
        val faireBrandOrderTokens = faireBrandOrders.map { (brandOrderToken, _, _) -> brandOrderToken }
        val brandBrandOrderTokens = brandBrandOrders
            .filter { (_, _, inventoryLocationToken) -> inventoryLocationToken == null }
            .map { (brandOrderToken, _, _) -> brandOrderToken }

        val ordersTaggedBrandCount = if (dryRun) {
            brandBrandOrderTokens.size
        } else {
            tagBrandLocation(brandBrandOrderTokens, brandLocationToken)
        }
        FulfilledByFaireMultiLocationOpenOrderMetric.record(
            location = InventoryLocationManagedBy.BRAND,
            result = OpenOrderResult.TAGGED,
            count = ordersTaggedBrandCount,
            dryRun = dryRun,
        )

        val movedBrandOrderTokens = mutableListOf<Token<BRAND_ORDER>>()
        val failedBrandOrderTokens = mutableListOf<Token<BRAND_ORDER>>()
        var unitsMovedCount = 0L
        for (brandOrderToken in faireBrandOrderTokens) {
            lockRefresher.refreshLockOrThrow()
            try {
                val unitsMoved = if (dryRun) {
                    countCommittedUnits(brandOrderToken)
                } else {
                    moveToFaireLocation(
                        brandOrderToken = brandOrderToken,
                        faireLocationToken = checkNotNull(faireLocationToken) {
                            "$brandToken needs a FAIRE inventory location to move open orders"
                        },
                        brandLocationToken = brandLocationToken,
                    )
                }
                movedBrandOrderTokens += brandOrderToken
                unitsMovedCount += unitsMoved
            } catch (e: Exception) {
                logger.error(
                    e,
                    "Failed to move open order's committed units to the FAIRE inventory location",
                    mapOf(
                        LogMetadataKeys.BRAND_TOKEN to brandToken.id,
                        LogMetadataKeys.BRAND_ORDER_TOKEN to brandOrderToken.id,
                    ),
                )
                failedBrandOrderTokens += brandOrderToken
            }
        }
        FulfilledByFaireMultiLocationOpenOrderMetric.record(
            location = InventoryLocationManagedBy.FAIRE,
            result = OpenOrderResult.TAGGED,
            count = movedBrandOrderTokens.size,
            dryRun = dryRun,
        )
        FulfilledByFaireMultiLocationOpenOrderMetric.record(
            location = InventoryLocationManagedBy.FAIRE,
            result = OpenOrderResult.FAILED,
            count = failedBrandOrderTokens.size,
            dryRun = dryRun,
        )

        logger.info(
            "Moved brand's open orders to multi-location inventory",
            mapOf(LogMetadataKeys.BRAND_TOKEN to brandToken.id) + CustomLogDetails.metadata(
                "dryRun" to dryRun,
                "ordersTaggedBrandCount" to ordersTaggedBrandCount,
                "ordersMovedToFaireCount" to movedBrandOrderTokens.size,
                "unitsMovedCount" to unitsMovedCount,
                "ordersFailedCount" to failedBrandOrderTokens.size,
            ),
        )
        check(failedBrandOrderTokens.isEmpty()) {
            "Failed to move ${failedBrandOrderTokens.size} open orders of $brandToken to multi-location inventory"
        }
    }

    private fun findOpenBrandOrdersAtBrandLocation(
        session: ReadSession,
        brandToken: Token<BRAND>,
        brandLocationToken: Token<INVENTORY_LOCATION>,
    ): List<Triple<Token<BRAND_ORDER>, FulfilledBy, Token<INVENTORY_LOCATION>?>> {
        return session.createYawnProjectedCriteria(DbOrderItemTable) { orderItems ->
            val brandOrders = UnfulfilledOrderItemRestrictions.addUnfulfilledOrderItemRestrictions(this, orderItems)
            addEq(brandOrders.brandToken, brandToken)
            add(
                YawnRestrictions.or(
                    YawnRestrictions.isNull(brandOrders.inventoryLocationToken),
                    YawnRestrictions.eq(brandOrders.inventoryLocationToken, brandLocationToken),
                ),
            )
            project(
                YawnProjections.triple(
                    YawnProjections.groupBy(brandOrders.token),
                    YawnProjections.groupBy(brandOrders.fulfilledBy),
                    YawnProjections.groupBy(brandOrders.inventoryLocationToken),
                ),
            )
        }.list()
    }

    private fun tagBrandLocation(
        brandOrderTokens: List<Token<BRAND_ORDER>>,
        brandLocationToken: Token<INVENTORY_LOCATION>,
    ): Int {
        return brandOrderTokens.chunked(BRAND_ORDER_PAGE_SIZE).sumOf { brandOrderTokenPage ->
            transactor.callPrimary { session ->
                val dbBrandOrders = session.createYawnCriteria(DbBrandOrderTable) { brandOrders ->
                    addIn(brandOrders.token, brandOrderTokenPage)
                    addIsNull(brandOrders.inventoryLocationToken)
                }.list()
                for (dbBrandOrder in dbBrandOrders) {
                    dbBrandOrder.inventoryLocationToken = brandLocationToken
                }
                dbBrandOrders.size
            }
        }
    }

    private fun countCommittedUnits(brandOrderToken: Token<BRAND_ORDER>): Long {
        return transactor.callPrimaryReadOnly { session ->
            findCommittedUnitsByProduct(session, brandOrderToken)
        }.values.sumOf { it.values.sum() }
    }

    private fun moveToFaireLocation(
        brandOrderToken: Token<BRAND_ORDER>,
        faireLocationToken: Token<INVENTORY_LOCATION>,
        brandLocationToken: Token<INVENTORY_LOCATION>,
    ): Long {
        val unitsByProduct = transactor.callPrimaryReadOnly { session ->
            findCommittedUnitsByProduct(session, brandOrderToken)
        }
        moveCommittedUnits(
            brandOrderToken = brandOrderToken,
            unitsByProduct = unitsByProduct,
            fromLocationToken = brandLocationToken,
            toLocationToken = faireLocationToken,
        )
        val tagged = transactor.callPrimary { session ->
            tagFaireLocationIfUnchanged(
                session = session,
                brandOrderToken = brandOrderToken,
                movedUnitsByProduct = unitsByProduct,
                faireLocationToken = faireLocationToken,
                brandLocationToken = brandLocationToken,
            )
        }
        // Known limitation: if the order changed after the move, the moved units are not moved back.
        check(tagged) {
            "Brand order $brandOrderToken changed while its committed units were moved to the FAIRE location"
        }
        return unitsByProduct.values.sumOf { it.values.sum() }
    }

    private fun findCommittedUnitsByProduct(
        session: ReadSession,
        brandOrderToken: Token<BRAND_ORDER>,
    ): Map<Token<PRODUCT>, Map<Token<PRODUCT_OPTION>, Long>> {
        val items = session.createYawnProjectedCriteria(DbOrderItemTable) { orderItems ->
            val brandOrders = UnfulfilledOrderItemRestrictions.addUnfulfilledOrderItemRestrictions(this, orderItems)
            addEq(brandOrders.token, brandOrderToken)
            project(YawnProjections.triple(orderItems.productToken, orderItems.productOptionToken, orderItems.quantity))
        }.list()
        return FulfilledByFaireOpenOrderMigrationResolver.committedUnitsByProduct(
            items.map { (productToken, productOptionToken, quantity) ->
                OpenOrderItem(productToken = productToken, productOptionToken = productOptionToken, quantity = quantity)
            },
        )
    }

    // Tags only if, since the move, the order is still untagged or at the brand location, still fulfilled by Faire,
    // and still has the committed units that were moved.
    private fun tagFaireLocationIfUnchanged(
        session: WriteSession,
        brandOrderToken: Token<BRAND_ORDER>,
        movedUnitsByProduct: Map<Token<PRODUCT>, Map<Token<PRODUCT_OPTION>, Long>>,
        faireLocationToken: Token<INVENTORY_LOCATION>,
        brandLocationToken: Token<INVENTORY_LOCATION>,
    ): Boolean {
        val dbBrandOrder = BrandOrderQueries.findByTokenOrNullForUpdate(session, brandOrderToken) ?: return false
        if (
            dbBrandOrder.inventoryLocationToken !in setOf(null, brandLocationToken) ||
            dbBrandOrder.fulfilledBy != FulfilledBy.FAIRE ||
            findCommittedUnitsByProduct(session, brandOrderToken) != movedUnitsByProduct
        ) {
            return false
        }
        dbBrandOrder.inventoryLocationToken = faireLocationToken
        return true
    }

    private fun moveCommittedUnits(
        brandOrderToken: Token<BRAND_ORDER>,
        unitsByProduct: Map<Token<PRODUCT>, Map<Token<PRODUCT_OPTION>, Long>>,
        fromLocationToken: Token<INVENTORY_LOCATION>,
        toLocationToken: Token<INVENTORY_LOCATION>,
    ) {
        for ((productToken, unitsByOptionToken) in unitsByProduct) {
            inventoryServiceClient.adjustInventoryUnits(
                idempotenceToken = FulfilledByFaireOpenOrderMigrationResolver.idempotenceToken(
                    brandOrderToken = brandOrderToken,
                    productToken = productToken,
                    toLocationToken = toLocationToken,
                ),
                productToken = productToken,
                adjustments = FulfilledByFaireOpenOrderMigrationResolver.committedMoveAdjustments(
                    unitsByOptionToken = unitsByOptionToken,
                    fromLocationToken = fromLocationToken,
                    toLocationToken = toLocationToken,
                ),
                changeSource = ProductCreationSource.FULFILLED_BY_FAIRE_SOURCE,
            )
        }
    }
}
