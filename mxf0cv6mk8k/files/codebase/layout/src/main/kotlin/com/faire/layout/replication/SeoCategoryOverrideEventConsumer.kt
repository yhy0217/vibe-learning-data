package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType.SEO_CATEGORY_OVERRIDES
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.seo.DbSeoCategoryOverride
import com.faire.seo.DbSeoCategoryOverrideTable
import com.faire.seo.SeoCategoryOverridesEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.SEO)
internal class SeoCategoryOverrideEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<
        DbSeoCategoryOverride,
        SeoCategoryOverridesEvent,
        Token<SEO_CATEGORY_OVERRIDES>,
        >() {

    override fun toEntityKey(event: SeoCategoryOverridesEvent): Token<SEO_CATEGORY_OVERRIDES> {
        return event.token
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Token<SEO_CATEGORY_OVERRIDES>>,
    ): Map<Token<SEO_CATEGORY_OVERRIDES>, DbSeoCategoryOverride> {
        return session.createYawnCriteria(DbSeoCategoryOverrideTable) { row ->
            addIn(row.token, entityKeys)
        }.list().associateBy { it.token }
    }
}
