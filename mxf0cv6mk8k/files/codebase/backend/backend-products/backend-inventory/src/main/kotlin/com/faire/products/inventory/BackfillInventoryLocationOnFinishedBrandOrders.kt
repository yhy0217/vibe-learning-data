package com.faire.products.inventory

import app.cash.backfila.client.Description
import com.faire.backfila.client.BackfillConfig
import com.faire.backfila.client.BaseBackfillConfig
import com.faire.backfila.client.CreateBackfillConfig
import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.applyIfNotEmpty
import com.faire.common.toToken
import com.faire.core.common.NotifyAfter
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.orders.brand_orders.DbBrandOrder
import com.faire.orders.brand_orders.DbBrandOrderTable
import com.faire.orders.brand_orders.DbBrandOrderTableDef
import com.faire.persistence.BackendDatabase
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.persistence.entity_backfill.YawnParameterizedBackfill
import com.faire.product.inventory.DbBackendInventoryLocationTable
import com.faire.products.inventory.committed_inventory.OpenBrandOrderCriteria
import com.faire.proto.data.BrandOrder.FulfilledBy
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import com.faire.yawn.project.YawnProjections
import com.faire.yawn.query.YawnQueryCriterion
import com.faire.yawn.query.YawnRestrictions
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.INVENTORY)

@Singleton
@TagProductArea(ProductArea.INVENTORY)
@NotifyAfter("2027-03-01")
internal class BackfillInventoryLocationOnFinishedBrandOrders @Inject constructor(
    private val transactor: Transactor,
    private val backendDatabase: BackendDatabase,
) : YawnParameterizedBackfill<DbBrandOrder, BackfillInventoryLocationOnFinishedBrandOrders.Params>() {

    override fun validate(config: BaseBackfillConfig<Params>): CreateBackfillConfig {
        parseBrandTokens(config.parameters.brandTokens)
        return super.validate(config)
    }

    override fun criteria(
        session: ReadSession,
        config: BackfillConfig<Params>,
    ): EntityYawnQueryBuilder<DbBrandOrder, *> {
        val brandTokens = parseBrandTokens(config.parameters.brandTokens)
        return session.createYawnCriteria(DbBrandOrderTable) { brandOrders ->
            applyIfNotEmpty(brandTokens) { addIn(brandOrders.brandToken, it) }
            add(isFinishedFulfilledByFaireOrderWithoutLocation(brandOrders))
        }
    }

    override fun runBatch(keys: List<Id<DbBrandOrder>>, config: BackfillConfig<Params>) {
        val resultsByBrandToken = transactor.callPrimary { session ->
            val brandOrderIdsByBrandToken = session.createYawnProjectedCriteria(DbBrandOrderTable) { brandOrders ->
                addIn(brandOrders.id, keys)
                add(isFinishedFulfilledByFaireOrderWithoutLocation(brandOrders))
                project(YawnProjections.pair(brandOrders.id, brandOrders.brandToken))
            }.list().groupBy(keySelector = { (_, brandToken) -> brandToken }, valueTransform = { (id, _) -> id })
            val faireLocationTokensByBrandToken = findFaireLocationTokens(session, brandOrderIdsByBrandToken.keys)

            if (!config.dryRun) {
                for ((brandToken, brandOrderIds) in brandOrderIdsByBrandToken) {
                    val faireLocationToken = faireLocationTokensByBrandToken[brandToken] ?: continue
                    backendDatabase.finishedBrandOrderInventoryLocationBackfillQueries.setMissingInventoryLocationToken(
                        inventoryLocationToken = faireLocationToken.id,
                        brandOrderIds = brandOrderIds.map { it.longValue() },
                    )
                }
            }
            brandOrderIdsByBrandToken.mapValues { (brandToken, brandOrderIds) ->
                BrandBatchResult(
                    brandOrderCount = brandOrderIds.size,
                    hasFaireLocation = brandToken in faireLocationTokensByBrandToken,
                )
            }
        }

        for ((brandToken, result) in resultsByBrandToken) {
            logger.info(
                if (result.hasFaireLocation) {
                    "Tagged finished Fulfilled by Faire brand orders with the FAIRE location"
                } else {
                    "Skipped finished Fulfilled by Faire brand orders of a brand without a FAIRE location"
                },
                mapOf(
                    LogMetadataKeys.BRAND_TOKEN to brandToken,
                    "dryRun" to config.dryRun,
                    "brandOrderCount" to result.brandOrderCount,
                ),
            )
        }
    }

    private fun findFaireLocationTokens(
        session: ReadSession,
        brandTokens: Set<Token<BRAND>>,
    ): Map<Token<BRAND>, Token<INVENTORY_LOCATION>> {
        if (brandTokens.isEmpty()) {
            return mapOf()
        }
        return session.createYawnProjectedCriteria(DbBackendInventoryLocationTable) { locations ->
            addIn(locations.brandToken, brandTokens)
            addEq(locations.managedBy, InventoryLocationManagedBy.FAIRE)
            project(YawnProjections.pair(locations.brandToken, locations.token))
        }.list().groupBy(keySelector = { (brandToken, _) -> brandToken }, valueTransform = { (_, token) -> token })
            .mapNotNull { (brandToken, locationTokens) -> locationTokens.singleOrNull()?.let { brandToken to it } }
            .toMap()
    }

    private fun isFinishedFulfilledByFaireOrderWithoutLocation(
        brandOrders: DbBrandOrderTableDef<DbBrandOrder>,
    ): YawnQueryCriterion<DbBrandOrder> {
        return YawnRestrictions.and(
            YawnRestrictions.eq(brandOrders.fulfilledBy, FulfilledBy.FAIRE),
            YawnRestrictions.isNull(brandOrders.inventoryLocationToken),
            YawnRestrictions.not(OpenBrandOrderCriteria.isOpen(brandOrders)),
        )
    }

    data class Params(
        @Description("Comma-separated brand tokens to restrict the backfill; empty runs every brand")
        val brandTokens: String = "",
    )

    private data class BrandBatchResult(
        val brandOrderCount: Int,
        val hasFaireLocation: Boolean,
    )
}

private fun parseBrandTokens(brandTokens: String): List<Token<BRAND>> {
    return brandTokens.split(',')
        .asSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .map { it.toToken<BRAND>() }
        .toList()
}
