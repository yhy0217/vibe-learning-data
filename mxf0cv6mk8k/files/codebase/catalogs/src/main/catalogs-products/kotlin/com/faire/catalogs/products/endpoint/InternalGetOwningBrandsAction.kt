package com.faire.catalogs.products.endpoint

import com.faire.api.Docs
import com.faire.api.requireRequest
import com.faire.catalogs.proto.CatalogsRPCServiceInternalGetOwningBrandsBlockingServer
import com.faire.catalogs.proto.InternalGetOwningBrandsRequest
import com.faire.catalogs.proto.InternalGetOwningBrandsResponse
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.isValidTokenOf
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.misk.authentication.InferenceAccess
import com.faire.misk.authentication.ShippingAccess
import com.faire.product.OwningBrandCache
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@TagProductArea(ProductArea.PRODUCTS_API)
@OpenForTesting
internal class InternalGetOwningBrandsAction @Inject internal constructor(
    private val owningBrandCache: OwningBrandCache,
) : WebAction, CatalogsRPCServiceInternalGetOwningBrandsBlockingServer {

    @Docs(
        """
      Get the owning brands for a list of product tokens.
      This can be used to check permission on APIs that fetch or modify something related to a product.

      It is recommended to call this behind a cache since the resulting relationship is permanent and immutable.
      At most 1000 products are accepted in the request.
      """,
    )
    @ShippingAccess
    @BackendAccess
    @InferenceAccess
    @LogRequest
    override fun InternalGetOwningBrands(
        request: InternalGetOwningBrandsRequest,
    ): InternalGetOwningBrandsResponse {
        requireRequest(request.productTokens.size + request.optionTokens.size <= 1000) {
            "At most 1000 entities are accepted in the request"
        }
        requireRequest(request.productTokens.all { it.isValidTokenOf(PRODUCT) }) { "Malformed productTokens" }
        requireRequest(request.optionTokens.all { it.isValidTokenOf(PRODUCT_OPTION) }) { "Malformed optionTokens" }

        val productResults = owningBrandCache.getOwningBrands(
            request.productTokens.map { it.toToken<PRODUCT>() },
        )
        val optionResults = owningBrandCache.getOwningBrandForOptions(
            request.optionTokens.map { it.toToken<PRODUCT_OPTION>() },
        )

        return InternalGetOwningBrandsResponse(
            owningBrandProducts = productResults.map { (key, value) ->
                InternalGetOwningBrandsResponse.BrandProductPair(
                    brandToken = value.id,
                    productToken = key.id,
                )
            },
            owningBrandOptions = optionResults.map { (key, value) ->
                InternalGetOwningBrandsResponse.BrandOptionPair(
                    brandToken = value.id,
                    optionToken = key.id,
                )
            },
        )
    }
}
