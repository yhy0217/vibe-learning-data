// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product.translation

import com.faire.address.Country
import com.faire.common.Descriptions.MAX_PRODUCT_DESCRIPTION_LENGTH
import com.faire.common.Descriptions.truncate
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.UserTranslateStringUtils
import com.faire.common.nullIfEmpty
import com.faire.core.localization.DynamoLocalizedFieldFetcher
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.persistence.ReadSession
import com.faire.product.DbBackendProduct
import com.faire.product.ProductQueries
import com.faire.proto.data.UserTranslatedString
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Fetches user translations for a product.
 */
@Singleton
internal class BackendProductUserTranslationFetcher @Inject constructor(
    private val dynamoLocalizedFieldFetcher: DynamoLocalizedFieldFetcher,
    private val stringTranslator: StringTranslator,
) : ProductUserTranslationFetcher {
    override fun getUserTranslatedName(
        session: ReadSession,
        productToken: Token<PRODUCT>,
        userLocaleKey: LocaleKey,
    ): UserTranslatedString {
        val dbProduct = ProductQueries.findByToken(session, productToken)
        val name = dynamoLocalizedFieldFetcher.fetchLocalizedFieldFromDynamo(
            entity = dbProduct,
            sourceProperty = DbBackendProduct::name,
            localeKey = userLocaleKey,
        )?.nullIfEmpty() ?: dbProduct.getNameForLocale(userLocaleKey)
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
        val dbProduct = ProductQueries.findByToken(session, productToken)
        val description = dynamoLocalizedFieldFetcher.fetchLocalizedFieldFromDynamo(
            entity = dbProduct,
            sourceProperty = DbBackendProduct::description,
            localeKey = userLocaleKey,
        )?.nullIfEmpty()?.let { truncate(it, MAX_PRODUCT_DESCRIPTION_LENGTH) }
            ?: dbProduct.getDescriptionForLocale(userLocaleKey)
        return description?.nullIfEmpty()?.let {
            UserTranslateStringUtils.createForLocale(
                translatedString = it,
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
