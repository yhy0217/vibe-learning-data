package com.faire.catalogs.pricing_parity.msrp_review.endpoint
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewAuditState
import com.faire.catalogs.pricing_parity.msrp_review.service.ListMsrpReviewAuditsFetcher
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.mapNotNullToSet
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.proto.data.UserRole
import com.faire.proto.pricing_parity.msrp_review.ListMsrpReviewAuditsRequest
import com.faire.proto.pricing_parity.msrp_review.ListMsrpReviewAuditsResponse
import com.faire.testing.OpenForTesting
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

private const val DEFAULT_PAGE_NUMBER = 1
private const val DEFAULT_PAGE_SIZE = 25
private const val MAX_PAGE_SIZE = 50

@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
@OpenForTesting
internal class ListMsrpReviewAuditsAction @Inject constructor(
    private val listMsrpReviewAuditsFetcher: ListMsrpReviewAuditsFetcher,
) : WebAction {
    @Post("/api/catalogs/admin/msrp-reviews/list-audits")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.MANAGE_PRICING_PARITY_VIOLATIONS])
    @LogRequest
    fun listMsrpReviewAudits(
        @RequestBody request: ListMsrpReviewAuditsRequest,
    ): ListMsrpReviewAuditsResponse {
        val pageNumber = request.paginationData?.pageNumber
            ?.takeIf { it > 0 }
            ?.coerceAtMost(Int.MAX_VALUE.toLong())
            ?.toInt()
            ?: DEFAULT_PAGE_NUMBER
        val pageSize = request.paginationData?.pageSize
            ?.takeIf { it > 0 }
            ?.coerceAtMost(MAX_PAGE_SIZE.toLong())
            ?.toInt()
            ?: DEFAULT_PAGE_SIZE

        val brandToken: Token<BRAND>? = request.brandToken
            ?.takeIf { it.isNotBlank() }
            ?.toToken()

        val states = request.states
            .mapNotNullToSet { MsrpReviewAuditState.fromProtoState(it) }

        return listMsrpReviewAuditsFetcher.listMsrpReviewAudits(
            brandToken = brandToken,
            states = states,
            isPaused = request.isPaused,
            hasEscalatedItems = request.hasEscalatedItems,
            pageNumber = pageNumber,
            pageSize = pageSize,
        )
    }
}
