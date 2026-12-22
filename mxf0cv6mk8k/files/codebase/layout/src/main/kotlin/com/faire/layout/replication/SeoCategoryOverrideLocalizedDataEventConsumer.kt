package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType.SEO_CATEGORY_OVERRIDES
import com.faire.common.mapToSet
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.persistence.ReadSession
import com.faire.seo.DbSeoCategoryOverride
import com.faire.seo.SeoCategoryOverridesLocalizedDataEvent
import com.faire.seo.category_meta_tags.SeoCategoryOverrideQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.SEO)
internal class SeoCategoryOverrideLocalizedDataEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<
        DbSeoCategoryOverride.DbLocalizedData,
        SeoCategoryOverridesLocalizedDataEvent,
        SeoCategoryOverrideLocalizedDataEventConsumer.EventKey,
        >() {

    override fun toEntityKey(event: SeoCategoryOverridesLocalizedDataEvent): EventKey {
        return EventKey(event.parentToken, event.localeKey)
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<EventKey>,
    ): Map<EventKey, DbSeoCategoryOverride.DbLocalizedData> {
        return SeoCategoryOverrideQueries.findLocalizedDataByTokenAndLocaleOrNull(
            session,
            entityKeys.mapToSet { it.parentToken to it.localeKey },
        ).mapKeys { (key, _) -> EventKey(key.first, key.second) }
    }

    internal data class EventKey(
        val parentToken: Token<SEO_CATEGORY_OVERRIDES>,
        val localeKey: LocaleKey,
    )
}
