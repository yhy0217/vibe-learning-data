package com.faire.shipping.fulfillment.service.shipbob

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipping.fulfillment.service.FulfillmentCreateInboundShipmentRequest
import com.faire.shipping.fulfillment.service.FulfillmentCreateOrderRequest
import com.faire.shipping.fulfillment.service.FulfillmentCreateOrderResponse
import com.faire.shipping.fulfillment.service.FulfillmentCreatePrepackProductRequest
import com.faire.shipping.fulfillment.service.FulfillmentCreateProductRequest
import com.faire.shipping.fulfillment.service.FulfillmentCredentialContext
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentFetchResult
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentListPage
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentResponse
import com.faire.shipping.fulfillment.service.FulfillmentPrepackProductResponse
import com.faire.shipping.fulfillment.service.FulfillmentProductResponse
import com.faire.shipping.fulfillment.service.FulfillmentProductVendorMatchWriter
import com.faire.shipping.fulfillment.service.FulfillmentSearchProductsResponse
import com.faire.shipping.fulfillment.service.FulfillmentSearchQuery
import com.faire.shipping.fulfillment.service.FulfillmentUpdateInboundShipmentTrackingRequest
import com.faire.shipping.fulfillment.service.FulfillmentUpdateProductRequest
import com.faire.shipping.fulfillment.service.FulfillmentVendorClient
import com.faire.shipping.fulfillment.service.InventoryItem
import com.faire.shipping.fulfillment.service.VendorBundle
import com.faire.shipping.fulfillment.service.VendorProductMeasurement
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.SHIPBOB)
internal class ShipbobFulfillmentVendorClient @Inject constructor(
    private val fulfillmentProductVendorMatchWriter: FulfillmentProductVendorMatchWriter,
    private val shipbobAuthorizationResolver: ShipbobAuthorizationResolver,
    private val shipbobProductClient: ShipbobProductClient,
    private val shipbobOrderClient: ShipbobOrderClient,
    private val shipbobInboundShipmentClient: ShipbobInboundShipmentClient,
    private val shipbobVendorInventoryFetcher: ShipbobVendorInventoryFetcher,
) : FulfillmentVendorClient {
    override fun resolveAuthorization(brandToken: Token<BRAND>): String =
        shipbobAuthorizationResolver.forBrand(brandToken)

    override fun createVendorProduct(
        brandToken: Token<BRAND>,
        product: FulfillmentCreateProductRequest,
        authorization: String?,
    ): FulfillmentProductResponse {
        val fulfillmentProductResponse = shipbobProductClient.createProduct(
            brandToken = brandToken,
            product = product,
            authorization = authorization ?: resolveAuthorization(brandToken),
        )

        fulfillmentProductVendorMatchWriter.saveProductVendorMatches(
            productToken = product.productToken,
            response = fulfillmentProductResponse,
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
        )

        return fulfillmentProductResponse
    }

    override fun createVendorPrepackProduct(
        brandToken: Token<BRAND>,
        prepack: FulfillmentCreatePrepackProductRequest,
        authorization: String?,
    ): FulfillmentPrepackProductResponse {
        val fulfillmentPrepackProductResponse = shipbobProductClient.createPrepackProduct(
            brandToken = brandToken,
            prepack = prepack,
            authorization = authorization ?: resolveAuthorization(brandToken),
        )

        fulfillmentProductVendorMatchWriter.savePrepackVendorMatch(
            productToken = prepack.productToken,
            prepackRecipe = prepack.prepackRecipe,
            response = fulfillmentPrepackProductResponse,
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
        )

        return fulfillmentPrepackProductResponse
    }

    override fun updateVendorProduct(
        brandToken: Token<BRAND>,
        product: FulfillmentUpdateProductRequest,
        authorization: String?,
    ): FulfillmentProductResponse {
        val resolvedAuthorization = authorization ?: resolveAuthorization(brandToken)

        val fulfillmentProductResponse = shipbobProductClient.updateProduct(
            brandToken = brandToken,
            product = product,
            authorization = resolvedAuthorization,
        )

        fulfillmentProductVendorMatchWriter.saveProductVendorMatches(
            productToken = product.productToken,
            response = fulfillmentProductResponse,
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
        )

        shipbobProductClient.syncTesterProductIfNeeded(
            authorization = resolvedAuthorization,
            brandToken = brandToken,
            product = product,
        )

        return fulfillmentProductResponse
    }

    override fun deactivateVendorVariant(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        productOptionToken: Token<PRODUCT_OPTION>,
        optionName: String?,
        brandCode: String?,
    ) {
        shipbobProductClient.deactivateVariant(
            brandToken = brandToken,
            productToken = productToken,
            productOptionToken = productOptionToken,
            optionName = optionName,
            brandCode = brandCode,
        )
    }

    override fun searchVendorProducts(
        brandToken: Token<BRAND>,
        query: FulfillmentSearchQuery?,
        cursor: String?,
        authorization: String?,
    ): FulfillmentSearchProductsResponse =
        shipbobProductClient.searchProducts(
            query = query,
            cursor = cursor,
            authorization = authorization ?: resolveAuthorization(brandToken),
        )

    override fun createOrder(
        credentialContext: FulfillmentCredentialContext,
        request: FulfillmentCreateOrderRequest,
    ): FulfillmentCreateOrderResponse =
        shipbobOrderClient.createOrder(
            credentialContext = credentialContext,
            request = request,
        )

    override fun createInboundShipment(
        brandToken: Token<BRAND>,
        vendorFulfillmentCenterId: String,
        request: FulfillmentCreateInboundShipmentRequest,
    ): FulfillmentInboundShipmentResponse =
        shipbobInboundShipmentClient.createInboundShipment(
            brandToken = brandToken,
            vendorFulfillmentCenterId = vendorFulfillmentCenterId,
            request = request,
        )

    override fun updateInboundShipmentTracking(
        brandToken: Token<BRAND>,
        vendorId: String,
        request: FulfillmentUpdateInboundShipmentTrackingRequest,
    ) =
        shipbobInboundShipmentClient.updateInboundShipmentTracking(
            brandToken = brandToken,
            vendorId = vendorId,
            request = request,
        )

    override fun cancelInboundShipment(
        brandToken: Token<BRAND>,
        vendorId: String,
    ): FulfillmentInboundShipmentResponse =
        shipbobInboundShipmentClient.cancelInboundShipment(
            brandToken = brandToken,
            vendorId = vendorId,
        )

    override fun fetchInboundShipment(
        brandToken: Token<BRAND>,
        vendorId: String,
    ): FulfillmentInboundShipmentFetchResult =
        shipbobInboundShipmentClient.fetchInboundShipment(
            brandToken = brandToken,
            vendorId = vendorId,
        )

    override fun fetchInboundShipmentContainers(
        brandToken: Token<BRAND>,
        inboundShipment: FulfillmentInboundShipmentResponse,
    ): FulfillmentInboundShipmentFetchResult =
        shipbobInboundShipmentClient.fetchInboundShipmentContainers(
            brandToken = brandToken,
            inboundShipment = inboundShipment,
        )

    override fun fetchInboundShipmentReceivingLabels(
        brandToken: Token<BRAND>,
        vendorId: String,
    ): ByteArray =
        shipbobInboundShipmentClient.fetchInboundShipmentReceivingLabels(
            brandToken = brandToken,
            vendorId = vendorId,
        )

    override fun listInboundShipments(
        brandToken: Token<BRAND>,
        page: Int,
        pageSize: Int,
        vendorIds: List<String>?,
        vendorStatuses: List<String>?,
        externalSync: Boolean?,
    ): FulfillmentInboundShipmentListPage =
        shipbobInboundShipmentClient.listInboundShipments(
            brandToken = brandToken,
            page = page,
            pageSize = pageSize,
            vendorIds = vendorIds,
            vendorStatuses = vendorStatuses,
            externalSync = externalSync,
        )

    override fun fetchVendorInventory(
        brandToken: Token<BRAND>,
        pageSize: Int,
        block: (List<InventoryItem>) -> Unit,
    ) {
        shipbobVendorInventoryFetcher.fetchVendorInventory(
            brandToken = brandToken,
            pageSize = pageSize,
            block = block,
        )
    }

    override fun fetchVendorInventoryByIds(brandToken: Token<BRAND>, inventoryIds: List<String>): List<InventoryItem> =
        shipbobVendorInventoryFetcher.fetchVendorInventoryByIds(
            brandToken = brandToken,
            inventoryIds = inventoryIds,
        )

    override fun fetchVendorProductMeasurements(
        brandToken: Token<BRAND>,
        updatedSince: String?,
        pageSize: Int,
        block: (List<VendorProductMeasurement>) -> Unit,
    ) {
        shipbobVendorInventoryFetcher.fetchVendorProductMeasurements(
            brandToken = brandToken,
            updatedSince = updatedSince,
            pageSize = pageSize,
            block = block,
        )
    }

    override fun fetchBundleVendorInventoryIds(brandToken: Token<BRAND>): Set<String> =
        shipbobVendorInventoryFetcher.fetchBundleVendorInventoryIds(brandToken)

    override fun fetchBundleComponentInventory(brandToken: Token<BRAND>): List<VendorBundle> =
        shipbobVendorInventoryFetcher.fetchBundleComponentInventory(brandToken)
}
