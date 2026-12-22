package com.faire.layout.replication

import com.faire.brand.minimums.BrandMinimumPreferencesEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbBrandMinimumPreferences
import com.faire.layout.persistence.DbBrandMinimumPreferencesTable
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val IN_CLAUSE_CHUNK_SIZE = 2000

@Singleton
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class BrandMinimumPreferencesEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<DbBrandMinimumPreferences, BrandMinimumPreferencesEvent, Token<BRAND>>() {

    override fun toEntityKey(event: BrandMinimumPreferencesEvent): Token<BRAND> = event.brandToken

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Token<BRAND>>,
    ): Map<Token<BRAND>, DbBrandMinimumPreferences> {
        return entityKeys
            .chunked(IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbBrandMinimumPreferencesTable) { preferences ->
                    addIn(preferences.brandToken, chunk)
                }.list()
            }
            .associateBy { it.brandToken }
    }
}
