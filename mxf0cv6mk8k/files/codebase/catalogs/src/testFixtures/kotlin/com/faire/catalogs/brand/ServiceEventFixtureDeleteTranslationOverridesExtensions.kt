package com.faire.catalogs.brand

import com.faire.catalogs.client.events.DeleteBrandTranslationOverridesEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.ServiceEventFixture.Companion.eventIdentifier
import com.faire.localization.LocaleKey

private val DELETE_BRAND_TRANSLATION_OVERRIDES by eventIdentifier<Token<BRAND>, DeleteBrandTranslationOverridesEvent>()

fun ServiceEventFixture.deleteBrandTranslationOverrides(
    brandToken: Token<BRAND>,
    localeKey: LocaleKey,
): DeleteBrandTranslationOverridesEvent {
    return createEvent(DELETE_BRAND_TRANSLATION_OVERRIDES, brandToken) {
        DeleteBrandTranslationOverridesEvent(
            brandToken = brandToken,
            localeKey = localeKey,
        )
    }
}
