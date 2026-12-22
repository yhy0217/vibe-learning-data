package com.faire.catalogs.pricing_parity.email.endpoint

import com.faire.api.ApiException.Companion.badRequest
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.comms_planner.braze.eventsender.BrazeEventResult
import com.faire.comms_planner.braze.eventsender.BrazeEventService
import com.faire.comms_planner.braze.eventsender.BrazeRecipientResolver
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.proto.catalogs.braze.SendCatalogsBrazeEventRequest
import com.faire.proto.catalogs.braze.SendCatalogsBrazeEventResponse
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import com.faire.validation.annotations.EnableInputValidation
import com.faire.vendor.braze.BrazeEventName
import com.faire.vendor.braze.BrazeIdentity
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.BRAZE)
@OpenForTesting
internal class SendCatalogsBrazeEventAction @Inject constructor(
    private val brazeEventService: BrazeEventService,
    private val brazeRecipientResolver: BrazeRecipientResolver,
) : WebAction {

    @Post("/api/catalogs/internal/braze-event/send")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.SEND_BRAZE_EVENTS])
    @LogRequest
    @EnableInputValidation
    fun sendBrazeEvent(
        @RequestBody request: SendCatalogsBrazeEventRequest,
    ): SendCatalogsBrazeEventResponse {
        val brandToken = request.brandToken!!.toToken<BRAND>()
        val eventName = try {
            BrazeEventName.valueOf(request.eventName!!)
        } catch (_: IllegalArgumentException) {
            throw badRequest("${request.eventName} couldn't be parsed to a BrazeEventName")
        }

        val recipient = brazeRecipientResolver.resolveForBrand(brandToken)
            ?: throw badRequest("No Braze recipient found for brand $brandToken")

        val result = brazeEventService.compileAndSendWithLocale(
            brazeIdentity = BrazeIdentity.UserToken(recipient.userToken),
            eventName = eventName,
            eventParametersJson = request.eventParametersJson!!,
            localeKey = recipient.localeKey,
            currencyLocaleKey = recipient.currencyLocaleKey,
        )

        val errorMessage = when (result) {
            is BrazeEventResult.Success -> null
            is BrazeEventResult.CompilationFailure -> "Compilation failed: ${result.message}"
            is BrazeEventResult.CompilationSkipped -> "Compilation skipped: ${result.message}"
            is BrazeEventResult.Failure -> "Failed: ${result.message}"
        }
        if (errorMessage != null) {
            throw badRequest(errorMessage)
        }

        return SendCatalogsBrazeEventResponse()
    }
}
