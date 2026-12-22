package com.faire.catalogs.products.actions

import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.persistence.Transactor
import com.faire.product.EnhancedProductFetcher
import com.faire.proto.data.UserRole
import com.faire.proto.products.GetProductResponse
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.PathParam
import misk.web.QueryParam
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

/**
 * This is a test-only action to simulate what a retailer might see from catalogs.  This is just to make it easier to
 * port tests from backend.
 *
 * Currently, catalogs is only intended to serve traffic to brands.  If that ever changes, we'll need a full port of
 * RealProductReadService to catalogs, etc.
 */
@Singleton
@TagProductArea(ProductArea.TEST)
@OpenForTesting
internal class GetProductAction @Inject constructor(
    private val enhancedProductFetcher: EnhancedProductFetcher,
    private val transactor: Transactor,
) : WebAction {
    @Get("/test/v3/product/{product_token}")
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.ALL])
    fun getProduct(
        @PathParam("product_token") productToken: String,
        // Whether to include inactive prepacks in the prepack list. By default, only active prepacks are included.
        @QueryParam("include_inactive_prepacks") includeInactivePrepacks: Boolean? = null,
        /* Whether to include options that are marked as "not for individual sale".
         * These are options that are used to build prepacks, and cannot be bought without a prepack.
         * By default they are not returned because they are not purchasable on their own. */
        @QueryParam("include_not_for_individual_sale_options") includeNotForIndividualSaleOptions: Boolean? = null,
    ): GetProductResponse {
        return transactor.callPrimaryReadOnly { session ->
            enhancedProductFetcher.getEnhancedProduct(
                session = session,
                productToken = productToken.toToken(),
                overrideLocaleKey = null,
                includeInactivePrepacks = includeInactivePrepacks == true,
                mergePrepacksIntoOptions = true,
                includeNotForIndividualSaleOptions = includeNotForIndividualSaleOptions == true,
                includeBackordered = false,
                includeTranslationOverrides = true,
            ).let { data ->
                GetProductResponse(
                    product = data.product,
                    userTranslatedProductName = data.userTranslatedProductName,
                    userTranslatedProductDescription = data.userTranslatedProductDescription,
                    userTranslatedProductMadeIn = data.userTranslatedProductMadeIn,
                    prePacks = data.prePacks.associateBy { it.token!! },
                    swatchPromotionBannerDismissed = data.swatchPromotionBannerDismissed,
                )
            }
        }
    }
}
