package com.faire.shipping.client

import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.core.misk.inject.KAbstractModule
import com.faire.shipping.client.fake.FakeShippingRPCServiceApisAdvanceShipmentsBlockingServer
import com.faire.shipping.client.fake.FakeShippingRPCServiceApisBuyAndCreateBuybackShipmentsBlockingServer
import com.faire.shipping.client.fake.FakeShippingRPCServiceApisBuyAndCreateReturnShipmentsBlockingServer
import com.faire.shipping.client.fake.FakeShippingRPCServiceApisCancelReturnShipmentsBlockingServer
import com.faire.shipping.client.fake.FakeShippingRPCServiceApisCancelShipmentsBlockingServer
import com.faire.shipping.client.fake.FakeShippingRPCServiceApisCreateShipmentsBlockingServer
import com.faire.shipping.client.fake.FakeShippingRPCServiceApisDismissShipmentIssuesBlockingServer
import com.faire.shipping.client.fake.FakeShippingRPCServiceApisFinalizeShipmentCostsBlockingServer
import com.faire.shipping.client.fake.FakeShippingRPCServiceApisShipmentTrackerBlockingServer
import com.faire.shipping.client.fake.FakeShippingRPCServiceApisUpdateShipmentTrackingBackendRequestBlockingServer
import com.faire.shipping.client.fake.FakeShippingRPCServiceApisUpdateShipmentsBlockingServer
import com.faire.shipping.client.fake.FakeSwfShippingRpc
import com.faire.shipping.proto.ShippingRPCServiceApisAdvanceShipmentsBlockingServer
import com.faire.shipping.proto.ShippingRPCServiceApisBuyAndCreateBuybackShipmentsBlockingServer
import com.faire.shipping.proto.ShippingRPCServiceApisBuyAndCreateReturnShipmentsBlockingServer
import com.faire.shipping.proto.ShippingRPCServiceApisBuySwfRateBlockingServer
import com.faire.shipping.proto.ShippingRPCServiceApisCancelReturnShipmentsBlockingServer
import com.faire.shipping.proto.ShippingRPCServiceApisCancelShipmentsBlockingServer
import com.faire.shipping.proto.ShippingRPCServiceApisCreateOrUpdateDbShipmentTrackerBlockingServer
import com.faire.shipping.proto.ShippingRPCServiceApisCreateShipmentsBlockingServer
import com.faire.shipping.proto.ShippingRPCServiceApisDismissShipmentIssuesBlockingServer
import com.faire.shipping.proto.ShippingRPCServiceApisFinalizeShipmentCostsBackendRequestBlockingServer
import com.faire.shipping.proto.ShippingRPCServiceApisGetOrCreateTrackerBlockingServer
import com.faire.shipping.proto.ShippingRPCServiceApisGetSwfRatesBlockingServer
import com.faire.shipping.proto.ShippingRPCServiceApisGetSwfRatesUnfilteredBlockingServer
import com.faire.shipping.proto.ShippingRPCServiceApisGetTrackerByTrackingIdBlockingServer
import com.faire.shipping.proto.ShippingRPCServiceApisTestingTrackingCodesBlockingServer
import com.faire.shipping.proto.ShippingRPCServiceApisUpdateShipmentTrackingBackendRequestBlockingServer
import com.faire.shipping.proto.ShippingRPCServiceApisUpdateShipmentsBlockingServer
import com.google.inject.Provides
import jakarta.inject.Named
import jakarta.inject.Singleton

object FakeShippingClientTestModule : KAbstractModule() {
    override fun configure() {
        bind<ShippingRPCServiceApisBuyAndCreateReturnShipmentsBlockingServer>()
            .to<FakeShippingRPCServiceApisBuyAndCreateReturnShipmentsBlockingServer>()

        bind<ShippingRPCServiceApisBuyAndCreateBuybackShipmentsBlockingServer>()
            .to<FakeShippingRPCServiceApisBuyAndCreateBuybackShipmentsBlockingServer>()

        bind<ShippingRPCServiceApisCreateShipmentsBlockingServer>()
            .to<FakeShippingRPCServiceApisCreateShipmentsBlockingServer>()

        bind<ShippingRPCServiceApisDismissShipmentIssuesBlockingServer>()
            .to<FakeShippingRPCServiceApisDismissShipmentIssuesBlockingServer>()

        bind<ShippingRPCServiceApisCancelShipmentsBlockingServer>()
            .to<FakeShippingRPCServiceApisCancelShipmentsBlockingServer>()

        bind<ShippingRPCServiceApisCancelReturnShipmentsBlockingServer>()
            .to<FakeShippingRPCServiceApisCancelReturnShipmentsBlockingServer>()

        // One fake backs the whole Ship-with-Faire rate family (quote + buy) over a shared rate store.
        bind<ShippingRPCServiceApisGetSwfRatesBlockingServer>().to<FakeSwfShippingRpc>()
        bind<ShippingRPCServiceApisGetSwfRatesUnfilteredBlockingServer>().to<FakeSwfShippingRpc>()
        bind<ShippingRPCServiceApisBuySwfRateBlockingServer>().to<FakeSwfShippingRpc>()

        // One fake backs the tracker RPC family over the fixture's shipment-tracker events.
        bind<ShippingRPCServiceApisGetTrackerByTrackingIdBlockingServer>()
            .to<FakeShippingRPCServiceApisShipmentTrackerBlockingServer>()
        bind<ShippingRPCServiceApisGetOrCreateTrackerBlockingServer>()
            .to<FakeShippingRPCServiceApisShipmentTrackerBlockingServer>()
        bind<ShippingRPCServiceApisTestingTrackingCodesBlockingServer>()
            .to<FakeShippingRPCServiceApisShipmentTrackerBlockingServer>()
        bind<ShippingRPCServiceApisCreateOrUpdateDbShipmentTrackerBlockingServer>()
            .to<FakeShippingRPCServiceApisShipmentTrackerBlockingServer>()

        bind<ShippingRPCServiceApisUpdateShipmentTrackingBackendRequestBlockingServer>()
            .to<FakeShippingRPCServiceApisUpdateShipmentTrackingBackendRequestBlockingServer>()

        bind<ShippingRPCServiceApisUpdateShipmentsBlockingServer>()
            .to<FakeShippingRPCServiceApisUpdateShipmentsBlockingServer>()

        bind<ShippingRPCServiceApisAdvanceShipmentsBlockingServer>()
            .to<FakeShippingRPCServiceApisAdvanceShipmentsBlockingServer>()

        bind<ShippingRPCServiceApisFinalizeShipmentCostsBackendRequestBlockingServer>()
            .to<FakeShippingRPCServiceApisFinalizeShipmentCostsBlockingServer>()
    }

    @Provides
    @Singleton
    @Named("ShippingRpcRecorder")
    internal fun providesFakeRpcClientRequestRecorder(): FakeRpcClientRequestRecorder {
        return FakeRpcClientRequestRecorder()
    }
}
