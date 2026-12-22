package com.faire.layout

import com.faire.localization.LocaleKey
import misk.scope.ActionScoped

class FixedLocaleKeyProvider(
    private val localeKey: LocaleKey = LocaleKey.ENGLISH,
) : ActionScoped<LocaleKey> {
    override fun get(): LocaleKey = localeKey
}
