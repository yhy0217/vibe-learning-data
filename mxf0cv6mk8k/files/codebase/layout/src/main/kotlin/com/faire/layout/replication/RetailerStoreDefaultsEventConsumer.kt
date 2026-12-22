package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_STORE
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbRetailerStoreDefaults
import com.faire.layout.persistence.DbRetailerStoreDefaultsTable
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.retailers.RetailerStoreDefaultsEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val IN_CLAUSE_CHUNK_SIZE = 2000

@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class RetailerStoreDefaultsEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<
        DbRetailerStoreDefaults,
        RetailerStoreDefaultsEvent,
        Token<RETAILER_STORE>,
        >() {
    override fun toEntityKey(event: RetailerStoreDefaultsEvent): Token<RETAILER_STORE> = event.retailerStoreToken

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Token<RETAILER_STORE>>,
    ): Map<Token<RETAILER_STORE>, DbRetailerStoreDefaults> {
        return entityKeys
            .chunked(IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbRetailerStoreDefaultsTable) { retailerStoreDefaults ->
                    addIn(retailerStoreDefaults.retailerStoreToken, chunk)
                }.list()
            }
            .associateBy { it.retailerStoreToken }
    }
}
