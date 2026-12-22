package com.faire.catalogs.products.service

import com.faire.api.ApiException
import com.faire.catalogs.persistence.entities.DbCatalogProductSwatchPromotionBannerDismissed
import com.faire.catalogs.persistence.queries.ProductSwatchPromotionBannerDismissedQueries
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.session.SessionDataProvider
import com.faire.persistence.Transactor
import com.faire.product.ProductOwnershipChecker
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Helper to enable a brand dismiss a swatch promotion banner for one of their products.
 */
@Singleton
internal class SwatchPromotionBannerDismisser @Inject internal constructor(
    private val transactor: Transactor,
    private val sessionDataProvider: SessionDataProvider,
    private val productOwnershipChecker: ProductOwnershipChecker,
) {
    fun dismiss(productToken: Token<PRODUCT>) {
        val sessionData = sessionDataProvider.getOrThrow()
        if (sessionData.brandToken == null && sessionData.editingAsBrandToken == null) {
            throw ApiException.badRequest("Not in brand session")
        }
        productOwnershipChecker.checkProductOwner(sessionData, productToken)
        transactor.callPrimary { session ->
            if (ProductSwatchPromotionBannerDismissedQueries.dismissed(session, productToken)) {
                return@callPrimary
            }

            session.save(DbCatalogProductSwatchPromotionBannerDismissed(productToken))
        }
    }
}
