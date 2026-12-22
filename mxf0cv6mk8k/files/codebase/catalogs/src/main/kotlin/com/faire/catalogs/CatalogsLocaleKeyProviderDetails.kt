package com.faire.catalogs

import com.faire.catalogs.persistence.queries.BrandQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.localization.LocaleKeyProviderDetails
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CatalogsLocaleKeyProviderDetails @Inject constructor(
    private val transactor: Transactor,
) : LocaleKeyProviderDetails() {

    override fun getEditAsBrandLocaleKey(editAsBrandToken: Token<BRAND>): LocaleKey? {
        return transactor.callPrimaryReadOnly { session ->
            BrandQueries.getBrandOwnerLocaleKey(session, editAsBrandToken)
        }
    }
}
