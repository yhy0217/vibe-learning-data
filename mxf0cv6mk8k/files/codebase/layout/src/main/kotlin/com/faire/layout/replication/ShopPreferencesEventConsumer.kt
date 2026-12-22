package com.faire.layout.replication

import com.faire.brand.ShopPreferencesEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbShopPreferences
import com.faire.layout.persistence.DbShopPreferencesTable
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val IN_CLAUSE_CHUNK_SIZE = 2000

@Singleton
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class ShopPreferencesEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<DbShopPreferences, ShopPreferencesEvent, Token<BRAND>>() {

    override fun toEntityKey(event: ShopPreferencesEvent): Token<BRAND> {
        return event.brandToken
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Token<BRAND>>,
    ): Map<Token<BRAND>, DbShopPreferences> {
        return entityKeys
            .chunked(IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbShopPreferencesTable) { shopPreferences ->
                    addIn(shopPreferences.brandToken, chunk)
                }.list()
            }
            .associateBy { it.brandToken }
    }
}
