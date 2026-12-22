package com.faire.shipping.pallet_shipping.endpoint.retailer_preferences

import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole
import com.faire.proto.shipping.RetailerAddressPalletPreferenceList
import com.faire.shipping.pallet_shipping.service.retailer_preferences.RetailerPalletPreferenceService
import com.faire.testing.OpenForTesting
import com.faire.validation.annotations.EnableInputValidation
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

/**
 * Retailer-facing pallet preferences: one answer per active shipping address. Both endpoints act on the
 * session retailer only and 404 until `ENABLE_PALLET_SHIPPING_SOYO_RETAILER_260921` is on for that retailer.
 */
@TagProductArea(ProductArea.SHIPPING)
@Singleton
@OpenForTesting
internal class RetailerPalletPreferencesAction @Inject constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val sessionResolver: RetailerPalletShippingSessionResolver,
    private val retailerPalletPreferenceService: RetailerPalletPreferenceService,
) : WebAction {

    @EndpointPriority(Priority.NORMAL)
    @Get("/api/v3/shipping/retailer/pallet-preferences")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.RETAILER])
    @RequiredCapabilities([CapabilityEnum.RETAILER_VIEW_OWN_ACCOUNT])
    fun getPalletPreferences(): RetailerAddressPalletPreferenceList {
        val retailerToken = sessionResolver.enabledRetailerToken()
        return retailerPalletPreferenceService.getPalletPreferences(retailerToken)
    }

    @EndpointPriority(Priority.NORMAL)
    @Post("/api/v3/shipping/retailer/pallet-preferences")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.RETAILER])
    @RequiredCapabilities([CapabilityEnum.RETAILER_VIEW_OWN_ACCOUNT])
    @EnableInputValidation
    @LogRequest
    fun updatePalletPreferences(
        @RequestBody request: RetailerAddressPalletPreferenceList,
    ): RetailerAddressPalletPreferenceList {
        val retailerToken = sessionResolver.enabledRetailerToken()
        return retailerPalletPreferenceService.updatePalletPreferences(
            retailerToken = retailerToken,
            updatedByUserToken = sessionDataProvider.get()?.userToken,
            request = request,
        )
    }
}
