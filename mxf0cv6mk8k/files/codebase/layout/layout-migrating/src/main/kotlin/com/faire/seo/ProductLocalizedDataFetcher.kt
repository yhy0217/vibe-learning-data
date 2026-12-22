package com.faire.seo

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.localization.LocaleKey
import jakarta.inject.Inject
import jakarta.inject.Singleton

interface ProductLocalizedDataFetcher {
    fun getLocalizedData(productToken: Token<PRODUCT>): LocalizedData?

    fun getLocalizedMetadata(
        productToken: Token<PRODUCT>,
        localeKey: LocaleKey,
    ): LocalizedData?

    data class LocalizedData(
        val name: String,
        val description: String?,
    )
}

@Singleton
class NoOpProductLocalizedDataFetcher @Inject constructor() : ProductLocalizedDataFetcher {
    override fun getLocalizedData(productToken: Token<PRODUCT>): ProductLocalizedDataFetcher.LocalizedData? = null

    override fun getLocalizedMetadata(
        productToken: Token<PRODUCT>,
        localeKey: LocaleKey,
    ): ProductLocalizedDataFetcher.LocalizedData? = null
}
