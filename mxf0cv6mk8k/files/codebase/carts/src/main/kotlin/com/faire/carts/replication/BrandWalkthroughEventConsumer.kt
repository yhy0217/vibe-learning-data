package com.faire.carts.replication

import com.faire.brands.BrandWalkthroughEvent
import com.faire.carts.persistence.CrdbConstants
import com.faire.carts.persistence.DbBrandWalkthrough
import com.faire.carts.persistence.DbBrandWalkthroughTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CART)
internal class BrandWalkthroughEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<DbBrandWalkthrough, BrandWalkthroughEvent, Token<BRAND>>() {
    override fun toEntityKey(event: BrandWalkthroughEvent): Token<BRAND> = event.brandToken

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Token<BRAND>>,
    ): Map<Token<BRAND>, DbBrandWalkthrough> {
        return entityKeys
            .chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbBrandWalkthroughTable) { brandWalkthrough ->
                    addIn(brandWalkthrough.brandToken, chunk)
                }
                    .list()
            }
            .associateBy { it.brandToken }
    }
}
