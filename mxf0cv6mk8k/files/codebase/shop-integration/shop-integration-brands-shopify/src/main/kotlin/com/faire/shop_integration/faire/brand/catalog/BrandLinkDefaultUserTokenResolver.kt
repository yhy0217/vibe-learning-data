package com.faire.shop_integration.faire.brand.catalog

import com.faire.api.ApiException.Companion.badRequest
import com.faire.common.Token
import com.faire.common.TokenType.USER
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.shop_integration.faire.brand.BrandLinkDefaultUserTokenQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)

@Singleton
internal class BrandLinkDefaultUserTokenResolver @Inject internal constructor(
    private val transactor: Transactor,
) {
    fun resolveOrThrow(brandLinkId: Id<DbBrandLink>): Token<USER> {
        return transactor.callPrimaryReadOnly { session ->
            BrandLinkDefaultUserTokenQueries.findDefaultUserToken(session, brandLinkId)?.userToken
        } ?: run {
            logger.warn(
                "No default user token found for brand link",
                CustomLogDetails.metadata("brandLinkId" to brandLinkId.toString()),
            )
            throw badRequest(
                "No default Faire user is associated with this Shopify integration link. " +
                    "Please disconnect and reconnect your Faire account in the Faire Sales Channel app, then retry.",
            )
        }
    }
}
