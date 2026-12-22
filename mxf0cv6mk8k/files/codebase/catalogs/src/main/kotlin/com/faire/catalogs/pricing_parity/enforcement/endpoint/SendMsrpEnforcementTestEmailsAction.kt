package com.faire.catalogs.pricing_parity.enforcement.endpoint
import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.ApiException.Companion.notFound
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementTestEmailType
import com.faire.catalogs.pricing_parity.enforcement.service.SendMsrpEnforcementTestEmailsService
import com.faire.catalogs.pricing_parity.mispricing.service.MispricingIssueSourceMappings
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.env.Env
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.proto.data.UserRole
import com.faire.proto.data.product.pricing.MispricingIssueSource
import com.faire.proto.data.product.pricing.SendMsrpEnforcementTestEmailsRequest
import com.faire.proto.data.product.pricing.SendMsrpEnforcementTestEmailsRequest.EmailType
import com.faire.proto.data.product.pricing.SendMsrpEnforcementTestEmailsResponse
import com.faire.proto.data.product.pricing.SendMsrpEnforcementTestEmailsResponse.PreviewedEvent
import com.faire.testing.OpenForTesting
import com.faire.webserver.ExtraMediaTypes
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

/**
 * Temporary staging/prerelease-only endpoint that fires every MSRP enforcement Braze event with
 * mock data for a single brand so designers can preview the rendered emails. Returns 404 in any
 * other environment. See [SendMsrpEnforcementTestEmailsService] for the exact set of emails sent.
 */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
@OpenForTesting
internal class SendMsrpEnforcementTestEmailsAction @Inject constructor(
    private val env: Env,
    private val sendMsrpEnforcementTestEmailsService: SendMsrpEnforcementTestEmailsService,
    private val gson: Gson,
) : WebAction {

    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.ADMIN_EDIT_PRODUCTS])
    @Post("/api/catalogs/internal/send-msrp-enforcement-test-emails")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @LogRequest
    fun sendMsrpEnforcementTestEmails(
        @RequestBody request: SendMsrpEnforcementTestEmailsRequest,
    ): SendMsrpEnforcementTestEmailsResponse {
        if (!env.isStagingOrPrerelease) {
            throw notFound()
        }

        val brandToken = request.brandToken?.takeIf { it.isNotBlank() }
            ?.toToken<BRAND>()
            ?: throw badRequest("brand_token is required")

        val source = when (request.source) {
            null -> null
            MispricingIssueSource.MISPRICING_ISSUE_SOURCE_UNKNOWN ->
                throw badRequest("source must not be MISPRICING_ISSUE_SOURCE_UNKNOWN")
            else -> MispricingIssueSourceMappings.toProductUniverseProductOptionPriceSource(request.source)
        }
        val results = sendMsrpEnforcementTestEmailsService.sendTestEmails(
            brandToken = brandToken,
            source = source,
            emailTypes = request.emailTypes.mapTo(mutableSetOf()) { it.toTestEmailType() },
            previewOnly = request.previewOnly == true,
            egregiousPendingIssuesCount = request.egregiousPendingIssuesCount,
            nonEgregiousPendingIssuesCount = request.nonEgregiousPendingIssuesCount,
            upcomingDueOffsetDays = request.upcomingDueOffsetDays,
            pastDueOffsetDays = request.pastDueOffsetDays,
        )

        return SendMsrpEnforcementTestEmailsResponse(
            sentEvents = results.filter { it.previewPayload == null }.map { it.description },
            previewedEvents = results.mapNotNull { result ->
                val previewPayload = result.previewPayload ?: return@mapNotNull null
                PreviewedEvent(
                    eventDescription = result.description,
                    payloadJson = gson.toJson(previewPayload),
                )
            },
        )
    }

    private fun EmailType.toTestEmailType(): MsrpEnforcementTestEmailType = when (this) {
        EmailType.EMAIL_TYPE_UNKNOWN -> throw badRequest("email_types must not contain EMAIL_TYPE_UNKNOWN")
        EmailType.OUTREACH -> MsrpEnforcementTestEmailType.OUTREACH
        EmailType.REMINDER_FIRST -> MsrpEnforcementTestEmailType.REMINDER_FIRST
        EmailType.PRODUCTS_DOWNRANKED -> MsrpEnforcementTestEmailType.PRODUCTS_DOWNRANKED
        EmailType.RECURRING_REMINDER -> MsrpEnforcementTestEmailType.RECURRING_REMINDER
        EmailType.APPEAL_REJECTED_BEFORE_DOWNRANKING ->
            MsrpEnforcementTestEmailType.APPEAL_REJECTED_BEFORE_DOWNRANKING
        EmailType.APPEAL_REJECTED_AFTER_DOWNRANKING ->
            MsrpEnforcementTestEmailType.APPEAL_REJECTED_AFTER_DOWNRANKING
        EmailType.APPEAL_ACCEPTED_NOT_FLAGGED_BY_MISTAKE ->
            MsrpEnforcementTestEmailType.APPEAL_ACCEPTED_NOT_FLAGGED_BY_MISTAKE
        EmailType.APPEAL_ACCEPTED_FLAGGED_BY_MISTAKE ->
            MsrpEnforcementTestEmailType.APPEAL_ACCEPTED_FLAGGED_BY_MISTAKE
        EmailType.APPEAL_ACCEPTED_NOT_FLAGGED_BY_MISTAKE_RESTORATION_EXPECTED ->
            MsrpEnforcementTestEmailType.APPEAL_ACCEPTED_NOT_FLAGGED_BY_MISTAKE_RESTORATION_EXPECTED
        EmailType.APPEAL_ACCEPTED_FLAGGED_BY_MISTAKE_RESTORATION_EXPECTED ->
            MsrpEnforcementTestEmailType.APPEAL_ACCEPTED_FLAGGED_BY_MISTAKE_RESTORATION_EXPECTED
    }
}
