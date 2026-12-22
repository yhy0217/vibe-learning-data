package com.faire.catalogs.prepack

import com.faire.catalogs.client.events.CatalogsEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PREPACK
import com.faire.core.event.EventStreamName
import com.faire.core.event.LocalizedDataEvent
import com.faire.localization.LocaleKey
import com.faire.localization.Translation

/**
 * Provides change events for product collection localized data.
 */
@EventStreamName("product-collections-localized-data")
data class ProductCollectionLocalizedDataEvent(
    override val version: Long,
    override val localeKey: LocaleKey,
    override val parentToken: Token<PREPACK>,
    val brandToken: Token<BRAND>,
    val nameTranslation: Translation?,
    val descriptionTranslation: Translation?,
) : LocalizedDataEvent<PREPACK>, CatalogsEvent {
    override fun shardingKey(): String = parentToken.id
}
