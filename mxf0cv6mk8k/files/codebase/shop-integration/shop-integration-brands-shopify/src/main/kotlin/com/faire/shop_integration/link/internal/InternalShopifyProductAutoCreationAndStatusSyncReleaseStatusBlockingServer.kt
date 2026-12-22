package com.faire.shop_integration.link.internal

import com.faire.api.requireRequestNotNull
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.retailers.pos.internal.GetBrandAutoCreationAndStatusSyncReleaseStatusRequest
import com.faire.retailers.pos.internal.RetailersPosInternalGetBrandAutoCreationAndStatusSyncReleaseStatusBlockingServer
import com.faire.shop_integration.GetBrandAutoCreationAndStatusSyncReleaseStatusResponse
import com.faire.shop_integration.faire.brand.catalog.sync.ProductAutoCreationAndStatusSyncReleaseHelper
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class InternalShopifyProductAutoCreationAndStatusSyncReleaseStatusBlockingServer @Inject constructor(
    private val productAutoCreationAndStatusSyncReleaseHelper: ProductAutoCreationAndStatusSyncReleaseHelper,
) : WebAction, RetailersPosInternalGetBrandAutoCreationAndStatusSyncReleaseStatusBlockingServer {
    @BackendAccess
    @LogRequest
    override fun GetBrandAutoCreationAndStatusSyncReleaseStatus(
        request: GetBrandAutoCreationAndStatusSyncReleaseStatusRequest,
    ): GetBrandAutoCreationAndStatusSyncReleaseStatusResponse {
        val brandToken: Token<BRAND> = requireRequestNotNull(request.brandToken) { "brand token is required" }.toToken()

        return GetBrandAutoCreationAndStatusSyncReleaseStatusResponse(
            isReleased = productAutoCreationAndStatusSyncReleaseHelper.isReleasedForBrand(brandToken),
            releaseStatusBucket = productAutoCreationAndStatusSyncReleaseHelper.getBucketForBrand(brandToken),
        )
    }
}
