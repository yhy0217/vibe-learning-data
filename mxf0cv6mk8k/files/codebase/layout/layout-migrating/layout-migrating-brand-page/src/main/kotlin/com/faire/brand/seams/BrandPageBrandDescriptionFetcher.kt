package com.faire.brand.seams

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.localization.LocaleKey
import com.faire.proto.data.UserTranslatedString

interface BrandPageBrandDescriptionFetcher {
    /**
     * The brand's description in [localeKey], or null when the brand has no description at all. An unknown
     * [brandToken] throws notFound.
     *
     * Semantics to reproduce (`BrandUserTranslationFetcher.getUserTranslatedDescription`):
     * - The description is the translation for [localeKey] if there is one, otherwise the brand's original description
     *   (`DbBrand.getDescriptionForLocale`).
     * - The translated locale id and the original string / original locale id are populated ONLY when the localized
     *   description differs from the brand's original description. When they are equal, only the string itself is set.
     */
    fun getUserTranslatedDescription(brandToken: Token<BRAND>, localeKey: LocaleKey): UserTranslatedString?
}
