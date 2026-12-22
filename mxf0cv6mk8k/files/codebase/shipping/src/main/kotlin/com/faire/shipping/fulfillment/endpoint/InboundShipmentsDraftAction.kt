package com.faire.shipping.fulfillment.endpoint

import com.faire.api.ApiException
import com.faire.api.requireRequestNotNull
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole
import com.faire.proto.shipping.CancelInboundShipmentRequest
import com.faire.proto.shipping.CancelInboundShipmentResponse
import com.faire.proto.shipping.CreateInboundShipmentDraftRequest
import com.faire.proto.shipping.CreateInboundShipmentDraftResponse
import com.faire.proto.shipping.DeleteInboundShipmentDraftRequest
import com.faire.proto.shipping.DeleteInboundShipmentDraftResponse
import com.faire.proto.shipping.InboundShipmentDetails
import com.faire.proto.shipping.InboundShipmentSubmissionIssue
import com.faire.proto.shipping.SaveInboundShipmentDraftRequest
import com.faire.proto.shipping.SaveInboundShipmentDraftResponse
import com.faire.proto.shipping.SubmitInboundShipmentRequest
import com.faire.proto.shipping.SubmitInboundShipmentResponse
import com.faire.proto.shipping.UpdateInboundShipmentTrackingRequest
import com.faire.proto.shipping.UpdateInboundShipmentTrackingResponse
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentCanceller
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentDetailsReader
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentDraftCreator
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentDraftDeleter
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentDraftSaver
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentSubmitter
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentTrackingUpdater
import com.faire.testing.OpenForTesting
import com.faire.validation.annotations.EnableInputValidation
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
@OpenForTesting
internal class InboundShipmentsDraftAction @Inject constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val fulfillmentInboundShipmentDraftCreator: FulfillmentInboundShipmentDraftCreator,
    private val fulfillmentInboundShipmentDraftSaver: FulfillmentInboundShipmentDraftSaver,
    private val fulfillmentInboundShipmentDraftDeleter: FulfillmentInboundShipmentDraftDeleter,
    private val fulfillmentInboundShipmentDetailsReader: FulfillmentInboundShipmentDetailsReader,
    private val fulfillmentInboundShipmentSubmitter: FulfillmentInboundShipmentSubmitter,
    private val fulfillmentInboundShipmentCanceller: FulfillmentInboundShipmentCanceller,
    private val fulfillmentInboundShipmentTrackingUpdater: FulfillmentInboundShipmentTrackingUpdater,
) : WebAction {

    @EndpointPriority(Priority.NORMAL)
    @Post("/api/inbound-shipments/create")
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR])
    @RequiredCapabilities([CapabilityEnum.MANAGE_PRODUCT_INVENTORY])
    @EnableInputValidation
    @LogRequest
    fun createInboundShipmentDraft(
        @RequestBody request: CreateInboundShipmentDraftRequest,
    ): CreateInboundShipmentDraftResponse {
        val brandToken = requireBrandToken()
        val inboundShipmentToken = fulfillmentInboundShipmentDraftCreator.create(
            brandToken = brandToken,
            requestedDraft = InboundShipmentDraftRequestConverter.toDraft(request.inboundShipmentDraft),
        )
        return CreateInboundShipmentDraftResponse(
            inboundShipment = findDetails(brandToken, inboundShipmentToken),
        )
    }

    @EndpointPriority(Priority.NORMAL)
    @Post("/api/inbound-shipments/save")
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR])
    @RequiredCapabilities([CapabilityEnum.MANAGE_PRODUCT_INVENTORY])
    @EnableInputValidation
    @LogRequest
    fun saveInboundShipmentDraft(
        @RequestBody request: SaveInboundShipmentDraftRequest,
    ): SaveInboundShipmentDraftResponse {
        val brandToken = requireBrandToken()
        val inboundShipmentToken = requireInboundShipmentToken(request.inboundShipmentToken)
        fulfillmentInboundShipmentDraftSaver.save(
            brandToken = brandToken,
            inboundShipmentToken = inboundShipmentToken,
            requestedDraft = InboundShipmentDraftRequestConverter.toDraft(request.inboundShipmentDraft),
        )
        return SaveInboundShipmentDraftResponse(
            inboundShipment = findDetails(brandToken, inboundShipmentToken),
        )
    }

    @EndpointPriority(Priority.NORMAL)
    @Post("/api/inbound-shipments/submit")
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR])
    @RequiredCapabilities([CapabilityEnum.MANAGE_PRODUCT_INVENTORY])
    @EnableInputValidation
    @LogRequest
    fun submitInboundShipment(
        @RequestBody request: SubmitInboundShipmentRequest,
    ): SubmitInboundShipmentResponse {
        val brandToken = requireBrandToken()
        val inboundShipmentToken = requireInboundShipmentToken(request.inboundShipmentToken)
        val issues = fulfillmentInboundShipmentSubmitter.submit(
            brandToken = brandToken,
            inboundShipmentToken = inboundShipmentToken,
            requestedDraft = InboundShipmentDraftRequestConverter.toDraft(request.inboundShipmentDraft),
        )
        return SubmitInboundShipmentResponse(
            inboundShipment = findDetails(brandToken, inboundShipmentToken),
            issues = issues.map { issue ->
                InboundShipmentSubmissionIssue(
                    containerToken = issue.containerToken.id,
                    productOptionToken = issue.productOptionToken.id,
                    issueCode = issue.code.issueCode,
                )
            },
        )
    }

    @EndpointPriority(Priority.NORMAL)
    @Post("/api/inbound-shipments/delete")
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR])
    @RequiredCapabilities([CapabilityEnum.MANAGE_PRODUCT_INVENTORY])
    @EnableInputValidation
    @LogRequest
    fun deleteInboundShipmentDraft(
        @RequestBody request: DeleteInboundShipmentDraftRequest,
    ): DeleteInboundShipmentDraftResponse {
        fulfillmentInboundShipmentDraftDeleter.delete(
            brandToken = requireBrandToken(),
            inboundShipmentToken = requireInboundShipmentToken(request.inboundShipmentToken),
        )
        return DeleteInboundShipmentDraftResponse()
    }

    @EndpointPriority(Priority.NORMAL)
    @Post("/api/inbound-shipments/cancel")
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR])
    @RequiredCapabilities([CapabilityEnum.MANAGE_PRODUCT_INVENTORY])
    @EnableInputValidation
    @LogRequest
    fun cancelInboundShipment(
        @RequestBody request: CancelInboundShipmentRequest,
    ): CancelInboundShipmentResponse {
        val brandToken = requireBrandToken()
        val inboundShipmentToken = requireInboundShipmentToken(request.inboundShipmentToken)
        fulfillmentInboundShipmentCanceller.cancel(brandToken = brandToken, inboundShipmentToken = inboundShipmentToken)
        return CancelInboundShipmentResponse(inboundShipment = findDetails(brandToken, inboundShipmentToken))
    }

    @EndpointPriority(Priority.NORMAL)
    @Post("/api/inbound-shipments/update-tracking")
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR])
    @RequiredCapabilities([CapabilityEnum.MANAGE_PRODUCT_INVENTORY])
    @EnableInputValidation
    @LogRequest
    fun updateInboundShipmentTracking(
        @RequestBody request: UpdateInboundShipmentTrackingRequest,
    ): UpdateInboundShipmentTrackingResponse {
        val brandToken = requireBrandToken()
        val inboundShipmentToken = requireInboundShipmentToken(request.inboundShipmentToken)
        fulfillmentInboundShipmentTrackingUpdater.update(
            brandToken = brandToken,
            inboundShipmentToken = inboundShipmentToken,
            trackingUpdate = InboundShipmentTrackingRequestConverter.toTrackingUpdate(request),
        )
        return UpdateInboundShipmentTrackingResponse(
            inboundShipment = findDetails(brandToken, inboundShipmentToken),
        )
    }

    private fun findDetails(
        brandToken: Token<BRAND>,
        inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
    ): InboundShipmentDetails = fulfillmentInboundShipmentDetailsReader.findOrNull(brandToken, inboundShipmentToken)
        ?: throw ApiException.notFound(inboundShipmentToken, "Inbound shipment not found")

    private fun requireBrandToken(): Token<BRAND> = sessionDataProvider.getOrThrow().brandToken
        ?: throw ApiException.forbidden("Must be a brand session")

    private fun requireInboundShipmentToken(inboundShipmentToken: String?): Token<FULFILLMENT_INBOUND_SHIPMENT> =
        requireRequestNotNull(inboundShipmentToken) { "inboundShipmentToken is required" }
            .toToken<FULFILLMENT_INBOUND_SHIPMENT>()
}
