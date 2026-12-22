package com.faire.shop_integration.faire.brand.admin

import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.proto.data.UserRole
import com.faire.shop_integration.AdminConstants.BRAND_ADMIN_URL_ROOT
import com.faire.shop_integration.AdminGetBrandSummaryResponse
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.link.brand.BrandLinkSummarizer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.PathParam
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.BRAND_INTEGRATIONS)
internal class AdminGetBrandSummaryAction @Inject constructor(
    private val brandLinkSummarizer: BrandLinkSummarizer,
    private val linkScoping: BrandLinkScoping,
) : WebAction {
    @Get("$BRAND_ADMIN_URL_ROOT/{brand_token}/summary")
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.ADMIN, UserRole.MAKER_EDITOR])
    @RequiredCapabilities([CapabilityEnum.RETAILERS_POS_DEBUGGING])
    fun handleRequest(
        @PathParam("brand_token") brandToken: String,
    ): AdminGetBrandSummaryResponse {
        return linkScoping.inFaireBrandScope(brandToken.toToken(), false) {
            getBrandSummaryResponse()
        }
    }

    private fun getBrandSummaryResponse(): AdminGetBrandSummaryResponse {
        val brandSummaryResult = brandLinkSummarizer.getBrandLinkSummaryForAdmin()

        return AdminGetBrandSummaryResponse(
            summary = brandSummaryResult.summary,
            contentSyncFieldEnabledTimestamps = brandSummaryResult.contentSyncFieldEnabledTimestamps,
        )
    }
}
