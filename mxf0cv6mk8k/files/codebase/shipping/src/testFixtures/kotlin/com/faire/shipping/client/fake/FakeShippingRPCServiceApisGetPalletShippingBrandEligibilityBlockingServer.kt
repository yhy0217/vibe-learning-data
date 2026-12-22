package com.faire.shipping.client.fake

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.common.test.ResettableFake
import com.faire.common.toToken
import com.faire.shipping.proto.GetPalletShippingBrandEligibilityRpcRequest
import com.faire.shipping.proto.GetPalletShippingBrandEligibilityRpcResponse
import com.faire.shipping.proto.ShippingRPCServiceApisClient
import com.faire.shipping.proto.ShippingRPCServiceApisGetPalletShippingBrandEligibilityBlockingServer
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton

@Singleton
class FakeShippingRPCServiceApisGetPalletShippingBrandEligibilityBlockingServer @Inject internal constructor(
    @Named("ShippingRpcRecorder") private val requestRecorder: FakeRpcClientRequestRecorder,
) : ShippingRPCServiceApisGetPalletShippingBrandEligibilityBlockingServer, ResettableFake {
    private val eligibleBrandTokens = mutableSetOf<Token<BRAND>>()

    fun setEligible(brandToken: Token<BRAND>) {
        eligibleBrandTokens.add(brandToken)
    }

    override fun reset() {
        eligibleBrandTokens.clear()
    }

    override fun GetPalletShippingBrandEligibility(
        request: GetPalletShippingBrandEligibilityRpcRequest,
    ): GetPalletShippingBrandEligibilityRpcResponse {
        requestRecorder.recordRequestAndThrowIfSet(
            ShippingRPCServiceApisClient::GetPalletShippingBrandEligibility,
            request,
        )
        return GetPalletShippingBrandEligibilityRpcResponse(
            eligibleByBrandToken = request.brandTokens.associateWith { it.toToken<BRAND>() in eligibleBrandTokens },
        )
    }
}
