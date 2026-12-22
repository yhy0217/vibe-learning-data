package com.faire.catalogs.client.fake

import com.faire.api.ApiException.Companion.notFound
import com.faire.api.requireRequestNotNull
import com.faire.catalogs.products.singleProductOrNull
import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.CatalogsRPCServiceRemoveProductImageBlockingServer
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.proto.products.RemoveProductImageRequest
import com.faire.proto.products.RemoveProductImageResponse
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton

@Singleton
internal class FakeCatalogsRemoveProductImageBlockingServer @Inject constructor(
    private val serviceEventFixture: ServiceEventFixture,
    @Named("CatalogRpcRecorder") private val requestRecorder: FakeRpcClientRequestRecorder,
) : CatalogsRPCServiceRemoveProductImageBlockingServer {

    override fun RemoveProductImage(request: RemoveProductImageRequest): RemoveProductImageResponse {
        requestRecorder.recordRequestAndThrowIfSet(
            CatalogsRPCServiceClient::RemoveProductImage,
            request,
        )

        val productToken = requireRequestNotNull(request.productToken) { "Missing product token" }.toToken<PRODUCT>()
        val imageToken = requireRequestNotNull(request.imageToken) { "Missing image token" }.toToken<IMAGE>()

        val existingProduct = serviceEventFixture.singleProductOrNull(productToken)
        if (existingProduct != null && existingProduct.images.any { it.token == imageToken.id }) {
            // If the product exists and contains the image, we proceed to remove it.
            serviceEventFixture.updateProduct(productToken) { event ->
                event.copy(
                    images = event.images.filter { image ->
                        image.token?.toToken<IMAGE>() != imageToken
                    },
                )
            }
        } else {
            throw notFound(imageToken)
        }

        return RemoveProductImageResponse()
    }
}
