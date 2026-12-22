package com.faire.catalogs.client.fake

import com.faire.catalogs.client.ProtosToEventConversionExtensions.toEventEntry
import com.faire.catalogs.products.ProductVariationMapEvent
import com.faire.catalogs.products.updateProductVariationMap
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.CatalogsRPCServicePatchProductVariantOptionSetsBlockingServer
import com.faire.catalogs.proto.PatchProductVariantOptionSetsRequest
import com.faire.catalogs.proto.PatchProductVariantOptionSetsResponse
import com.faire.common.TokenType.PRODUCT
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton

/**
 * Fake implementation of PatchProductVariantOptionSets RPC used for tests. It simply updates the
 * in-memory [ServiceEventFixture] with the provided product variation map so that subsequent fakes
 * (e.g. ListProducts) can pick up the changes.
 */
@Singleton
internal class FakeCatalogsRPCServicePatchProductVariantOptionSetsBlockingServer @Inject constructor(
    private val serviceEventFixture: ServiceEventFixture,
    @Named("CatalogRpcRecorder") private val requestRecorder: FakeRpcClientRequestRecorder,
) : CatalogsRPCServicePatchProductVariantOptionSetsBlockingServer {

    override fun PatchProductVariantOptionSets(
        request: PatchProductVariantOptionSetsRequest,
    ): PatchProductVariantOptionSetsResponse {
        // Record request (and possibly throw) to allow tests to inspect calls.
        requestRecorder.recordRequestAndThrowIfSet(
            CatalogsRPCServiceClient::PatchProductVariantOptionSets,
            request,
        )

        val productToken = request.productToken!!.toToken<PRODUCT>()
        val newEntries: List<ProductVariationMapEvent.Entry> = request.productVariationMap!!.entries.map { entry ->
            entry.toEventEntry()
        }
        serviceEventFixture.updateProductVariationMap(productToken) { event ->
            event.copy(entries = newEntries)
        }
        return PatchProductVariantOptionSetsResponse()
    }
}
