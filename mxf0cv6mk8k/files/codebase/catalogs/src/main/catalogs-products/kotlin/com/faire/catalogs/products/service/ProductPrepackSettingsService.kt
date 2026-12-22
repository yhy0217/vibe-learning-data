package com.faire.catalogs.products.service

import com.faire.api.ApiException.Companion.notFound
import com.faire.catalogs.brand.api.ProductApiAuthorizationHelper
import com.faire.catalogs.persistence.prepack.entities.DbCatalogProductPrepackSettings
import com.faire.catalogs.persistence.prepack.queries.ProductPrepackSettingsQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.sale_state.service.ProductSaleAndOrderabilityRecomputer
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.ProductPrepackSettingsExtensions
import com.faire.core.session.SessionDataProvider
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.proto.data.ProductPrepackSettings
import com.faire.proto.data.UpsertProductPrepackSettingsRequest
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.PREPACKS)
@OpenForTesting
internal class ProductPrepackSettingsService @Inject constructor(
    private val transactor: Transactor,
    private val factory: DbCatalogProductPrepackSettings.Factory,
    private val authorizationHelper: ProductApiAuthorizationHelper,
    private val sessionDataProvider: SessionDataProvider,
    private val productBrandAvailabilityManager: ProductBrandAvailabilityManager,
    private val productSaleAndOrderabilityRecomputer: ProductSaleAndOrderabilityRecomputer,
) {
    fun upsertSettings(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        request: UpsertProductPrepackSettingsRequest,
    ): ProductPrepackSettings {
        validateAccess(brandToken, productToken)

        val enableOpenSizing = request.enableOpenSizingForUnpublishedPrePacks!!

        return transactor.callPrimary { session ->
            val dbExistingSettings = ProductPrepackSettingsQueries.findByProductToken(session, productToken)
            val settings = if (dbExistingSettings != null) {
                val changed = dbExistingSettings.enableOpenSizingForUnpublishedPrePacks != enableOpenSizing
                dbExistingSettings.enableOpenSizingForUnpublishedPrePacks = enableOpenSizing
                session.update(dbExistingSettings)
                if (changed) {
                    recomputeAvailability(session, productToken)
                }
                dbExistingSettings.toProto()
            } else {
                val created = factory.create(
                    session = session,
                    productToken = productToken,
                    enableOpenSizingForUnpublishedPrePacks = enableOpenSizing,
                )
                recomputeAvailability(session, productToken)
                created.toProto()
            }
            settings
        }
    }

    /**
     * This setting feeds each option's persisted `brand_availability` (draft-only options are excluded from sale
     * when open sizing is off). Nothing else recomputes on a settings write, so without this the stored
     * availability stays stale until an unrelated product, prepack, or inventory update happens to recalculate
     * it — leaving the tile purchasable while the PDP refuses to sell.
     *
     * Same two-step as `ProductManager`'s product-level-field path: `recomputeProductAvailability` alone would
     * re-derive nothing for a product that is neither open sizing nor sold in (published) prepacks — it echoes
     * each option's stored availability back — so options previously excluded by this setting could never be
     * restored when it is turned back on. [ProductBrandAvailabilityManager.recomputeOptionAvailabilities]
     * re-derives each option from its inventory first, then the product-level pass re-applies the exclusion
     * overlay and the roll-up.
     *
     * [ProductSaleAndOrderabilityRecomputer.recompute] needs the identical two-step reasoning applied to
     * `states.state`: it is the only path that re-applies
     * `ProductSaleStateManager`'s own draft-only-option exclusion overlay, so without it, flipping this setting
     * back on would leave previously-paused options stuck `SALES_PAUSED` forever — nothing else re-derives their
     * sale state once a settings write (rather than a prepack or inventory change) is what flipped the rule.
     */
    private fun recomputeAvailability(session: WriteSession, productToken: Token<PRODUCT>) {
        val dbProduct = ProductQueries.findByToken(session, productToken)
        productBrandAvailabilityManager.recomputeOptionAvailabilities(session, dbProduct)
        productBrandAvailabilityManager.recomputeProductAvailability(session, dbProduct)
        productSaleAndOrderabilityRecomputer.recompute(
            session = session,
            dbProduct = dbProduct,
            shouldNotifyBackInStock = true,
        )
        session.update(dbProduct)
    }

    fun getSettings(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
    ): ProductPrepackSettings {
        validateAccess(brandToken, productToken)

        return transactor.callPrimaryReadOnly { session ->
            val dbExistingSettings = ProductPrepackSettingsQueries.findByProductToken(session, productToken)
            dbExistingSettings?.toProto()
                ?: ProductPrepackSettingsExtensions.getDefaultSettings(productToken)
        }
    }

    private fun validateAccess(brandToken: Token<BRAND>, productToken: Token<PRODUCT>) {
        val sessionData = sessionDataProvider.getOrThrow()
        if (!sessionData.isUserOf(brandToken)) {
            throw notFound(entityToken = brandToken, message = "Product not found")
        }
        authorizationHelper.checkCallerAccessToProduct(productToken, sessionData)
    }
}
