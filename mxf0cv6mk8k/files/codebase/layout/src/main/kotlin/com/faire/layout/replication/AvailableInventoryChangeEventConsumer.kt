package com.faire.layout.replication

import com.faire.catalogs.products.inventory.AvailableInventoryChangeEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.inventory.LayoutProductOptionAvailableInventoryFetcher
import com.faire.layout.persistence.DbProductOptionInventoryUnit
import com.faire.layout.persistence.DbProductOptionInventoryUnitTable
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val IN_CLAUSE_CHUNK_SIZE = 2000

@Singleton
@TagProductArea(ProductArea.TAXONOMY)
internal class AvailableInventoryChangeEventConsumer @Inject constructor(
    private val productOptionAvailableInventoryFetcher: LayoutProductOptionAvailableInventoryFetcher,
) : BatchReplicatedEntityEventConsumer<
    DbProductOptionInventoryUnit,
    AvailableInventoryChangeEvent,
    Token<PRODUCT_OPTION>,
    >() {
    override fun toEntityKey(event: AvailableInventoryChangeEvent): Token<PRODUCT_OPTION> {
        return event.productOptionToken
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, DbProductOptionInventoryUnit> {
        return entityKeys
            .chunked(IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbProductOptionInventoryUnitTable) { row ->
                    addIn(row.productOptionToken, chunk)
                }.list()
            }
            .associateBy { it.productOptionToken }
    }

    override fun afterCommit(events: List<AvailableInventoryChangeEvent>) {
        productOptionAvailableInventoryFetcher.invalidateCache(events.mapToSet { it.productToken })
    }
}
