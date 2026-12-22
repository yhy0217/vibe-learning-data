package com.faire.pos

import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.pos.DbRetailerPosProductOptionMatch.RetailerPosProductOptionMatchId
import com.faire.shop_integration.ProductOptionMatchEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.RETAILER_POS_INTEGRATIONS)
internal class ProductOptionMatchEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<DbRetailerPosProductOptionMatch, ProductOptionMatchEvent, RetailerPosProductOptionMatchId>() {

    override fun toEntityKey(event: ProductOptionMatchEvent): RetailerPosProductOptionMatchId {
        return RetailerPosProductOptionMatchId(
            retailerToken = event.retailerToken,
            retailerPosLinkToken = event.retailerPosLinkToken,
            productToken = event.productToken,
            productOptionToken = event.productOptionToken,
        )
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<RetailerPosProductOptionMatchId>,
    ): Map<RetailerPosProductOptionMatchId, DbRetailerPosProductOptionMatch> {
        return session.createYawnCriteria(DbRetailerPosProductOptionMatchTable) { productOptionMatches ->
            addIn(productOptionMatches.cid, entityKeys)
        }.list().associateBy { it.cid }
    }
}
