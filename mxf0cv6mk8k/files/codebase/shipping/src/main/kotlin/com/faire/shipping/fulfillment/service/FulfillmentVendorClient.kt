package com.faire.shipping.fulfillment.service

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION

interface FulfillmentVendorClient {
    /**
     * Resolves the vendor authorization for [brandToken] from brand-keyed credentials.
     *
     * Callers that route by a non-brand key (e.g. product token) must resolve this outside that
     * routed scope and pass the result into [createVendorProduct], [updateVendorProduct], or
     * [searchVendorProducts], so the brand-keyed credential read (and any refresh write) is not
     * misrouted.
     */
    fun resolveAuthorization(brandToken: Token<BRAND>): String

    fun createVendorProduct(
        brandToken: Token<BRAND>,
        product: FulfillmentCreateProductRequest,
        authorization: String? = null,
    ): FulfillmentProductResponse

    fun createVendorPrepackProduct(
        brandToken: Token<BRAND>,
        prepack: FulfillmentCreatePrepackProductRequest,
        authorization: String? = null,
    ): FulfillmentPrepackProductResponse

    fun updateVendorProduct(
        brandToken: Token<BRAND>,
        product: FulfillmentUpdateProductRequest,
        authorization: String? = null,
    ): FulfillmentProductResponse

    fun deactivateVendorVariant(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        productOptionToken: Token<PRODUCT_OPTION>,
        optionName: String?,
        brandCode: String?,
    )

    fun searchVendorProducts(
        brandToken: Token<BRAND>,
        query: FulfillmentSearchQuery?,
        cursor: String? = null,
        authorization: String? = null,
    ): FulfillmentSearchProductsResponse

    fun createOrder(
        credentialContext: FulfillmentCredentialContext,
        request: FulfillmentCreateOrderRequest,
    ): FulfillmentCreateOrderResponse

    fun createInboundShipment(
        brandToken: Token<BRAND>,
        vendorFulfillmentCenterId: String,
        request: FulfillmentCreateInboundShipmentRequest,
    ): FulfillmentInboundShipmentResponse

    fun updateInboundShipmentTracking(
        brandToken: Token<BRAND>,
        vendorId: String,
        request: FulfillmentUpdateInboundShipmentTrackingRequest,
    )

    fun cancelInboundShipment(
        brandToken: Token<BRAND>,
        vendorId: String,
    ): FulfillmentInboundShipmentResponse

    fun fetchInboundShipment(
        brandToken: Token<BRAND>,
        vendorId: String,
    ): FulfillmentInboundShipmentFetchResult

    fun fetchInboundShipmentContainers(
        brandToken: Token<BRAND>,
        inboundShipment: FulfillmentInboundShipmentResponse,
    ): FulfillmentInboundShipmentFetchResult

    fun fetchInboundShipmentReceivingLabels(
        brandToken: Token<BRAND>,
        vendorId: String,
    ): ByteArray

    fun listInboundShipments(
        brandToken: Token<BRAND>,
        page: Int = 1,
        pageSize: Int = PAGE_SIZE_DEFAULT,
        vendorIds: List<String>? = null,
        vendorStatuses: List<String>? = null,
        externalSync: Boolean? = null,
    ): FulfillmentInboundShipmentListPage

    fun fetchVendorInventory(
        brandToken: Token<BRAND>,
        pageSize: Int = PAGE_SIZE_DEFAULT,
        block: (List<InventoryItem>) -> Unit,
    )

    /**
     * Fetch inventory for specific IDs.
     *
     * Must provide fewer than one page size worth of IDs.
     */
    fun fetchVendorInventoryByIds(
        brandToken: Token<BRAND>,
        inventoryIds: List<String>,
    ): List<InventoryItem>

    fun fetchVendorProductMeasurements(
        brandToken: Token<BRAND>,
        updatedSince: String?,
        pageSize: Int = PAGE_SIZE_DEFAULT,
        block: (List<VendorProductMeasurement>) -> Unit,
    ) = Unit

    fun fetchBundleVendorInventoryIds(brandToken: Token<BRAND>): Set<String> = setOf()

    /**
     * Returns the brand's bundle products together with the freshly-fetched on-hand quantity of each of their
     * components, so bundle availability can be derived from its components (the vendor reports bundle stock as 0).
     *
     * Defaults to an empty list so vendors without a bundle concept are a no-op.
     */
    fun fetchBundleComponentInventory(brandToken: Token<BRAND>): List<VendorBundle> = listOf()

    companion object {
        const val PAGE_SIZE_DEFAULT = 50
    }
}

data class InventoryItem(
    val vendorInventoryId: String,
    val sku: String?,
    val onHandQuantity: Long,
    val committedQuantity: Long,
    val fulfillableQuantity: Long? = null,
    val exceptionQuantity: Long? = null,
)

/**
 * One bundle's inventory inputs, produced by [FulfillmentVendorClient.fetchBundleComponentInventory] and consumed
 * by the bundle-inventory compute job.
 *
 * [bundleVendorInventoryId] is the vendor's inventory id for the bundle variant itself (it identifies the whole
 * bundle, not a component or SKU). The consumer resolves it to the Faire product option to write to — via the same
 * vendor-match lookup the main inventory sync uses — so the option token isn't carried here.
 *
 * [components] are the bundle's ingredients, each already resolved to its freshly-fetched on-hand. They are only
 * inputs to the availability calc (`min over components of floor(onHandQuantity / quantityPerBundle)`); we never
 * write inventory to a component (and some, e.g. shared packaging, aren't Faire products), so they are not keyed
 * by an option token.
 *
 * [bundleVendorSku] and each component's [VendorBundleComponent.vendorSku] are carried for logging/debugging only
 * (they are not used by the compute), to make it easy to trace a bundle and its ingredients back to ShipBob.
 */
data class VendorBundle(
    val bundleVendorInventoryId: String,
    val components: List<VendorBundleComponent>,
    val bundleVendorSku: String? = null,
)

data class VendorBundleComponent(
    /** Units of this component consumed by one bundle. */
    val quantityPerBundle: Long,
    /** On-hand in vendor units; `0` when the component could not be resolved. */
    val onHandQuantity: Long,
    val vendorSku: String? = null,
)
