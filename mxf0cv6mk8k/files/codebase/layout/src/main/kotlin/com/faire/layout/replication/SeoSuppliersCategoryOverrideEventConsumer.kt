package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType.SEO_SUPPLIER_OVERRIDES
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.seo.DbSeoSuppliersCategoryOverride
import com.faire.seo.DbSeoSuppliersCategoryOverrideTable
import com.faire.seo.SeoSuppliersCategoryOverrideEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.SEO)
internal class SeoSuppliersCategoryOverrideEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<
        DbSeoSuppliersCategoryOverride,
        SeoSuppliersCategoryOverrideEvent,
        Token<SEO_SUPPLIER_OVERRIDES>,
        >() {

    override fun toEntityKey(event: SeoSuppliersCategoryOverrideEvent): Token<SEO_SUPPLIER_OVERRIDES> {
        return event.token
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Token<SEO_SUPPLIER_OVERRIDES>>,
    ): Map<Token<SEO_SUPPLIER_OVERRIDES>, DbSeoSuppliersCategoryOverride> {
        return session.createYawnCriteria(DbSeoSuppliersCategoryOverrideTable) { row ->
            addIn(row.token, entityKeys)
        }.list().associateBy { it.token }
    }
}
