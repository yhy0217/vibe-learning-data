package com.faire.carts.replication

import com.faire.carts.persistence.CrdbConstants
import com.faire.carts.persistence.DbProtectedZipCode
import com.faire.carts.persistence.ProtectedZipCodeQueries
import com.faire.common.Token
import com.faire.common.TokenType.PROTECTED_ZIP_CODE
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.exclusivity.ProtectedZipCodeEvent
import com.faire.persistence.ReadSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CART)
internal class ProtectedZipCodeEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<DbProtectedZipCode, ProtectedZipCodeEvent, Token<PROTECTED_ZIP_CODE>>() {

    override fun toEntityKey(event: ProtectedZipCodeEvent): Token<PROTECTED_ZIP_CODE> = event.token

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Token<PROTECTED_ZIP_CODE>>,
    ): Map<Token<PROTECTED_ZIP_CODE>, DbProtectedZipCode> {
        return entityKeys
            .chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
            .flatMap { ProtectedZipCodeQueries.findByTokens(session, it) }
            .associateBy { it.token }
    }

    override fun shouldConsume(event: ProtectedZipCodeEvent): Boolean {
        // we only care about protected zip codes that are not associated with a retailer
        return event.retailerToken == null
    }
}
