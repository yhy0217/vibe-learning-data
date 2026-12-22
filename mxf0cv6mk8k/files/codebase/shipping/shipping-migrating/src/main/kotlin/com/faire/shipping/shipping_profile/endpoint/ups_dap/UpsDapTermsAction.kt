package com.faire.shipping.shipping_profile.endpoint.ups_dap

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.ApiException.Companion.unauthorized
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.TokenType.ADDRESS
import com.faire.common.toToken
import com.faire.core.common.OperationalDoc
import com.faire.core.logging.LogRequest
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.persistence.MigratingEntityRouter
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole
import com.faire.proto.shipping.api.GetUpsDapTermsStateResponse
import com.faire.proto.shipping.api.UpdateUpsDapTermsRequest
import com.faire.proto.shipping.api.UpdateUpsDapTermsResponse
import com.faire.proto.shipping.api.UpsDapTermsState
import com.faire.shipping.authorization.ShippingOwnershipVerifier
import com.faire.shipping.migrations.infra.MainShippingDbMigrationConfiguration
import com.faire.shipping.ups_dap.service.UpsDapCarrierAccountService
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.Post
import misk.web.QueryParam
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

private val logger = Logger.getLogger(ProductArea.SHIPPING)

@TagProductArea(ProductArea.SHIPPING)
@Singleton
@OpenForTesting
internal class UpsDapTermsAction @Inject constructor(
    private val upsDapCarrierAccountService: UpsDapCarrierAccountService,
    private val sessionDataProvider: SessionDataProvider,
    private val shippingOwnershipVerifier: ShippingOwnershipVerifier,
    private val migratingEntityRouter: MigratingEntityRouter,
) : WebAction {

    @OperationalDoc(
        purpose = """
            Returns the UPS DAP terms acceptance state for the authenticated brand and shipping address.
        """,
        failureImpact = """
            Brands cannot check their UPS DAP terms state in the shipping flow, which can block them from seeing or
            completing the UPS DAP terms prompt before buying UPS DAP shipping labels. Existing carrier accounts and
            labels are unaffected.
        """,
    )
    @EndpointPriority(Priority.NORMAL)
    @Get("/api/v3/shipping/ups-dap/get-terms-state")
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.MAKER])
    @RequiredCapabilities([CapabilityEnum.BUY_SHIPPING_RATE])
    fun getUpsDapTerms(
        @QueryParam("brand_token") brandToken: String?,
        @QueryParam("address_token") addressToken: String?,
    ): GetUpsDapTermsStateResponse {
        val sessionBrandToken = sessionDataProvider.get()?.brandToken ?: throw unauthorized()

        requireNotNull(brandToken) { "brandToken is required" }
        requireNotNull(addressToken) { "addressToken is required" }

        shippingOwnershipVerifier.verifyBrandOwnership(sessionBrandToken)

        migratingEntityRouter.route(MainShippingDbMigrationConfiguration, sessionBrandToken)

        val addressTokenParsed = addressToken.toToken<ADDRESS>()

        val carrierAccount = upsDapCarrierAccountService.getCarrierAccount(
            brandToken = sessionBrandToken,
            addressToken = addressTokenParsed,
        )

        val termsState = carrierAccount?.termsState

        logger.info(
            message = "Retrieved UPS DAP terms state",
            metadata = mapOf(
                "brandToken" to sessionBrandToken.id,
                "addressToken" to addressToken,
                "termsState" to (termsState?.name ?: "null"),
            ),
        )

        return GetUpsDapTermsStateResponse(termsState = termsState)
    }

    @OperationalDoc(
        purpose = """
            Records the authenticated brand's acceptance or declination of UPS DAP terms for a shipping address's UPS
            DAP carrier account.
        """,
        failureImpact = """
            Brands cannot accept or decline UPS DAP terms for that shipping address; brands that have not yet accepted
            terms are blocked from purchasing UPS DAP shipping labels until the update succeeds.
        """,
    )
    @EndpointPriority(Priority.NORMAL)
    @Post("/api/v3/shipping/ups-dap/update-terms")
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.MAKER])
    @RequiredCapabilities([CapabilityEnum.BUY_SHIPPING_RATE])
    @LogRequest
    fun updateUpsDapTerms(
        @RequestBody request: UpdateUpsDapTermsRequest,
    ): UpdateUpsDapTermsResponse {
        val brandToken = sessionDataProvider.get()?.brandToken ?: throw unauthorized()

        requireNotNull(request.brandToken) { "brandToken is required" }
        requireNotNull(request.addressToken) { "addressToken is required" }
        requireNotNull(request.termsState) { "termsState is required" }

        shippingOwnershipVerifier.verifyBrandOwnership(brandToken)

        // Route this brand-keyed write to the correct database for the whole action scope before any
        // DbBrandShippingAddressUpsDapCarrierAccount write happens in the called service.
        migratingEntityRouter.route(MainShippingDbMigrationConfiguration, brandToken)

        val addressToken = request.addressToken!!.toToken<ADDRESS>()
        val termsState = request.termsState!!

        val result = when (termsState) {
            UpsDapTermsState.ACCEPTED -> {
                upsDapCarrierAccountService.acceptTermsForBrandShippingAddressCarrierAccount(
                    brandToken = brandToken,
                    addressToken = addressToken,
                )
            }
            UpsDapTermsState.DECLINED -> {
                upsDapCarrierAccountService.declineTermsForBrandShippingAddressCarrierAccount(
                    brandToken = brandToken,
                    addressToken = addressToken,
                )
            }
            UpsDapTermsState.UPS_DAP_TERMS_STATE_UNKNOWN, UpsDapTermsState.PENDING ->
                throw badRequest("termsState must be ACCEPTED or DECLINED")
        }

        logger.info(
            message = "Updated UPS DAP terms",
            metadata = mapOf(
                "brandToken" to brandToken.id,
                "addressToken" to addressToken.id,
                "termsState" to termsState.name,
            ),
        )

        return UpdateUpsDapTermsResponse(carrierAccount = result)
    }
}
