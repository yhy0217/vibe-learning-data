package com.faire.catalogs.products.translation.service

import com.faire.address.Country
import com.faire.catalogs.persistence.service.CatalogProductFetcher
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.UserTranslateStringUtils
import com.faire.common.nullIfEmpty
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.persistence.ReadSession
import com.faire.product.translation.ProductUserTranslationFetcher
import com.faire.proto.data.UserTranslatedString
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Fetches user translations for a product.
 */
@Singleton
internal class CatalogsProductUserTranslationFetcher @Inject constructor(
    private val stringTranslator: StringTranslator,
    private val productFetcher: CatalogProductFetcher,
) : ProductUserTranslationFetcher {
    override fun getUserTranslatedName(
        session: ReadSession,
        productToken: Token<PRODUCT>,
        userLocaleKey: LocaleKey,
    ): UserTranslatedString {
        val dbProduct = productFetcher.findByToken(session, productToken)
        val name = dbProduct.getNameForLocale(userLocaleKey)
        return UserTranslateStringUtils.createForLocale(
            translatedString = name,
            translatedLocaleId = userLocaleKey.toLocaleId(),
            originalString = dbProduct.getUntranslatedName(),
            originalLocaleId = dbProduct.getOriginalLocaleId(),
        )
    }

    override fun getUserTranslatedDescription(
        session: ReadSession,
        productToken: Token<PRODUCT>,
        userLocaleKey: LocaleKey,
    ): UserTranslatedString? {
        val dbProduct = productFetcher.findByToken(session, productToken)
        val description = dbProduct.getDescriptionForLocale(userLocaleKey)?.nullIfEmpty()
        return description?.let {
            UserTranslateStringUtils.createForLocale(
                translatedString = description,
                translatedLocaleId = userLocaleKey.toLocaleId(),
                originalString = dbProduct.getUntranslatedDescription(),
                originalLocaleId = dbProduct.getOriginalLocaleId(),
            )
        }
    }

    override fun getUserTranslatedMadeIn(
        madeInCountry: Country,
        originalLocaleKey: LocaleKey?,
        userLocaleKey: LocaleKey?,
    ): UserTranslatedString {
        val translatedCountryName = stringTranslator.getCountryName(madeInCountry)
        val translatedMessage = stringTranslator.get("brand_view.made_in", translatedCountryName)

        val originalMessage = originalLocaleKey?.let {
            val countryName = stringTranslator.getCountryName(
                localeKey = originalLocaleKey,
                country = madeInCountry,
            )

            stringTranslator.get(
                localeKey = originalLocaleKey,
                key = "brand_view.made_in",
                countryName,
            )
        }

        return UserTranslateStringUtils.createForLocale(
            translatedString = translatedMessage,
            translatedLocaleId = userLocaleKey?.toLocaleId(),
            originalString = originalMessage,
            originalLocaleId = originalLocaleKey?.toLocaleId(),
        )
    }
}
