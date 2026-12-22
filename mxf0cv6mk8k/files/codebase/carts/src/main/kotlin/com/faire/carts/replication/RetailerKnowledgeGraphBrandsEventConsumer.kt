package com.faire.carts.replication

import com.faire.carts.persistence.CrdbConstants
import com.faire.carts.persistence.DbRetailerKnowledgeGraphBrands
import com.faire.carts.persistence.DbRetailerKnowledgeGraphBrandsTable
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.retailers.knowledge_graph.RetailerKnowledgeGraphBrandsEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CART)
internal class RetailerKnowledgeGraphBrandsEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<
        DbRetailerKnowledgeGraphBrands,
        RetailerKnowledgeGraphBrandsEvent,
        Token<RETAILER>,
        >() {
    override fun toEntityKey(event: RetailerKnowledgeGraphBrandsEvent): Token<RETAILER> = event.retailerToken

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Token<RETAILER>>,
    ): Map<Token<RETAILER>, DbRetailerKnowledgeGraphBrands> {
        return entityKeys
            .chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbRetailerKnowledgeGraphBrandsTable) { retailerKnowledgeGraphBrands ->
                    addIn(retailerKnowledgeGraphBrands.retailerToken, chunk)
                }
                    .list()
            }
            .associateBy { it.retailerToken }
    }
}
