package com.faire.brand_page

import com.faire.brand.seams.BrandPageBrandDescriptionFetcher
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.UserTranslateStringUtils
import com.faire.layout.persistence.BrandQueries
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.proto.data.UserTranslatedString
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Returns the brand's raw description with no translation metadata, for every locale, until
 * `brands_localized_data` is replicated. Reading the localized row (and `originalLocaleId` from the translation
 * sources) comes with that replica. An unknown brand throws notFound.
 */
@Singleton
internal class LayoutBrandPageBrandDescriptionFetcher @Inject constructor(
    private val transactor: Transactor,
) : BrandPageBrandDescriptionFetcher {
    override fun getUserTranslatedDescription(brandToken: Token<BRAND>, localeKey: LocaleKey): UserTranslatedString? {
        return transactor.callReplicaReadOnly { session ->
            BrandQueries.findByToken(session, brandToken).description?.let { description ->
                UserTranslateStringUtils.createForLocale(
                    translatedString = description,
                    translatedLocaleId = null,
                    originalString = null,
                    originalLocaleId = null,
                )
            }
        }
    }
}
