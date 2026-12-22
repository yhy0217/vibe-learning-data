package com.faire.carts.producers

import com.faire.capabilities.CapabilitiesClient
import com.faire.capabilities.CapabilitiesClient.CapabilityResult
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.core.session.SessionData
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class SessionCanPlaceOrderProducer @Inject constructor(
    private val capabilitiesClient: CapabilitiesClient,
) : Producer {
    @Produces
    fun produce(sessionData: SessionData): Boolean {
        val userToken = sessionData.userToken ?: return false

        val capabilityResult = capabilitiesClient.hasCapabilities(
            userToken = userToken,
            accountUserToken = sessionData.accountUserToken,
            capabilitiesRequired = setOf(CapabilityEnum.RETAILER_PLACE_ORDER),
        ).capabilityResult
        return sessionData.isRetailer && capabilityResult != CapabilityResult.DENIED_CAPABILITIES
    }
}
