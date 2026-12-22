package com.faire.catalogs.client.fake

import com.faire.api.common.toValidatedToken
import com.faire.catalogs.products.getOwningBrands
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.CatalogsRPCServiceInternalGetOwningBrandsBlockingServer
import com.faire.catalogs.proto.InternalGetOwningBrandsRequest
import com.faire.catalogs.proto.InternalGetOwningBrandsResponse
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.common.mapToSet
import com.faire.core.event.ServiceEventFixture
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton

@Singleton
internal class FakeCatalogsRPCServiceInternalGetOwningBrandsBlockingServer @Inject constructor(
    private val serviceEventFixture: ServiceEventFixture,
    @Named("CatalogRpcRecorder") private val requestRecorder: FakeRpcClientRequestRecorder,
) : CatalogsRPCServiceInternalGetOwningBrandsBlockingServer {
    override fun InternalGetOwningBrands(request: InternalGetOwningBrandsRequest): InternalGetOwningBrandsResponse {
        requestRecorder.recordRequestAndThrowIfSet(CatalogsRPCServiceClient::InternalGetOwningBrands, request)

        val owningBrands = serviceEventFixture.getOwningBrands(
            productTokens = request.productTokens.mapToSet { it.toValidatedToken() },
        )

        val owningBrandsOptions = serviceEventFixture.getOwningBrands(
            optionTokens = request.optionTokens.mapToSet { it.toValidatedToken() },
        )

        return InternalGetOwningBrandsResponse(
            owningBrandProducts = owningBrands.map { (productToken, brandToken) ->
                InternalGetOwningBrandsResponse.BrandProductPair(
                    brandToken = brandToken.id,
                    productToken = productToken.id,
                )
            },
            owningBrandOptions = owningBrandsOptions.map { (optionToken, brandToken) ->
                InternalGetOwningBrandsResponse.BrandOptionPair(
                    brandToken = brandToken.id,
                    optionToken = optionToken.id,
                )
            },
        )
    }
}
