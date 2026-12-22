package com.faire.catalogs.product_change_history.service.persistence

import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.product_change_history.service.recording.ProductChangeHistoryReferenceFetcher
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.PRODUCT_CHANGE_HISTORY)
internal class CrdbProductChangeHistoryReferenceFetcher @Inject constructor(
    private val transactor: Transactor,
) : ProductChangeHistoryReferenceFetcher {

    override fun getProductOptionName(productOptionToken: Token<PRODUCT_OPTION>): String? {
        return transactor.callPrimaryReadOnly { session ->
            // Products with only 1 option have the name "Default", which should not be recorded.
            session.getByToken(DbCatalogProductOption::class, productOptionToken)
                ?.takeUnless { it.isDefaultOption() }
                ?.getUntranslatedName()
        }
    }
}
