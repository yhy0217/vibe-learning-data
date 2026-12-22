package com.faire.catalogs.client.fake

import com.faire.api.ApiException.Companion.notFound
import com.faire.catalogs.products.singleProductOrNull
import com.faire.catalogs.products.triggerProductLifecycleChange
import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.CatalogsRPCServiceInternalUnpublishProductBlockingServer
import com.faire.catalogs.proto.InternalUnpublishProductRequest
import com.faire.catalogs.proto.InternalUnpublishProductResponse
import com.faire.common.TokenType.PRODUCT
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.proto.data.Product.LifecycleState
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton

/**
 * Fake implementation of the [CatalogsRPCServiceInternalUnpublishProductBlockingServer] RPC for use in
 * component and integration tests outside of catalogs.
 *
 * **Behaviour:**
 * - Throws [com.faire.api.ApiException] (404 not found) if the product token does not exist.
 * - If the product is currently [LifecycleState.PUBLISHED], transitions it to [LifecycleState.UNPUBLISHED]
 *   via [ServiceEventFixture] and fires a lifecycle-change event via [triggerProductLifecycleChange].
 * - Idempotent: calling it on a product that is already unpublished (or in any other non-published state)
 *   is a no-op and returns an empty success response.
 */
@Singleton
internal class FakeCatalogsRPCServiceInternalUnpublishProductBlockingServer @Inject constructor(
    private val serviceEventFixture: ServiceEventFixture,
    @Named("CatalogRpcRecorder") private val requestRecorder: FakeRpcClientRequestRecorder,
) : CatalogsRPCServiceInternalUnpublishProductBlockingServer {
    override fun InternalUnpublishProduct(request: InternalUnpublishProductRequest): InternalUnpublishProductResponse {
        requestRecorder.recordRequestAndThrowIfSet(CatalogsRPCServiceClient::InternalUnpublishProduct, request)

        val productToken = request.productToken!!.toToken<PRODUCT>()
        val product = serviceEventFixture.singleProductOrNull(productToken) ?: throw notFound(productToken)

        if (product.lifecycleState == LifecycleState.PUBLISHED) {
            serviceEventFixture.updateProduct(productToken) { ev ->
                ev.copy(lifecycleState = LifecycleState.UNPUBLISHED)
            }
            serviceEventFixture.triggerProductLifecycleChange(
                brandToken = product.brandToken,
                productToken = productToken,
                isCustomProduct = product.custom,
                lifecycleState = LifecycleState.UNPUBLISHED,
            )
        }

        return InternalUnpublishProductResponse()
    }
}
