package com.faire.product.inventory

import com.faire.catalogs.products.inventory.LocationInventoryKey
import com.faire.common.Token
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.yawn.query.YawnLockMode

private const val IN_CLAUSE_CHUNK_SIZE = 250

object ProductOptionLocationCommittedInventoryUnitQueries :
    EntityQueries<DbBackendProductOptionLocationCommittedInventoryUnit>(
        DbBackendProductOptionLocationCommittedInventoryUnit::class.java,
    ) {

    fun singleOrNullByProductOptionTokenAndInventoryLocationTokenForUpdate(
        session: ReadSession,
        productOptionToken: Token<PRODUCT_OPTION>,
        inventoryLocationToken: Token<INVENTORY_LOCATION>,
    ): DbBackendProductOptionLocationCommittedInventoryUnit? {
        return session.createYawnCriteria(DbBackendProductOptionLocationCommittedInventoryUnitTable) { units ->
            addEq(units.productOptionToken, productOptionToken)
            addEq(units.inventoryLocationToken, inventoryLocationToken)
        }.setLockMode(YawnLockMode.PESSIMISTIC_WRITE)
            .uniqueResult()
    }

    fun getEntities(
        session: ReadSession,
        keys: Collection<LocationInventoryKey>,
    ): Map<LocationInventoryKey, DbBackendProductOptionLocationCommittedInventoryUnit> {
        if (keys.isEmpty()) {
            return mapOf()
        }

        val keySet = keys.toSet()
        return keySet
            .chunked(IN_CLAUSE_CHUNK_SIZE)
            .asSequence()
            .flatMap { chunk ->
                session.createYawnCriteria(DbBackendProductOptionLocationCommittedInventoryUnitTable) { units ->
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
