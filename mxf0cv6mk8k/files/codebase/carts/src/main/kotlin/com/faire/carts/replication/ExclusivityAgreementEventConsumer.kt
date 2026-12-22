package com.faire.carts.replication

import com.faire.carts.persistence.CrdbConstants
import com.faire.carts.persistence.DbExclusivityAgreement
import com.faire.carts.persistence.ExclusivityAgreementQueries
import com.faire.common.Token
import com.faire.common.TokenType.EXCLUSIVITY_AGREEMENT
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.exclusivity.ExclusivityAgreementEvent
import com.faire.persistence.ReadSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CART)
internal class ExclusivityAgreementEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<DbExclusivityAgreement, ExclusivityAgreementEvent, Token<EXCLUSIVITY_AGREEMENT>>() {

    override fun toEntityKey(event: ExclusivityAgreementEvent): Token<EXCLUSIVITY_AGREEMENT> = event.token

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Token<EXCLUSIVITY_AGREEMENT>>,
    ): Map<Token<EXCLUSIVITY_AGREEMENT>, DbExclusivityAgreement> {
        return entityKeys
            .chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
            .flatMap { ExclusivityAgreementQueries.findByTokens(session, it) }
            .associateBy { it.token }
    }
}
