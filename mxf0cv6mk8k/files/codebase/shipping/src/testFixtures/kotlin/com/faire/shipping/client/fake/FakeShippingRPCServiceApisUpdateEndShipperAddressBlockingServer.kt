package com.faire.shipping.client.fake

import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.shipping.proto.ShippingRPCServiceApisClient
import com.faire.shipping.proto.ShippingRPCServiceApisUpdateEndShipperAddressBlockingServer
import com.faire.shipping.proto.UpdateEndShipperAddressRpcRequest
import com.faire.shipping.proto.UpdateEndShipperAddressRpcResponse
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton

@Singleton
class FakeShippingRPCServiceApisUpdateEndShipperAddressBlockingServer @Inject internal constructor(
    @Named("ShippingRpcRecorder") private val requestRecorder: FakeRpcClientRequestRecorder,
) : ShippingRPCServiceApisUpdateEndShipperAddressBlockingServer {
    override fun UpdateEndShipperAddress(
        request: UpdateEndShipperAddressRpcRequest,
    ): UpdateEndShipperAddressRpcResponse {
        requestRecorder.recordRequestAndThrowIfSet(
            ShippingRPCServiceApisClient::UpdateEndShipperAddress,
            request,
        )
        return UpdateEndShipperAddressRpcResponse()
    }
}
