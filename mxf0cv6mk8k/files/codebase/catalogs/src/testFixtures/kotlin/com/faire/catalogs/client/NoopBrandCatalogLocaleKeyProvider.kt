package com.faire.catalogs.client

import com.faire.brand.BrandCatalogLocaleKeyProvider
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.localization.LocaleKey

object NoopBrandCatalogLocaleKeyProvider : BrandCatalogLocaleKeyProvider {
    override fun getActiveBrandCatalogLocales(brandToken: Token<BRAND>): Set<LocaleKey> = setOf(LocaleKey.ENGLISH)
    override fun getDefaultLocaleKeyForCurrentSession(): LocaleKey = LocaleKey.ENGLISH
    override fun getDefaultLocaleKey(brandToken: Token<BRAND>): LocaleKey = LocaleKey.ENGLISH
}
