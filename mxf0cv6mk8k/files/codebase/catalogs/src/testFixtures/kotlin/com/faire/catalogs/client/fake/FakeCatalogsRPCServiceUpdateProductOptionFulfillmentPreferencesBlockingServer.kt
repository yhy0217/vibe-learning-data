package com.faire.catalogs.client.fake

import com.faire.catalogs.products.fulfillment.createProductOptionFulfillmentPreferences
import com.faire.catalogs.products.fulfillment.getProductOptionFulfillmentPreferencesOrNull
import com.faire.catalogs.products.fulfillment.updateProductOptionFulfillmentPreferences
import com.faire.catalogs.products.getBrandTokenFromProductOptionToken
import com.faire.catalogs.products.getProductTokenFromProductOptionToken
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.CatalogsRPCServiceUpdateProductOptionFulfillmentPreferencesBlockingServer
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.protos.fieldmask.FieldMaskTree
import com.faire.proto.products.fulfillment.FulfillmentPreferences.FulfilledByFaireOutOfStockBehavior.STOP_SELLING
import com.faire.proto.products.fulfillment.UpdateProductFulfillmentPreferencesRequest
import com.faire.proto.products.fulfillment.UpdateProductFulfillmentPreferencesRequest.FulfillmentPreferencesUpdate
import com.faire.proto.products.fulfillment.UpdateProductFulfillmentPreferencesResponse
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton

@Singleton
internal class FakeCatalogsRPCServiceUpdateProductOptionFulfillmentPreferencesBlockingServer @Inject constructor(
    private val serviceEventFixture: ServiceEventFixture,
    @Named("CatalogRpcRecorder") private val requestRecorder: FakeRpcClientRequestRecorder,
) : CatalogsRPCServiceUpdateProductOptionFulfillmentPreferencesBlockingServer {

    override fun UpdateProductOptionFulfillmentPreferences(
        request: UpdateProductFulfillmentPreferencesRequest,
    ): UpdateProductFulfillmentPreferencesResponse {
        requestRecorder.recordRequestAndThrowIfSet(
            CatalogsRPCServiceClient::UpdateProductOptionFulfillmentPreferences,
            request,
        )

        for (update in request.updates) {
            val optionToken = update.productOptionToken!!.toToken<PRODUCT_OPTION>()
            val mask = FieldMaskTree.create<FulfillmentPreferencesUpdate>(update.updateMask)
            val updatesOutOfStockBehavior = mask.contains(FulfillmentPreferencesUpdate::fulfilledByFaireOutOfStockBehavior)
            val existing = serviceEventFixture.getProductOptionFulfillmentPreferencesOrNull(optionToken)
            val barcodes = if (mask.contains(FulfillmentPreferencesUpdate::fulfillmentBarcodes)) {
                update.fulfillmentBarcodes.filter { it.isNotEmpty() }.distinct()
            } else {
                existing?.fulfillmentBarcodes.orEmpty()
            }
            val outOfStockBehavior = if (updatesOutOfStockBehavior) {
                update.fulfilledByFaireOutOfStockBehavior!!
            } else {
                existing?.fulfilledByFaireOutOfStockBehavior ?: STOP_SELLING
            }
            if (existing != null) {
                serviceEventFixture.updateProductOptionFulfillmentPreferences(optionToken) { event ->
                    event.copy(
                        fulfillmentBarcodes = barcodes,
                        fulfilledByFaireOutOfStockBehavior = outOfStockBehavior,
                    )
                }
            } else {
                serviceEventFixture.createProductOptionFulfillmentPreferences(
                    productOptionToken = optionToken,
                    productToken = serviceEventFixture.getProductTokenFromProductOptionToken(optionToken)!!,
                    brandToken = serviceEventFixture.getBrandTokenFromProductOptionToken(optionToken)!!,
                    fulfillmentBarcodes = barcodes,
                    fulfilledByFaireOutOfStockBehavior = outOfStockBehavior,
                )
            }
        }

        return UpdateProductFulfillmentPreferencesResponse()
    }
}
