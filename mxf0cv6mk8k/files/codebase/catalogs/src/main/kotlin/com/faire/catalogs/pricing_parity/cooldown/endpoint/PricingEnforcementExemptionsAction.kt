package com.faire.catalogs.pricing_parity.cooldown.endpoint

import com.faire.api.ApiException.Companion.unauthorized
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.pricing_parity.cooldown.endpoint.PricingEnforcementExemptionRequestValidator.validateGrantRequest
import com.faire.catalogs.pricing_parity.cooldown.endpoint.PricingEnforcementExemptionRequestValidator.validateRevokeRequest
import com.faire.catalogs.pricing_parity.cooldown.service.BrandPricingIssueCooldownService
import com.faire.catalogs.pricing_parity.cooldown.service.toProto
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toDateTime
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.core.time.Clock
import com.faire.proto.data.UserRole
import com.faire.proto.pricing_parity.pricing_enforcement_exemptions.GetPricingEnforcementCooldownStateResponse
import com.faire.proto.pricing_parity.pricing_enforcement_exemptions.GrantPricingEnforcementExemptionRequest
import com.faire.proto.pricing_parity.pricing_enforcement_exemptions.GrantPricingEnforcementExemptionResponse
import com.faire.proto.pricing_parity.pricing_enforcement_exemptions.PricingProgramCooldown
import com.faire.proto.pricing_parity.pricing_enforcement_exemptions.RevokePricingEnforcementExemptionRequest
import com.faire.proto.pricing_parity.pricing_enforcement_exemptions.RevokePricingEnforcementExemptionResponse
import com.faire.testing.OpenForTesting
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

private val EXEMPTION_PROGRAMS: Set<PricingProgram> = PricingProgram.entries.toSet()

@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
@OpenForTesting
internal class PricingEnforcementExemptionsAction @Inject constructor(
    private val brandPricingIssueCooldownService: BrandPricingIssueCooldownService,
    private val sessionDataProvider: SessionDataProvider,
    private val clock: Clock,
) : WebAction {
    @Get("/api/catalogs/admin/pricing-enforcement-exemptions/{brand_token}")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.MANAGE_PRICING_PARITY_VIOLATIONS])
    fun getPricingEnforcementCooldownState(
        @PathParam("brand_token") brandToken: Token<BRAND>,
    ): GetPricingEnforcementCooldownStateResponse = GetPricingEnforcementCooldownStateResponse(
        cooldowns = toPricingProgramCooldowns(brandToken),
    )

    @Post("/api/catalogs/admin/pricing-enforcement-exemptions/{brand_token}/grant")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.MANAGE_PRICING_PARITY_VIOLATIONS])
    @LogRequest
    fun grantPricingEnforcementExemption(
        @PathParam("brand_token") brandToken: Token<BRAND>,
        @RequestBody request: GrantPricingEnforcementExemptionRequest,
    ): GrantPricingEnforcementExemptionResponse {
        validateGrantRequest(request = request, now = clock.currentDateTime())
        val actorUserToken = sessionDataProvider.getOrThrow().userToken ?: throw unauthorized()

        brandPricingIssueCooldownService.setExemption(
            brandToken = brandToken,
            programs = EXEMPTION_PROGRAMS,
            expiresAt = request.expiresAt!!.toDateTime(),
            actorUserToken = actorUserToken,
            reason = request.reason!!,
        )

        return GrantPricingEnforcementExemptionResponse(
            cooldowns = toPricingProgramCooldowns(brandToken),
        )
    }

    @Post("/api/catalogs/admin/pricing-enforcement-exemptions/{brand_token}/revoke")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.MANAGE_PRICING_PARITY_VIOLATIONS])
    @LogRequest
    fun revokePricingEnforcementExemption(
        @PathParam("brand_token") brandToken: Token<BRAND>,
        @RequestBody request: RevokePricingEnforcementExemptionRequest,
    ): RevokePricingEnforcementExemptionResponse {
        validateRevokeRequest(request)
        val actorUserToken = sessionDataProvider.getOrThrow().userToken ?: throw unauthorized()

        brandPricingIssueCooldownService.revokeExemption(
            brandToken = brandToken,
            programs = EXEMPTION_PROGRAMS,
            actorUserToken = actorUserToken,
            reason = request.reason!!,
        )

        return RevokePricingEnforcementExemptionResponse(
            cooldowns = toPricingProgramCooldowns(brandToken),
        )
    }

    private fun toPricingProgramCooldowns(brandToken: Token<BRAND>): List<PricingProgramCooldown> {
        val cooldowns = brandPricingIssueCooldownService.getCooldownsUncached(brandToken)
        return cooldowns.cooldownExpirations
            .toSortedMap()
            .map { (program, expiresAt) ->
                PricingProgramCooldown(
                    program = program.toProto(),
                    expiresAt = expiresAt.millis,
                    type = cooldowns.cooldownTypes[program].toProto(),
                )
            }
    }
}
