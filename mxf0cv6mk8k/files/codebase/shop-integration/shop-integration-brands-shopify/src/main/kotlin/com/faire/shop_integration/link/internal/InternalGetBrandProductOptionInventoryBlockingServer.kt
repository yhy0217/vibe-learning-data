package com.faire.shop_integration.link.internal

import com.faire.api.requireRequestNotNull
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.common.OperationalDoc
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.CatalogsAccess
import com.faire.retailers.pos.internal.GetBrandProductOptionInventoryRequest
import com.faire.retailers.pos.internal.GetBrandProductOptionInventoryResponse
import com.faire.retailers.pos.internal.RetailersPosInternalGetBrandProductOptionInventoryBlockingServer
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.exceptions.BadRequestException
import misk.web.actions.WebAction

private const val MAX_PRODUCT_OPTION_TOKENS = 500

@OperationalDoc(
    purpose = """
        Returns the available quantity of Faire product options as reported by the brand's linked Shopify store,
        summed across Shopify locations. Called by catalogs when it needs the Shopify-side stock of options
        that are matched to Shopify variants.
    """,
    failureImpact = """
        Callers receive an error and fall back to the inventory Faire already holds; the call is not retried
        by this service. Brands without an active Shopify link get an empty response. No financial impact.
    """,
)
@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_INVENTORY_SYNC)
internal class InternalGetBrandProductOptionInventoryBlockingServer @Inject constructor(
    private val brandLinkScoping: BrandLinkScoping,
    private val brandProductOptionInventoryService: BrandProductOptionInventoryService,
) : WebAction, RetailersPosInternalGetBrandProductOptionInventoryBlockingServer {

    @CatalogsAccess
    @LogRequest
    override fun GetBrandProductOptionInventory(
        request: GetBrandProductOptionInventoryRequest,
    ): GetBrandProductOptionInventoryResponse {
        val brandToken = requireRequestNotNull(request.brandToken?.toToken<BRAND>()) {
            "brand token required"
        }
        if (request.productOptionTokens.isEmpty()) {
            return GetBrandProductOptionInventoryResponse()
        }
        if (request.productOptionTokens.size > MAX_PRODUCT_OPTION_TOKENS) {
            throw BadRequestException("too many product option tokens")
        }

        return brandLinkScoping.inFaireBrandScope(brandToken, useReplica = false) {
            if (brandLinkScoping.brandLinkIdOrNull() == null || brandLinkScoping.posType != RetailerPosType.SHOPIFY) {
                return@inFaireBrandScope GetBrandProductOptionInventoryResponse()
            }

            val productOptionTokens = request.productOptionTokens.map { it.toToken<PRODUCT_OPTION>() }
            val quantityByProductOptionToken = brandProductOptionInventoryService
                .getAvailableQuantityByProductOptionToken(
                    brandLinkId = brandLinkScoping.brandLinkId,
                    posLinkId = brandLinkScoping.posLinkId,
                    productOptionTokens = productOptionTokens,
                )
            return@inFaireBrandScope GetBrandProductOptionInventoryResponse(
                productOptionTokenToAvailableQuantity = quantityByProductOptionToken,
            )
        }
    }
}
