package com.faire.catalogs.client.fake

import com.faire.catalogs.products.deleteProduct
import com.faire.catalogs.products.getOwningBrands
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.CatalogsRPCServiceDeleteProductBlockingServer
import com.faire.common.TokenType.PRODUCT
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.proto.products.DeleteProductRequest
import com.faire.proto.products.DeleteProductResponse
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton

@Singleton
internal class FakeCatalogsRPCServiceDeleteProductBlockingServer @Inject constructor(
    private val serviceEventFixture: ServiceEventFixture,
    @Named("CatalogRpcRecorder") private val requestRecorder: FakeRpcClientRequestRecorder,
) : CatalogsRPCServiceDeleteProductBlockingServer {
    override fun DeleteProduct(request: DeleteProductRequest): DeleteProductResponse {
        requestRecorder.recordRequestAndThrowIfSet(
            CatalogsRPCServiceClient::DeleteProduct,
            request,
        )

        val productToken = request.productToken!!.toToken<PRODUCT>()
        val brandToken = serviceEventFixture.getOwningBrands(setOf(productToken)).getValue(productToken)
        serviceEventFixture.deleteProduct(
            brandToken = brandToken,
            productToken = productToken,
        )

        return DeleteProductResponse()
    }
}
