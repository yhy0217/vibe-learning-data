package com.faire.shipping.client.fake

import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.common.test.ResettableFake
import com.faire.common.toToken
import com.faire.proto.data.RetailerPalletPreference
import com.faire.shipping.proto.GetRetailerPalletPreferenceRpcRequest
import com.faire.shipping.proto.GetRetailerPalletPreferenceRpcResponse
import com.faire.shipping.proto.ShippingRPCServiceApisClient
import com.faire.shipping.proto.ShippingRPCServiceApisGetRetailerPalletPreferenceBlockingServer
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton

/**
 * Answers [GetRetailerPalletPreference] from an in-memory map; addresses without a configured answer
 * are reported as [RetailerPalletPreference.UNCONFIRMED], as the real action does when no row exists.
 */
@Singleton
class FakeShippingRPCServiceApisGetRetailerPalletPreferenceBlockingServer @Inject internal constructor(
    @Named("ShippingRpcRecorder") private val requestRecorder: FakeRpcClientRequestRecorder,
) : ShippingRPCServiceApisGetRetailerPalletPreferenceBlockingServer, ResettableFake {
    private val preferencesByAddressToken = mutableMapOf<Token<ADDRESS>, RetailerPalletPreference>()

    fun setPreference(addressToken: Token<ADDRESS>, preference: RetailerPalletPreference) {
        preferencesByAddressToken[addressToken] = preference
    }

    override fun reset() {
        preferencesByAddressToken.clear()
    }

    override fun GetRetailerPalletPreference(
        request: GetRetailerPalletPreferenceRpcRequest,
    ): GetRetailerPalletPreferenceRpcResponse {
        requestRecorder.recordRequestAndThrowIfSet(
            ShippingRPCServiceApisClient::GetRetailerPalletPreference,
            request,
        )
        val addressToken = checkNotNull(request.addressToken) { "addressToken is required" }.toToken<ADDRESS>()
        return GetRetailerPalletPreferenceRpcResponse(
            preference = preferencesByAddressToken[addressToken] ?: RetailerPalletPreference.UNCONFIRMED,
        )
    }
}
