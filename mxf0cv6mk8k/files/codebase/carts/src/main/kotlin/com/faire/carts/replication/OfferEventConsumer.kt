package com.faire.carts.replication

import com.faire.carts.persistence.CrdbConstants
import com.faire.carts.persistence.DbOffer
import com.faire.carts.persistence.DbOfferTable
import com.faire.common.Token
import com.faire.common.TokenType.OFFER
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.retailers.OfferEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CART)
internal class OfferEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<DbOffer, OfferEvent, Token<OFFER>>() {
    override fun toEntityKey(event: OfferEvent): Token<OFFER> = event.token

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Token<OFFER>>,
    ): Map<Token<OFFER>, DbOffer> {
        return entityKeys
            .chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbOfferTable) { offer ->
                    addIn(offer.cid.token, chunk)
                }
                    .list()
            }
            .associateBy { it.cid.token }
    }
}
