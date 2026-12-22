package com.faire.catalogs.client.events

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.Event
import com.faire.core.event.EventStreamName
import com.faire.localization.LocaleKey

@EventStreamName("delete-brand-translation-overrides")
data class DeleteBrandTranslationOverridesEvent(
    val brandToken: Token<BRAND>,
    val localeKey: LocaleKey,
) : Event {
    override fun shardingKey(): String = brandToken.id
}
