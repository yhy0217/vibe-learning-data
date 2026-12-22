package com.faire.catalogs.products.inventory.fake

import com.faire.api.ApiException.Companion.notFound
import com.faire.api.common.toValidatedToken
import com.faire.api.requireRequestNotNull
import com.faire.catalogs.products.getProductOptions
import com.faire.catalogs.products.inventory.commitInventory
import com.faire.catalogs.products.inventory.resetOnHandInventory
import com.faire.catalogs.proto.inventory.CatalogsInventoryRPCServiceClient
import com.faire.catalogs.proto.inventory.CatalogsInventoryRPCServiceResetInventoryUnitsBlockingServer
import com.faire.catalogs.proto.inventory.ResetInventoryResponse
import com.faire.catalogs.proto.inventory.ResetInventoryUnitsRequest
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.toData
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton

@TagProductArea(ProductArea.INVENTORY)
@Singleton
internal class FakeCatalogsInventoryRPCServiceResetInventoryUnitsBlockingServer @Inject internal constructor(
    @Named("CatalogInventoryRpcRecorder") private val requestRecorder: FakeRpcClientRequestRecorder,
    private val serviceEventFixture: ServiceEventFixture,
) : CatalogsInventoryRPCServiceResetInventoryUnitsBlockingServer {
    override fun ResetInventoryUnits(request: ResetInventoryUnitsRequest): ResetInventoryResponse {
        requestRecorder.recordRequestAndThrowIfSet(CatalogsInventoryRPCServiceClient::ResetInventoryUnits, request)
        requireRequestNotNull(request.idempotenceToken) { "idempotenceToken" }
        requireRequestNotNull(request.productToken) { "productToken" }

        val productOptions = serviceEventFixture.getProductOptions(request.quantities.keys.mapToSet { it.toToken() })

        for ((token, quantity) in request.quantities) {
            val optionToken = token.toValidatedToken<PRODUCT_OPTION>()
            val productOption = productOptions[optionToken]
                ?: throw notFound(message = "Product option $optionToken not found in product options")

            if (quantity.onHand != null) {
                serviceEventFixture.resetOnHandInventory(
                    brandToken = productOption.brandToken,
                    productToken = productOption.productToken,
                    productOptionToken = optionToken,
                    onHandQuantity = quantity.onHand!!.toData(),
                )
            }

            if (quantity.committed != null) {
                serviceEventFixture.commitInventory(
                    brandToken = productOption.brandToken,
                    productToken = productOption.productToken,
                    optionToken = optionToken,
                    quantity = checkNotNull(quantity.committed!!.toData() as? InventoryQuantity.Quantity) {
                        "Expected $optionToken committed quantity to be of type InventoryQuantity.Quantity"
                    },
                )
            }
        }

        return ResetInventoryResponse()
    }
}
