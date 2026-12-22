package com.faire.carts.replication

import com.faire.carts.persistence.CrdbConstants
import com.faire.carts.persistence.DbProductOptionFlattened
import com.faire.carts.persistence.DbProductOptionFlattenedTable
import com.faire.carts.persistence.DbProductOptionInventoryUnit
import com.faire.carts.persistence.DbProductOptionInventoryUnitTable
import com.faire.catalogs.products.inventory.AvailableInventoryChangeEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.yawn.query.YawnLockMode
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CART)
internal class AvailableInventoryChangeEventConsumer @Inject constructor(
    private val dbProductOptionFlattenedFactory: DbProductOptionFlattened.Factory,
) : BatchReplicatedEntityEventConsumer<
    DbProductOptionInventoryUnit,
    AvailableInventoryChangeEvent,
    Token<PRODUCT_OPTION>,
    >() {
    override fun toEntityKey(event: AvailableInventoryChangeEvent): Token<PRODUCT_OPTION> = event.productOptionToken

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, DbProductOptionInventoryUnit> {
        return entityKeys
            .chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbProductOptionInventoryUnitTable) { inventoryUnit ->
                    addIn(inventoryUnit.productOptionToken, chunk)
                }
                    .setLockMode(YawnLockMode.PESSIMISTIC_WRITE)
                    .list()
            }
            .associateBy { it.productOptionToken }
    }

    override fun updateEntities(events: Map<Token<PRODUCT_OPTION>, AvailableInventoryChangeEvent>) {
        transactor.callPrimary { session ->
            super.updateEntities(events)

            createOrUpdateFlattenedEntities(session, events)
        }
    }

    private fun createOrUpdateFlattenedEntities(
        session: WriteSession,
        events: Map<Token<PRODUCT_OPTION>, AvailableInventoryChangeEvent>,
    ) {
        val productOptionTokens = events.keys
        val dbProductOptionsFlattened = session.createYawnCriteria(DbProductOptionFlattenedTable) { productOption ->
            addIn(productOption.token, productOptionTokens)
        }.list()
            .associateBy { it.token }

        for (event in events.values) {
            val productOptionToken = event.productOptionToken

            val dbProductOptionFlattened = dbProductOptionsFlattened[productOptionToken]

            if (dbProductOptionFlattened != null) {
                dbProductOptionFlattened.availableUnits = event.availableQuantity
                session.update(dbProductOptionFlattened)
            } else {
                dbProductOptionFlattenedFactory.create(
                    session = session,
                    productOptionToken = productOptionToken,
                    availableUnits = event.availableQuantity,
                )
            }
        }
    }
}
