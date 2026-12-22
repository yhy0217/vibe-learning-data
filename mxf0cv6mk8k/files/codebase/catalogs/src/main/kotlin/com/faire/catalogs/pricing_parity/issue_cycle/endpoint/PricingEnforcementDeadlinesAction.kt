package com.faire.catalogs.pricing_parity.issue_cycle.endpoint

import com.faire.api.ApiException.Companion.unauthorized
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.pricing_parity.issue_cycle.service.PricingEnforcementDeadlineFetcher
import com.faire.catalogs.pricing_parity.issue_cycle.service.PricingEnforcementDeadlineService
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toDateTime
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.proto.data.UserRole
import com.faire.proto.pricing_parity.pricing_enforcement_deadlines.ExtendPricingEnforcementDeadlineRequest
import com.faire.proto.pricing_parity.pricing_enforcement_deadlines.ExtendPricingEnforcementDeadlineResponse
import com.faire.proto.pricing_parity.pricing_enforcement_deadlines.GetPricingEnforcementDeadlineResponse
import com.faire.testing.OpenForTesting
import com.faire.validation.annotations.EnableInputValidation
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.PathParam
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
@OpenForTesting
internal class PricingEnforcementDeadlinesAction @Inject constructor(
    private val deadlineService: PricingEnforcementDeadlineService,
    private val deadlineFetcher: PricingEnforcementDeadlineFetcher,
    private val sessionDataProvider: SessionDataProvider,
) : WebAction {
    @Get("/api/catalogs/admin/pricing-enforcement-deadlines/{brand_token}")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.MANAGE_PRICING_PARITY_VIOLATIONS])
    fun getPricingEnforcementDeadline(
        @PathParam("brand_token") brandToken: Token<BRAND>,
    ): GetPricingEnforcementDeadlineResponse = GetPricingEnforcementDeadlineResponse(
        deadline = deadlineFetcher.fetch(brandToken),
    )

    @Post("/api/catalogs/admin/pricing-enforcement-deadlines/{brand_token}/extend")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.MANAGE_PRICING_PARITY_VIOLATIONS])
    @EnableInputValidation
    @LogRequest
    fun extendPricingEnforcementDeadline(
        @PathParam("brand_token") brandToken: Token<BRAND>,
        @RequestBody request: ExtendPricingEnforcementDeadlineRequest,
    ): ExtendPricingEnforcementDeadlineResponse {
        PricingEnforcementDeadlineRequestValidator.validateExtendRequest(request)
        val actorUserToken = sessionDataProvider.getOrThrow().userToken ?: throw unauthorized()

        deadlineService.extendDeadline(
            brandToken = brandToken,
            newDeadlineAt = request.newDeadlineAt!!.toDateTime(),
            reason = request.reason!!,
            actorUserToken = actorUserToken,
        )

        return ExtendPricingEnforcementDeadlineResponse(
            deadline = deadlineFetcher.fetch(brandToken),
        )
    }
}
