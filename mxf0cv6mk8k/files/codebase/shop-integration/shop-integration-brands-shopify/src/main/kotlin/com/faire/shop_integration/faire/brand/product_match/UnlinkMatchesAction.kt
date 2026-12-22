package com.faire.shop_integration.faire.brand.product_match

import com.faire.core.logging.LogRequest
import com.faire.core.logging.RateLimitAccessLogging
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.proto.data.UserRole
import com.faire.shop_integration.RetailerPosUnlinkMatchesResponse
import com.faire.shop_integration.web.WebConstants.API_BRAND_PATH
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Post
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.BRAND_INTEGRATIONS)
internal class UnlinkMatchesAction @Inject constructor(
    private val productOptionMatcher: BrandProductOptionMatcher,
) : WebAction {

    @Post("$API_BRAND_PATH/link/unlink-all-matches")
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @UserSession(allowedRoles = [UserRole.MAKER])
    @LogRequest
    fun unlinkMatches(): RetailerPosUnlinkMatchesResponse {
        val unlinkedCount = productOptionMatcher.unlinkAllMatches()

        return RetailerPosUnlinkMatchesResponse(unlinkedCount)
    }
}
