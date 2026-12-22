package com.faire.catalogs.pricing_parity.brand_penalty.endpoint

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.ApiException.Companion.unauthorized
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.pricing_parity.brand_penalty.restore.service.BrandStandingRestoreResult
import com.faire.catalogs.pricing_parity.brand_penalty.restore.service.BrandStandingRestorer
import com.faire.catalogs.pricing_parity.brand_penalty.restore.service.OutstandingViolation
import com.faire.catalogs.pricing_parity.brand_penalty.restore.service.OutstandingViolationType
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.proto.data.UserRole
import com.faire.proto.pricing_parity.brand_penalties.OutstandingBrandViolation
import com.faire.proto.pricing_parity.brand_penalties.RestoreBrandStandingRequest
import com.faire.proto.pricing_parity.brand_penalties.RestoreBrandStandingResponse
import com.faire.proto.pricing_parity.brand_penalties.RestoreBrandStandingResponse.Outcome
import com.faire.testing.OpenForTesting
import com.faire.validation.annotations.EnableInputValidation
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.PathParam
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

private const val BLANK_REASON_MESSAGE = "A reason is required to restore a brand's standing"

@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
@OpenForTesting
internal class RestoreBrandStandingAction @Inject constructor(
    private val brandStandingRestorer: BrandStandingRestorer,
    private val sessionDataProvider: SessionDataProvider,
) : WebAction {
    @Post("/api/catalogs/admin/brand-penalties/{brand_token}/restore")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.RESTORE_BRAND_STANDING])
    @EnableInputValidation
    @LogRequest
    fun restoreBrandStanding(
        @PathParam("brand_token") brandToken: Token<BRAND>,
        @RequestBody request: RestoreBrandStandingRequest,
    ): RestoreBrandStandingResponse {
        val userToken = sessionDataProvider.getOrThrow().userToken ?: throw unauthorized()
        val reason = request.reason?.takeIf { it.isNotBlank() }
            ?: throw badRequest(message = BLANK_REASON_MESSAGE, fieldName = "reason")
        val result = brandStandingRestorer.restore(brandToken = brandToken, removedBy = userToken, reason = reason)
        return when (result) {
            is BrandStandingRestoreResult.Refused -> RestoreBrandStandingResponse(
                outcome = Outcome.REFUSED_OUTSTANDING_VIOLATIONS,
                outstandingViolations = result.outstanding.map { it.toProto() },
            )
            is BrandStandingRestoreResult.Restored -> RestoreBrandStandingResponse(
                outcome = Outcome.RESTORED,
                removedPenaltyTokens = result.removedPenaltyTokens.map { it.id },
            )
            BrandStandingRestoreResult.NothingToRestore -> RestoreBrandStandingResponse(
                outcome = Outcome.NOTHING_TO_RESTORE,
            )
        }
    }

    private fun OutstandingViolation.toProto(): OutstandingBrandViolation = OutstandingBrandViolation(
        type = when (type) {
            OutstandingViolationType.MSRP_PRODUCT_DOWNRANK -> OutstandingBrandViolation.Type.MSRP_PRODUCT_DOWNRANK
            OutstandingViolationType.WSP_PRODUCT_DELISTING -> OutstandingBrandViolation.Type.WSP_PRODUCT_DELISTING
        },
        productToken = productToken.id,
    )
}
