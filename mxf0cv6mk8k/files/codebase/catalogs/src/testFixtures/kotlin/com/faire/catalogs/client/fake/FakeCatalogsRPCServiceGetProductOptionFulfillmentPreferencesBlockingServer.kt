package com.faire.catalogs.client.fake

import com.faire.catalogs.products.fulfillment.getProductOptionFulfillmentPreferencesOrNull
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.CatalogsRPCServiceGetProductOptionFulfillmentPreferencesBlockingServer
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.proto.products.fulfillment.FulfillmentPreferences
import com.faire.proto.products.fulfillment.GetProductFulfillmentPreferencesRequest
import com.faire.proto.products.fulfillment.GetProductFulfillmentPreferencesResponse
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton

/**
 * Fake implementation of the `GetProductOptionFulfillmentPreferences` RPC.
 * Retrieves product option fulfillment preferences from the [ServiceEventFixture].
 */
@Singleton
internal class FakeCatalogsRPCServiceGetProductOptionFulfillmentPreferencesBlockingServer @Inject constructor(
    private val serviceEventFixture: ServiceEventFixture,
    @Named("CatalogRpcRecorder") private val requestRecorder: FakeRpcClientRequestRecorder,
) : CatalogsRPCServiceGetProductOptionFulfillmentPreferencesBlockingServer {

    override fun GetProductOptionFulfillmentPreferences(
        request: GetProductFulfillmentPreferencesRequest,
    ): GetProductFulfillmentPreferencesResponse {
        requestRecorder.recordRequestAndThrowIfSet(
            CatalogsRPCServiceClient::GetProductOptionFulfillmentPreferences,
            request,
        )

        val preferencesByOptionToken = request.productOptionTokens.mapNotNull { tokenString ->
            val productOptionToken = tokenString.toToken<PRODUCT_OPTION>()
            val event = serviceEventFixture.getProductOptionFulfillmentPreferencesOrNull(productOptionToken)
                ?: return@mapNotNull null

            tokenString to FulfillmentPreferences(
                productOptionToken = tokenString,
                fulfillmentBarcodes = event.fulfillmentBarcodes,
                fulfilledByFaireOutOfStockBehavior = event.fulfilledByFaireOutOfStockBehavior,
            )
        }.toMap()

        return GetProductFulfillmentPreferencesResponse(
            fulfillmentPreferencesByOptionToken = preferencesByOptionToken,
        )
    }
}
