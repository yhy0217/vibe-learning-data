package com.faire.shop_integration.link.internal

import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.misk.authentication.BrandsAccess
import com.faire.misk.authentication.CatalogsAccess
import com.faire.retailers.pos.internal.GetBrandLinkSummaryRequest
import com.faire.retailers.pos.internal.GetBrandLinkSummaryResponse
import com.faire.retailers.pos.internal.RetailersPosInternalGetBrandLinkSummaryBlockingServer
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.link.brand.BrandLinkSummarizer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.exceptions.BadRequestException
import misk.web.actions.WebAction

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_HOME)
internal class InternalGetBrandLinkSummaryBlockingServer @Inject constructor(
    private val linkScoping: BrandLinkScoping,
    private val brandLinkSummarizer: BrandLinkSummarizer,
) : WebAction, RetailersPosInternalGetBrandLinkSummaryBlockingServer {

    @BackendAccess
    @BrandsAccess
    @CatalogsAccess
    @LogRequest
    override fun GetBrandLinkSummary(request: GetBrandLinkSummaryRequest): GetBrandLinkSummaryResponse {
        val brandToken = request.brandToken?.toToken<BRAND>() ?: throw BadRequestException("brand token required")

        val summary = linkScoping.inFaireBrandScope(brandToken, false) {
            brandLinkSummarizer.getBrandSummary()
        }
        return GetBrandLinkSummaryResponse(summary = summary)
    }
}
