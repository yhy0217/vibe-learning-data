package com.faire.catalogs.pricing_parity.msrp_appeals.endpoint
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.pricing_parity.msrp_appeals.service.GetMsrpAppealDetailService
import com.faire.common.Token
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT_APPEAL
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.proto.data.UserRole
import com.faire.proto.pricing_parity.msrp_review.MsrpAppealDetailsResponse
import com.faire.testing.OpenForTesting
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.PathParam
import misk.web.QueryParam
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

private const val DEFAULT_PAGE_NUMBER = 1
private const val DEFAULT_PAGE_SIZE = 25
private const val MAX_PAGE_SIZE = 50

/**
 * Returns per-appeal detail: the paginated per-option rows (selected for agent review, joined
 * against product_universe_product_option_prices for the price snapshot) plus the envelope fields
 * (reasons, brand_note, admin_note, decision).
 */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
@OpenForTesting
internal class GetMsrpAppealDetailAction @Inject constructor(
    private val getMsrpAppealDetailService: GetMsrpAppealDetailService,
) : WebAction {
    @Get("/api/catalogs/admin/msrp-reviews/appeals/{appeal_token}")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.MANAGE_PRICING_PARITY_VIOLATIONS])
    fun getMsrpAppealDetail(
        @PathParam("appeal_token") appealToken: Token<MSRP_REVIEW_AUDIT_APPEAL>,
        @QueryParam("page") page: Int?,
        @QueryParam("pageSize") pageSize: Int?,
    ): MsrpAppealDetailsResponse {
        val pageNumber = page?.takeIf { it > 0 } ?: DEFAULT_PAGE_NUMBER
        val effectivePageSize = pageSize
            ?.takeIf { it > 0 }
            ?.coerceAtMost(MAX_PAGE_SIZE)
            ?: DEFAULT_PAGE_SIZE
        return getMsrpAppealDetailService.getMsrpAppealDetail(
            appealToken = appealToken,
            pageNumber = pageNumber,
            pageSize = effectivePageSize,
        )
    }
}
