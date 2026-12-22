package com.faire.catalogs.products.inventory

import com.faire.catalogs.products.inventory.fake.FakeCatalogsInventoryRPCServiceAdjustInventoryUnitsBlockingServer
import com.faire.catalogs.products.inventory.fake.FakeCatalogsInventoryRPCServiceInternalFindOrCreateFaireInventoryLocationBlockingServer
import com.faire.catalogs.products.inventory.fake.FakeCatalogsInventoryRPCServiceInternalGetCommittedInventoryLevelsBlockingServer
import com.faire.catalogs.products.inventory.fake.FakeCatalogsInventoryRPCServiceInternalGetInventoryLocationsBlockingServer
import com.faire.catalogs.products.inventory.fake.FakeCatalogsInventoryRPCServiceInternalResetAvailableInventoryLevelsBlockingServer
import com.faire.catalogs.products.inventory.fake.FakeCatalogsInventoryRPCServiceInternalResetOnHandInventoryLevelsBlockingServer
import com.faire.catalogs.products.inventory.fake.FakeCatalogsInventoryRPCServiceResetInventoryUnitsBlockingServer
import com.faire.catalogs.proto.inventory.AdjustInventoryResponse
import com.faire.catalogs.proto.inventory.AdjustInventoryUnitsRequest
import com.faire.catalogs.proto.inventory.CatalogsInventoryRPCServiceClient
import com.faire.catalogs.proto.inventory.InternalFindOrCreateFaireInventoryLocationRequest
import com.faire.catalogs.proto.inventory.InternalFindOrCreateFaireInventoryLocationResponse
import com.faire.catalogs.proto.inventory.InternalGetCommittedInventoryLevelsRequest
import com.faire.catalogs.proto.inventory.InternalGetCommittedInventoryLevelsResponse
import com.faire.catalogs.proto.inventory.InternalGetInventoryLocationsRequest
import com.faire.catalogs.proto.inventory.InternalGetInventoryLocationsResponse
import com.faire.catalogs.proto.inventory.InternalResetAvailableInventoryLevelsRequest
import com.faire.catalogs.proto.inventory.InternalResetAvailableInventoryLevelsResponse
import com.faire.catalogs.proto.inventory.InternalResetOnHandInventoryLevelsRequest
import com.faire.catalogs.proto.inventory.InternalResetOnHandInventoryLevelsResponse
import com.faire.catalogs.proto.inventory.ResetInventoryResponse
import com.faire.catalogs.proto.inventory.ResetInventoryUnitsRequest
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.common.grpc.GrpcSignature
import com.faire.common.grpc.TestGrpcCall
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.squareup.wire.GrpcCall
import com.squareup.wire.Message
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton

@TagProductArea(ProductArea.INVENTORY)
@Singleton
class FakeCatalogsInventoryRPCServiceClient @Inject internal constructor(
    @Named("CatalogInventoryRpcRecorder") private val requestRecorder: FakeRpcClientRequestRecorder,
    private val fakeCatalogsInventoryRPCServiceAdjustInventoryUnitsBlockingServer:
    FakeCatalogsInventoryRPCServiceAdjustInventoryUnitsBlockingServer,
    private val fakeCatalogsInventoryRPCServiceInternalFindOrCreateFaireInventoryLocationBlockingServer:
    FakeCatalogsInventoryRPCServiceInternalFindOrCreateFaireInventoryLocationBlockingServer,
    private val fakeCatalogsInventoryRPCServiceInternalGetCommittedInventoryLevelsBlockingServer:
    FakeCatalogsInventoryRPCServiceInternalGetCommittedInventoryLevelsBlockingServer,
    private val fakeCatalogsInventoryRPCServiceInternalGetInventoryLocationsBlockingServer:
    FakeCatalogsInventoryRPCServiceInternalGetInventoryLocationsBlockingServer,
    private val fakeCatalogsInventoryRPCServiceInternalResetAvailableInventoryLevelsBlockingServer:
    FakeCatalogsInventoryRPCServiceInternalResetAvailableInventoryLevelsBlockingServer,
    private val fakeCatalogsInventoryRPCServiceInternalResetOnHandInventoryLevelsBlockingServer:
    FakeCatalogsInventoryRPCServiceInternalResetOnHandInventoryLevelsBlockingServer,
    private val fakeCatalogsInventoryRPCServiceResetInventoryUnitsBlockingServer:
    FakeCatalogsInventoryRPCServiceResetInventoryUnitsBlockingServer,
) : CatalogsInventoryRPCServiceClient {
    fun <REQ, RES> takeRequests(func: GrpcSignature<REQ, RES>): List<REQ>
        where REQ : Message<REQ, *>,
              RES : Message<RES, *> {
        return requestRecorder.takeRequests(func)
    }

    fun clearRequests() {
        requestRecorder.clear()
    }

    fun setFaireShippingOriginMissing(missing: Boolean) {
        fakeCatalogsInventoryRPCServiceInternalFindOrCreateFaireInventoryLocationBlockingServer
            .faireShippingOriginMissing = missing
    }

    fun <REQ, RES> throwException(
        func: GrpcSignature<REQ, RES>,
        provider: () -> Throwable,
    ) where REQ : Message<REQ, *>,
            RES : Message<RES, *> {
        requestRecorder.throwException(func = func, provider = provider)
    }

    override fun AdjustInventoryUnits(): GrpcCall<AdjustInventoryUnitsRequest, AdjustInventoryResponse> {
        return fakeGrpc(fakeCatalogsInventoryRPCServiceAdjustInventoryUnitsBlockingServer::AdjustInventoryUnits)
    }

    override fun InternalFindOrCreateFaireInventoryLocation(): GrpcCall<
        InternalFindOrCreateFaireInventoryLocationRequest,
        InternalFindOrCreateFaireInventoryLocationResponse,
        > {
        return fakeGrpc(
            fakeCatalogsInventoryRPCServiceInternalFindOrCreateFaireInventoryLocationBlockingServer
            ::InternalFindOrCreateFaireInventoryLocation,
        )
    }

    override fun InternalGetCommittedInventoryLevels():
        GrpcCall<InternalGetCommittedInventoryLevelsRequest, InternalGetCommittedInventoryLevelsResponse> {
        return fakeGrpc(
            fakeCatalogsInventoryRPCServiceInternalGetCommittedInventoryLevelsBlockingServer
            ::InternalGetCommittedInventoryLevels,
        )
    }

    override fun InternalGetInventoryLocations():
        GrpcCall<InternalGetInventoryLocationsRequest, InternalGetInventoryLocationsResponse> {
        return fakeGrpc(
            fakeCatalogsInventoryRPCServiceInternalGetInventoryLocationsBlockingServer
            ::InternalGetInventoryLocations,
        )
    }

    override fun InternalResetAvailableInventoryLevels():
        GrpcCall<InternalResetAvailableInventoryLevelsRequest, InternalResetAvailableInventoryLevelsResponse> {
        return fakeGrpc(
            fakeCatalogsInventoryRPCServiceInternalResetAvailableInventoryLevelsBlockingServer
            ::InternalResetAvailableInventoryLevels,
        )
    }

    override fun InternalResetOnHandInventoryLevels():
        GrpcCall<InternalResetOnHandInventoryLevelsRequest, InternalResetOnHandInventoryLevelsResponse> {
        return fakeGrpc(
            fakeCatalogsInventoryRPCServiceInternalResetOnHandInventoryLevelsBlockingServer
            ::InternalResetOnHandInventoryLevels,
        )
    }

    override fun ResetInventoryUnits(): GrpcCall<ResetInventoryUnitsRequest, ResetInventoryResponse> {
        return fakeGrpc(fakeCatalogsInventoryRPCServiceResetInventoryUnitsBlockingServer::ResetInventoryUnits)
    }

    private fun <REQ : Message<REQ, *>, RES : Message<RES, *>> fakeGrpc(
        handler: (request: REQ) -> RES,
    ): GrpcCall<REQ, RES> = TestGrpcCall.makeGrpcCall(handler)
}
