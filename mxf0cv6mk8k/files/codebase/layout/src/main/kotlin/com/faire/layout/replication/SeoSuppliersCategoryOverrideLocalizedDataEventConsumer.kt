package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType.SEO_SUPPLIER_OVERRIDES
import com.faire.common.mapToSet
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.persistence.ReadSession
import com.faire.seo.DbSeoSuppliersCategoryOverride
import com.faire.seo.SeoSuppliersCategoryOverridesLocalizedDataEvent
import com.faire.seo.category_meta_tags.SeoSuppliersCategoryOverrideQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.SEO)
internal class SeoSuppliersCategoryOverrideLocalizedDataEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<
        DbSeoSuppliersCategoryOverride.DbLocalizedData,
        SeoSuppliersCategoryOverridesLocalizedDataEvent,
        SeoSuppliersCategoryOverrideLocalizedDataEventConsumer.EventKey,
        >() {

    override fun toEntityKey(event: SeoSuppliersCategoryOverridesLocalizedDataEvent): EventKey {
        return EventKey(event.parentToken, event.localeKey)
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<EventKey>,
    ): Map<EventKey, DbSeoSuppliersCategoryOverride.DbLocalizedData> {
        return SeoSuppliersCategoryOverrideQueries.findLocalizedDataByTokenAndLocaleOrNull(
            session,
            entityKeys.mapToSet { it.parentToken to it.localeKey },
        ).mapKeys { (key, _) -> EventKey(key.first, key.second) }
    }

    internal data class EventKey(
        val parentToken: Token<SEO_SUPPLIER_OVERRIDES>,
        val localeKey: LocaleKey,
    )
}
