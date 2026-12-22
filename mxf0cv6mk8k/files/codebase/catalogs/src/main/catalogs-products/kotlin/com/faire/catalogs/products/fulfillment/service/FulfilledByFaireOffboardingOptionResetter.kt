package com.faire.catalogs.products.fulfillment.service

import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.catalogs.inventory.api.OnHandProductInventoryService
import com.faire.catalogs.inventory.persistence.queries.InventoryLocationQueries
import com.faire.catalogs.persistence.fulfillment.entities.DbCatalogProductOptionFulfillmentStrategy
import com.faire.catalogs.persistence.fulfillment.entities.DbCatalogProductOptionFulfillmentStrategyTable
import com.faire.catalogs.persistence.fulfillment.entities.DbCatalogProductOptionFulfillmentStrategyTableDefType
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.product.ProductCreationSource
import com.faire.products.inventory.InventoryQuantity.Quantity
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE_MULTI_LOCATION
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import com.faire.yawn.criteria.query.EntityYawnQueryScope
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.FULFILLED_BY_FAIRE)

@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfilledByFaireOffboardingOptionResetter @Inject constructor(
    private val onHandProductInventoryService: OnHandProductInventoryService,
) {
    fun strategiesToResetCriteria(
        session: ReadSession,
        brandTokens: List<Token<BRAND>>,
    ): EntityYawnQueryBuilder<DbCatalogProductOptionFulfillmentStrategy, *> {
        return strategiesToResetQuery(session, brandTokens) {}
    }

    fun findStrategiesToResetPage(
        session: ReadSession,
        brandToken: Token<BRAND>,
        afterId: Id<DbCatalogProductOptionFulfillmentStrategy>?,
        pageSize: Int,
    ): List<DbCatalogProductOptionFulfillmentStrategy> {
        return strategiesToResetQuery(session, listOf(brandToken)) { strategy ->
            if (afterId != null) {
                addGt(strategy.id, afterId)
            }
            orderAsc(strategy.id)
        }.maxResults(pageSize).list()
    }

    fun reset(session: WriteSession, strategy: DbCatalogProductOptionFulfillmentStrategy) {
        val brandToken = ProductOptionQueries.findByToken(session, strategy.productOptionToken).brandToken
        if (strategy.fulfillmentStrategy == FULFILLED_BY_FAIRE_MULTI_LOCATION) {
            resetFaireLocationOnHandUnits(session, brandToken, strategy)
            return
        }

        strategy.updateFulfillmentStrategy(FULFILLED_BY_BRAND)
        session.update(strategy)
        resetOnHandUnits(
            session = session,
            brandToken = brandToken,
            strategy = strategy,
            changeSource = ProductCreationSource.PRODUCT_MANAGEMENT_SYSTEM_SOURCE,
            inventoryLocationToken = null,
        )
    }

    private fun strategiesToResetQuery(
        session: ReadSession,
        brandTokens: List<Token<BRAND>>,
        configure: EntityYawnQueryScope<
            DbCatalogProductOptionFulfillmentStrategy,
            DbCatalogProductOptionFulfillmentStrategyTableDefType,
            >.(DbCatalogProductOptionFulfillmentStrategyTableDefType) -> Unit,
    ): EntityYawnQueryBuilder<DbCatalogProductOptionFulfillmentStrategy, DbCatalogProductOptionFulfillmentStrategyTableDefType> {
        return session.createYawnCriteria(DbCatalogProductOptionFulfillmentStrategyTable) { strategy ->
            val option = join(strategy.productOption)
            addIn(option.brandToken, brandTokens)
            addNotEq(option.states.lifecycleState, SOFT_DELETED)
            addNotEq(strategy.fulfillmentStrategy, FULFILLED_BY_BRAND)
            configure(strategy)
        }
    }

    private fun resetFaireLocationOnHandUnits(
        session: WriteSession,
        brandToken: Token<BRAND>,
        strategy: DbCatalogProductOptionFulfillmentStrategy,
    ) {
        val faireLocation = InventoryLocationQueries.singleOrNullByBrandTokenAndManagedBy(
            session = session,
            brandToken = brandToken,
            managedBy = InventoryLocationManagedBy.FAIRE,
        )
        if (faireLocation == null) {
            logger.warn(
                "Skipping on-hand inventory reset for FbF off-boarding: brand has no FAIRE location",
                mapOf(
                    "brandToken" to brandToken,
                    "productOptionToken" to strategy.productOptionToken,
                ),
            )
            return
        }
        resetOnHandUnits(
            session = session,
            brandToken = brandToken,
            strategy = strategy,
            changeSource = ProductCreationSource.FULFILLED_BY_FAIRE_SOURCE,
            inventoryLocationToken = faireLocation.token,
        )
    }

    private fun resetOnHandUnits(
        session: WriteSession,
        brandToken: Token<BRAND>,
        strategy: DbCatalogProductOptionFulfillmentStrategy,
        changeSource: ProductCreationSource,
        inventoryLocationToken: Token<INVENTORY_LOCATION>?,
    ) {
        onHandProductInventoryService.resetOnHandUnitsInSession(
            session = session,
            brandToken = brandToken,
            productToken = strategy.productToken,
            productOptionToken = strategy.productOptionToken,
            onHandQuantity = Quantity.Zero,
            changeSource = changeSource,
            inventoryLocationToken = inventoryLocationToken,
        )
    }
}
