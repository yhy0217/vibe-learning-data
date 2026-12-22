package com.faire.catalogs.pricing_parity.msrp_review.endpoint
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewAuditDetailFetcher
import com.faire.common.Token
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.proto.data.UserRole
import com.faire.proto.pricing_parity.msrp_review.GetMsrpReviewAuditDetailResponse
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
 * Returns per-audit detail: the paginated item rows plus envelope fields (brand name, state,
 * paused/escalated indicators, BPO/QA pending counts).
 */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
@OpenForTesting
internal class GetMsrpReviewAuditDetailAction @Inject constructor(
    private val msrpReviewAuditDetailFetcher: MsrpReviewAuditDetailFetcher,
) : WebAction {
    @Get("/api/catalogs/admin/msrp-review-audits/{token}")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.MANAGE_PRICING_PARITY_VIOLATIONS])
    fun getMsrpReviewAuditDetail(
        @PathParam("token") token: Token<MSRP_REVIEW_AUDIT>,
        @QueryParam("page") page: Int?,
        @QueryParam("pageSize") pageSize: Int?,
    ): GetMsrpReviewAuditDetailResponse {
        val pageNumber = page?.takeIf { it > 0 } ?: DEFAULT_PAGE_NUMBER
        val effectivePageSize = pageSize
            ?.takeIf { it > 0 }
            ?.coerceAtMost(MAX_PAGE_SIZE)
            ?: DEFAULT_PAGE_SIZE
        return msrpReviewAuditDetailFetcher.getMsrpReviewAuditDetail(
            auditToken = token,
            pageNumber = pageNumber,
            pageSize = effectivePageSize,
        )
    }
}
