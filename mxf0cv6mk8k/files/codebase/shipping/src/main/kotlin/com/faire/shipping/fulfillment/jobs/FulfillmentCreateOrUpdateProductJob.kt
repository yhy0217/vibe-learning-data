package com.faire.shipping.fulfillment.jobs

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.jobqueue.MqJob

/**
 * Job to push the latest catalog state for a single product to the fulfillment vendor.
 *
 * The job carries two parallel collections that both key off `productOptionToken`:
 *  - [productOptionDetails] — option-level catalog data (sku, gtin, ...).
 *  - [fulfillmentPreferences] — option-level fulfillment-preferences data (currently the
 *    fulfillment barcode).
 *
 * Either or both may be empty: the handler fetches what it couldn't supply from the received
 * event.
 */
data class FulfillmentCreateOrUpdateProductJob(
    val brandToken: Token<BRAND>,
    val productToken: Token<PRODUCT>,
    /** This allows us to skip fetching product details from the catalogs service if provided */
    val productDetails: ProductDetails? = null,
    val productOptionDetails: List<ProductOptionDetails>,
    /**
     * Per-option fulfillment preferences (currently just fulfillment barcodes). Nullable so
     * already-in-flight jobs serialized before this field existed deserialize cleanly through
     * Gson (which doesn't honor Kotlin data class defaults — missing fields become `null` and
     * would otherwise trip the compiler-inserted non-null parameter check). Defaults to `null`
     * because publishers come from different data sources and not every publisher has
     * preferences on hand — for example, product/option event consumers see catalog data but no
     * preferences, while the fulfillment-preferences event consumer sees the opposite. When this
     * is null/empty and the brand is opted into fulfillment-barcode sync, the job handler fills
     * in the missing data with a single catalogs RPC before pushing to the vendor.
     */
    val fulfillmentPreferences: List<ProductOptionFulfillmentPreferences>? = null,
) : MqJob

data class ProductDetails(
    val token: Token<PRODUCT>,
    val name: String,
    val description: String? = null,
    val unitMultiplier: Long,
    val madeInCountry: Country?,
)

data class ProductOptionDetails(
    val productOptionToken: Token<PRODUCT_OPTION>,
    val optionName: String,
    val hasTesters: Boolean,
    val brandCode: String?,
    val gtin: String?,
    val tariffCode: String?,
    val wholesalePriceCents: Long? = null,
)

/**
 * The fulfillment-preferences slice of a product option — kept in its own message instead of
 * folded into [ProductOptionDetails] so a publisher can supply preferences without claiming to
 * know the rest of the option's catalog data (and vice versa).
 */
data class ProductOptionFulfillmentPreferences(
    val productOptionToken: Token<PRODUCT_OPTION>,
    val fulfillmentBarcodes: List<String>? = null,
)
