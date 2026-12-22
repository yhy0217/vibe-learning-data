package com.faire.catalogs.products

import com.faire.localization.LocaleKey
import com.faire.localization.getLanguageCodeForAmazonTranslate

/**
 * For the brand's catalog locale, there's no prefix as it's the 'value'. The prefix denotes it was translated.
 */
internal fun LocaleKey.getLocalePrefix(brandCatalogLocale: LocaleKey?): String = if (this == brandCatalogLocale) {
    ""
} else {
    "${language.getLanguageCodeForAmazonTranslate()}:"
}
