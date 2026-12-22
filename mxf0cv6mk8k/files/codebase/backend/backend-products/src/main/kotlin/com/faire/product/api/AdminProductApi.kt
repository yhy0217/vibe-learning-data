// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product.api

import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.product.AdminProductReadService
import com.faire.proto.admin.AdminProductInfoResponse
import com.faire.proto.data.UserRole
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.ws.rs.GET
import javax.ws.rs.Path
import javax.ws.rs.PathParam
import javax.ws.rs.Produces
import javax.ws.rs.core.MediaType

/**
 * Defines product API for interacting with products in admin v2.
 */
@Singleton
@Path("/api/admin/product")
@TagProductArea(ProductArea.PRODUCTS)
internal class AdminProductApi @Inject constructor(
    private val adminProductReadService: AdminProductReadService,
) {
    /** Fetch product details for retailers relevant to the admin v2 page */
    @GET
    @Path("/{product_token}")
    @UserSession([UserRole.ADMIN])
    @Produces(MediaType.APPLICATION_JSON)
    @RequiredCapabilities([CapabilityEnum.READ_CATALOG_PRODUCTS])
    fun getProduct(
        // The token of the product to retrieve. Required
        @PathParam("product_token") productToken: Token<PRODUCT>,
    ): AdminProductInfoResponse {
        return adminProductReadService.fetch(productToken)
    }
}
