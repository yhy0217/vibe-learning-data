package com.faire.shipping.fulfillment.service

import com.faire.shipping.proto.FulfillmentVendor

data class FulfillmentSearchProductsResponse(
    val products: List<FulfillmentProductResponse>,
    /**
     * A cursor to be used to fetch the next page of results. Will be `null` if there are no more results.
     *
     * Note that this string is implementation-specific. If a vendor doesn't support cursor-based pagination,
     * the fulfillment vendor client must define how this field is populated (e.g. Vendor X client stringifies page
     * and page size manually, and then extracts those later on to send them to the vendor properly]).
     */
    val cursor: String?,
    val fulfillmentVendor: FulfillmentVendor,
)

data class FulfillmentSearchQuery(
    val sku: String? = null,
)
