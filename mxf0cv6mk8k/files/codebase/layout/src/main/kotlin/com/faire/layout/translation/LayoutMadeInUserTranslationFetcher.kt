package com.faire.layout.translation

import com.faire.address.Country
import com.faire.common.UserTranslateStringUtils
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.product.translation.MadeInUserTranslationFetcher
import com.faire.proto.data.UserTranslatedString
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutMadeInUserTranslationFetcher @Inject constructor(
    private val stringTranslator: StringTranslator,
) : MadeInUserTranslationFetcher {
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
