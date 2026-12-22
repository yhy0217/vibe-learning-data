package com.faire.catalogs.products

import com.faire.catalogs.client.events.CatalogsEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.EventStreamName
import com.faire.core.event.LocalizedDataEvent
import com.faire.localization.LocaleKey
import com.faire.localization.Translation

/**
 * Represents the creation or update of localization data for a Product
 */
@EventStreamName("products-localized-data")
data class ProductLocalizedDataEvent(
    override val version: Long,
    override val localeKey: LocaleKey,
    override val parentToken: Token<PRODUCT>,
    val brandToken: Token<BRAND>,
    val nameTranslation: Translation,
    val descriptionTranslation: Translation?,
    val shortDescriptionTranslation: Translation? = null,
) : LocalizedDataEvent<PRODUCT>, CatalogsEvent {
    override fun shardingKey(): String {
        return parentToken.id
    }
}
