package com.faire.product.inventory

import com.faire.catalogs.products.inventory.LocationInventoryKey
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.products.inventory.OptionInventoryKey
import com.faire.yawn.query.YawnLockMode
import com.faire.yawn.query.YawnRestrictions

private const val IN_CLAUSE_CHUNK_SIZE = 250

object ProductOptionLocationOnHandInventoryUnitQueries :
    EntityQueries<DbBackendProductOptionLocationOnHandInventoryUnit>(
        DbBackendProductOptionLocationOnHandInventoryUnit::class.java,
    ) {

    fun singleOrNullByProductOptionTokenAndInventoryLocationTokenForUpdate(
        session: ReadSession,
        productOptionToken: Token<PRODUCT_OPTION>,
        inventoryLocationToken: Token<INVENTORY_LOCATION>,
    ): DbBackendProductOptionLocationOnHandInventoryUnit? {
        return session.createYawnCriteria(DbBackendProductOptionLocationOnHandInventoryUnitTable) { units ->
            addEq(units.productOptionToken, productOptionToken)
            addEq(units.inventoryLocationToken, inventoryLocationToken)
        }.setLockMode(YawnLockMode.PESSIMISTIC_WRITE)
            .uniqueResult()
    }

    fun findByBrandTokenAndProductTokensAndInventoryLocationToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
        productTokens: Collection<Token<PRODUCT>>,
        inventoryLocationToken: Token<INVENTORY_LOCATION>,
        limit: Int? = null,
        after: OptionInventoryKey? = null,
    ): List<DbBackendProductOptionLocationOnHandInventoryUnit> {
        if (productTokens.isEmpty()) {
            return listOf()
        }
        val criteria = session.createYawnCriteria(DbBackendProductOptionLocationOnHandInventoryUnitTable) { units ->
            addEq(units.brandToken, brandToken)
            addIn(units.productToken, productTokens)
            addEq(units.inventoryLocationToken, inventoryLocationToken)
            if (after != null) {
                addOr(
                    YawnRestrictions.gt(units.productToken, after.productToken),
                    YawnRestrictions.and(
                        YawnRestrictions.eq(units.productToken, after.productToken),
                        YawnRestrictions.gt(units.productOptionToken, after.optionToken),
                    ),
                )
            }
            orderAsc(units.productToken)
            orderAsc(units.productOptionToken)
        }
        return if (limit == null) criteria.list() else criteria.maxResults(limit).list()
    }

    fun getEntities(
        session: ReadSession,
        keys: Collection<LocationInventoryKey>,
    ): Map<LocationInventoryKey, DbBackendProductOptionLocationOnHandInventoryUnit> {
        if (keys.isEmpty()) {
            return mapOf()
        }

        val keySet = keys.toSet()
        return keySet
            .chunked(IN_CLAUSE_CHUNK_SIZE)
            .asSequence()
            .flatMap { chunk ->
                session.createYawnCriteria(DbBackendProductOptionLocationOnHandInventoryUnitTable) { units ->
                    addIn(units.productOptionToken, chunk.map { it.productOptionToken })
                    addIn(units.inventoryLocationToken, chunk.map { it.inventoryLocationToken })
                }.setLockMode(YawnLockMode.PESSIMISTIC_WRITE)
                    .list()
                    .asSequence()
            }
            .map { unit ->
                LocationInventoryKey(
                    productToken = unit.productToken,
                    productOptionToken = unit.productOptionToken,
                    inventoryLocationToken = unit.inventoryLocationToken,
                ) to unit
            }
            .filter { it.first in keySet }
            .toMap()
    }
}
