package com.faire.shipping.fulfillment.service

import com.faire.address.Country
import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.catalogs.proto.ListProductsRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.proto.data.Product
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.products.fulfillment.GetProductFulfillmentPreferencesRequest
import com.faire.shipping.fulfillment.jobs.ProductDetails
import com.faire.shipping.fulfillment.jobs.ProductOptionDetails
import com.faire.shipping.fulfillment.jobs.ProductOptionFulfillmentPreferences
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentCredentialsQueries
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentProductVendorMatchesQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.FULFILLED_BY_FAIRE)

@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentProductService @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val fulfillmentVendorClient: FulfillmentVendorClient,
    private val fulfillmentProductVendorMatchWriter: FulfillmentProductVendorMatchWriter,
    private val catalogsServiceClient: CatalogsServiceClient,
    private val clock: Clock,
) {
    /**
     * Returns the brand tokens from [brandTokens] that are part of Fulfilled by Faire through Faire's integration.
     *
     * This considers their integration to be active if they have authentication credentials that are valid at this point in time.
     * If a brand's credentials expire, this will stop returning their token.
     */
    fun filterFulfilledByFaireBrandsWithActiveIntegration(brandTokens: Set<Token<BRAND>>): Set<Token<BRAND>> {
        return transactor.callReplicaReadOnly { session ->
            FulfillmentCredentialsQueries.existsByBrandTokensWithValidAuth(
                session = session,
                brandTokens = brandTokens,
                now = clock.currentDateTime(),
            )
        }
    }

    fun handleProductUpdates(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        productDetails: ProductDetails?,
        productOptionDetails: List<ProductOptionDetails>,
        fulfillmentPreferences: List<ProductOptionFulfillmentPreferences>,
    ) {
        // The set of options we'll push is the union of what the caller supplied on either side:
        // any option that the publisher knew about *or* had preferences for. We then fill in the
        // missing pieces from each side using whichever source has them.
        val optionDetailsByToken = productOptionDetails.associateBy { it.productOptionToken }
        val preferencesByToken = fulfillmentPreferences.associateBy { it.productOptionToken }
        val requiredOptionTokens = optionDetailsByToken.keys + preferencesByToken.keys

        val product = if (needsProductFetch(productDetails, optionDetailsByToken.keys, requiredOptionTokens)) {
            fetchProduct(brandToken, productToken) ?: return
        } else {
            null
        }
        val resolvedDetails = productDetails ?: product?.let { toProductDetails(it) } ?: return

        // Combine: an option-by-token map drawn from the caller-supplied list first, falling
        // back to the fetched product for anything the caller didn't have. When neither side
        // had any options at all, fall back to the fetched product's full active-options list
        // so the vendor isn't told to clear all variants.
        val resolvedOptionDetails = if (requiredOptionTokens.isEmpty()) {
            product?.let { toProductOptionDetails(it) }.orEmpty()
        } else {
            val productOptionsByToken = product?.let { toProductOptionDetails(it) }
                ?.associateBy { it.productOptionToken }
                .orEmpty()
            requiredOptionTokens.mapNotNull { token ->
                optionDetailsByToken[token] ?: productOptionsByToken[token]
            }
        }

        // Combine: barcode-by-token drawn from the caller-supplied preferences first, falling
        // back to the catalogs RPC result for anything the caller didn't have. The "missing"
        // set is computed from `resolvedOptionDetails`, not `requiredOptionTokens`, so the
        // empty/empty product-event fallback (where requiredOptionTokens is empty but
        // resolvedOptionDetails has been filled from the product's active options) still
        // triggers the barcode RPC. Otherwise we'd emit no fulfillment barcodes for every
        // option on every ProductEvent and wipe ShipBob's existing barcodes.
        val resolvedOptionTokens = resolvedOptionDetails.mapToSet { it.productOptionToken }
        val fetchedBarcodesByToken = fetchBarcodesIfNeeded(
            tokensMissingPreferences = resolvedOptionTokens - preferencesByToken.keys,
        )
        val barcodesByOption = resolvedOptionDetails.associate { option ->
            val token = option.productOptionToken
            val barcodes = preferencesByToken[token]?.fulfillmentBarcodes
            token to (barcodes ?: fetchedBarcodesByToken[token].orEmpty())
        }

        val skippedOptionTokens = mutableListOf<String>()
        val optionsToSync = resolvedOptionDetails.filter { option ->
            val hasBarcode = barcodesByOption[option.productOptionToken].orEmpty().isNotEmpty()
            if (!hasBarcode) {
                skippedOptionTokens.add(option.productOptionToken.id)
            }
            hasBarcode
        }
        if (skippedOptionTokens.isNotEmpty()) {
            logger.info(
                "Skipping sync to ShipBob of product options without fulfillment barcode",
                mapOf(
                    "productToken" to productToken.id,
                    "productOptionTokens" to skippedOptionTokens,
                ),
            )
        }
        if (optionsToSync.isEmpty()) {
            logger.info(
                "Skipping product push to ShipBob — no options with fulfillment barcodes to sync",
                mapOf("productToken" to productToken.id, "brandToken" to brandToken.id),
            )
            return
        }

        createOrUpdateVendorProduct(
            brandToken = brandToken,
            productDetails = resolvedDetails,
            productOptionDetails = optionsToSync,
            barcodesByOption = barcodesByOption,
        )
    }

    /**
     * Decide whether `handleProductUpdates` needs to issue a `listProducts` RPC. We fetch when:
     *  - `productDetails` is missing (we need name/description/etc.), or
     *  - any required option token is missing from the caller-supplied option details (we need
     *    that option's catalog fields), or
     *  - neither side supplied any options (we need to fall back to the product's active options
     *    so the vendor isn't told to clear all variants).
     */
    private fun needsProductFetch(
        productDetails: ProductDetails?,
        suppliedOptionTokens: Set<Token<PRODUCT_OPTION>>,
        requiredOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): Boolean {
        if (productDetails == null) return true
        if (requiredOptionTokens.isEmpty()) return true
        return (requiredOptionTokens - suppliedOptionTokens).isNotEmpty()
    }

    /**
     * Issue a `getProductOptionFulfillmentPreferences` RPC for [tokensMissingPreferences], or
     * return an empty map when there is nothing to fetch.
     */
    private fun fetchBarcodesIfNeeded(
        tokensMissingPreferences: Set<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, List<String>> {
        if (tokensMissingPreferences.isEmpty()) return mapOf()
        return fetchBarcodesByOptionToken(tokensMissingPreferences)
    }

    /**
     * Issue a single RPC to catalogs for the per-option fulfillment preferences of [optionTokens]
     * and return barcodes-by-token. Tokens with no recorded preference simply won't appear in the
     * returned map.
     */
    private fun fetchBarcodesByOptionToken(
        optionTokens: Set<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, List<String>> {
        return catalogsServiceClient
            .getProductOptionFulfillmentPreferences(
                GetProductFulfillmentPreferencesRequest(productOptionTokens = optionTokens.map { it.id }),
            )
            .fulfillmentPreferencesByOptionToken
            .mapKeys { (tokenId, _) -> tokenId.toToken<PRODUCT_OPTION>() }
            .mapValues { (_, prefs) -> prefs.fulfillmentBarcodes }
    }

    private fun fetchProduct(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
    ): Product? {
        val product = catalogsServiceClient.listProducts(
            ListProductsRequest(
                brandToken = brandToken.id,
                productTokens = listOf(productToken.id),
            ),
        ).products.singleOrNull()

        if (product == null) {
            logger.warn(
                message = "Product not found for token: $productToken",
                metadata = mapOf("brandToken" to brandToken, "productToken" to productToken),
            )
        }
        return product
    }

    private fun toProductDetails(product: Product): ProductDetails {
        return ProductDetails(
            token = product.token!!.toToken<PRODUCT>(),
            name = product.name!!,
            description = product.description,
            unitMultiplier = product.unitMultiplier ?: 1,
            madeInCountry = product.madeInCountry?.let { Country.from(it) },
        )
    }

    private fun toProductOptionDetails(product: Product): List<ProductOptionDetails> {
        return product.options
            .filter { it.lifecycleState != Product.LifecycleState.SOFT_DELETED }
            .mapNotNull { option ->
                val token = option.token?.toToken<PRODUCT_OPTION>() ?: return@mapNotNull null
                ProductOptionDetails(
                    productOptionToken = token,
                    optionName = option.displayName ?: option.name.orEmpty(),
                    hasTesters = option.hasTesters ?: false,
                    brandCode = option.brandCode,
                    gtin = option.gtin,
                    tariffCode = option.tariffCode ?: option.predictedTariffCode,
                    wholesalePriceCents = option.prices
                        .firstOrNull { it.geoConstraint?.country == ISO3166Alpha3.USA }
                        ?.wholesalePrice?.amountCents,
                )
            }
    }

    fun resolveAuthorization(brandToken: Token<BRAND>): String =
        fulfillmentVendorClient.resolveAuthorization(brandToken)

    /**
     * Creates a product in the fulfillment vendor system.
     *
     * Attempts to handle cases where the product already exists in the vendor system.
     */
    fun createVendorProduct(
        brandToken: Token<BRAND>,
        product: FulfillmentCreateProductRequest,
        authorization: String? = null,
    ): FulfillmentProductResponse {
        return try {
            fulfillmentVendorClient.createVendorProduct(
                brandToken = brandToken,
                product = product,
                authorization = authorization,
            )
        } catch (e: FulfillmentVendorClientException.ProductAlreadyExists) {
            // This can happen if the product was previously created but we didn't record it in our DB.
            // In this case, we fetch the product from the vendor and record it.
            val existingSku = e.existingSkus.firstOrNull() ?: run {
                logger.error(
                    throwable = e,
                    message = "Cannot recover from ProductAlreadyExists error without SKU",
                    metadata = mapOf("brandToken" to brandToken.id, "productToken" to product.productToken.id),
                )
                throw e
            }
            val existingProducts = fulfillmentVendorClient.searchVendorProducts(
                brandToken = brandToken,
                query = FulfillmentSearchQuery(
                    sku = existingSku,
                ),
                authorization = authorization,
            )
            if (existingProducts.products.size != 1) {
                logger.warn(
                    throwable = e,
                    message = "Expected exactly one existing product for SKU, but found ${existingProducts.products.size}",
                    metadata = mapOf(
                        "brandToken" to brandToken.id,
                        "productToken" to product.productToken.id,
                        "sku" to existingSku,
                    ),
                )
                throw e
            }
            val existingProduct = existingProducts.products.first()
            val expectedOptionTokens = product.options.mapToSet { it.productOptionToken }
            val matchingVariants = existingProduct.options.filter { it.productOptionToken in expectedOptionTokens }
            if (matchingVariants.isEmpty()) {
                logger.warn(
                    throwable = e,
                    message = "ShipBob product matched on SKU has no variants matching the current Faire product",
                    metadata = mapOf(
                        "brandToken" to brandToken.id,
                        "productToken" to product.productToken.id,
                        "shipbobProductId" to existingProduct.vendorId,
                        "originalSku" to existingSku,
                        "expectedOptionTokens" to expectedOptionTokens,
                        "shipbobOptionTokens" to existingProduct.options.map { it.productOptionToken },
                    ),
                )
                throw e
            }
            if (matchingVariants.size < expectedOptionTokens.size) {
                val matchedOptionTokens = matchingVariants.mapToSet { it.productOptionToken }
                logger.warn(
                    message = "ShipBob product is missing some variants for the current Faire product",
                    metadata = mapOf(
                        "brandToken" to brandToken.id,
                        "productToken" to product.productToken.id,
                        "shipbobProductId" to existingProduct.vendorId,
                        "matchedOptionTokens" to matchedOptionTokens,
                        "unmappedOptionTokens" to expectedOptionTokens - matchedOptionTokens,
                    ),
                )
            }
            val productWithMatchingVariants = existingProduct.copy(options = matchingVariants)
            fulfillmentProductVendorMatchWriter.saveProductVendorMatches(
                productToken = product.productToken,
                response = productWithMatchingVariants,
                fulfillmentVendor = existingProducts.fulfillmentVendor,
            )

            productWithMatchingVariants
        }
    }

    private fun createOrUpdateVendorProduct(
        brandToken: Token<BRAND>,
        productDetails: ProductDetails,
        productOptionDetails: List<ProductOptionDetails>,
        barcodesByOption: Map<Token<PRODUCT_OPTION>, List<String>>,
    ) {
        val authorization = fulfillmentVendorClient.resolveAuthorization(brandToken)
        val productExists = transactor.callReplicaReadOnly { session ->
            FulfillmentProductVendorMatchesQueries.existsByProductToken(session, productDetails.token)
        }
        if (productExists) {
            fulfillmentVendorClient.updateVendorProduct(
                brandToken = brandToken,
                product = buildFulfillmentUpdateProductRequest(productDetails, productOptionDetails, barcodesByOption),
                authorization = authorization,
            )
        } else {
            createVendorProduct(
                brandToken = brandToken,
                product = buildFulfillmentCreateProductRequest(productDetails, productOptionDetails, barcodesByOption),
                authorization = authorization,
            )
        }
    }

    private fun buildFulfillmentCreateProductRequest(
        productDetails: ProductDetails,
        events: List<ProductOptionDetails>,
        barcodesByOption: Map<Token<PRODUCT_OPTION>, List<String>>,
    ): FulfillmentCreateProductRequest {
        return FulfillmentCreateProductRequest(
            productToken = productDetails.token,
            name = productDetails.name,
            description = productDetails.description,
            unitMultiplier = productDetails.unitMultiplier,
            madeInCountry = productDetails.madeInCountry,
            options = events.map { event ->
                FulfillmentCreateProductOption(
                    productOptionToken = event.productOptionToken,
                    name = event.optionName,
                    hasTesters = event.hasTesters,
                    sku = event.brandCode,
                    gtin = event.gtin,
                    tariffCode = event.tariffCode,
                    wholesalePriceCents = event.wholesalePriceCents,
                    fulfillmentBarcodes = barcodesByOption[event.productOptionToken].orEmpty(),
                )
            },
        )
    }

    private fun buildFulfillmentUpdateProductRequest(
        productDetails: ProductDetails,
        events: List<ProductOptionDetails>,
        barcodesByOption: Map<Token<PRODUCT_OPTION>, List<String>>,
    ): FulfillmentUpdateProductRequest {
        return FulfillmentUpdateProductRequest(
            productToken = productDetails.token,
            name = productDetails.name,
            description = productDetails.description,
            unitMultiplier = productDetails.unitMultiplier,
            madeInCountry = productDetails.madeInCountry,
            options = events.map { event ->
                FulfillmentUpdateProductOption(
                    productOptionToken = event.productOptionToken,
                    name = event.optionName,
                    hasTesters = event.hasTesters,
                    sku = event.brandCode,
                    gtin = event.gtin,
                    tariffCode = event.tariffCode,
                    wholesalePriceCents = event.wholesalePriceCents,
                    fulfillmentBarcodes = barcodesByOption[event.productOptionToken].orEmpty(),
                )
            },
        )
    }
}
