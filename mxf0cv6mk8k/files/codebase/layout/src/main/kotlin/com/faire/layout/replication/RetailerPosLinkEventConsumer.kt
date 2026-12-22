package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_RETAILER_LINK
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbRetailerPosLink
import com.faire.layout.persistence.DbRetailerPosLinkTable
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.shop_integration.RetailerPosLinkEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.RETAILER_POS_INTEGRATIONS)
internal class RetailerPosLinkEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<DbRetailerPosLink, RetailerPosLinkEvent, Token<RETAILER_POS_RETAILER_LINK>>() {
    override fun shouldConsume(event: RetailerPosLinkEvent): Boolean {
        return !event.volatile
    }

    override fun toEntityKey(event: RetailerPosLinkEvent): Token<RETAILER_POS_RETAILER_LINK> {
        return event.token
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Token<RETAILER_POS_RETAILER_LINK>>,
    ): Map<Token<RETAILER_POS_RETAILER_LINK>, DbRetailerPosLink> {
        return entityKeys
            .chunked(100)
            .flatMap { chunk ->
                session.createYawnCriteria(DbRetailerPosLinkTable) { row ->
                    addIn(row.retailerLinkToken, chunk)
                }.list()
            }
            .associateBy { it.retailerLinkToken }
    }
}
