package com.faire.carts.actions

import com.faire.api.requireRequest
import com.faire.carts.CoreCartSetting.MULTI_BRAND_ACTIONS_MAX_CHECKOUT_BRAND_COUNT
import com.faire.carts.GetCartListSummaryService
import com.faire.carts.proto.GetCartListSummaryResponse
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.proto.data.UserRole
import com.faire.settings.Settings
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.QueryParam
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes.APPLICATION_JSON
import misk.web.mediatype.MediaTypes.APPLICATION_PROTOBUF

@Singleton
@TagProductArea(ProductArea.CART)
@OpenForTesting
internal class GetCartListSummaryAction @Inject constructor(
    private val settings: Settings,
    private val getCartListSummaryService: GetCartListSummaryService,
) : WebAction {
    @Get("/api/v2/carts/list-summary")
    @ResponseContentType(APPLICATION_JSON, APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.RETAILER])
    fun getCartListSummary(
        @QueryParam("brand_tokens") brandTokens: List<Token<BRAND>>?,
    ): GetCartListSummaryResponse {
        val maxBrandTokens = settings.get(MULTI_BRAND_ACTIONS_MAX_CHECKOUT_BRAND_COUNT)
        requireRequest((brandTokens?.size ?: 0) <= maxBrandTokens) { "Cannot request summary for more than $maxBrandTokens tokens" }

        return getCartListSummaryService.getCartSummary(brandTokens)
    }
}
