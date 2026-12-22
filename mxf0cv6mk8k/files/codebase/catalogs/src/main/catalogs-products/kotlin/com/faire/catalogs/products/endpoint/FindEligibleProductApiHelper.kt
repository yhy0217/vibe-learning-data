package com.faire.catalogs.products.endpoint

import com.faire.api.ApiException.Companion.notFound
import com.faire.api.ApiException.Companion.unauthorized
import com.faire.api.requireRequest
import com.faire.catalogs.products.service.BrandProductsSearchService
import com.faire.catalogs.settings.CatalogsSearchSetting.ENABLE_FIND_ELIGIBLE_SKU_FALLBACK_260610
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapNotNullToSet
import com.faire.common.toToken
import com.faire.core.session.SessionDataProvider
import com.faire.products.ProductDetailConverter
import com.faire.products.inventory.OptionInventoryKey
import com.faire.products.inventory.ProductOptionAvailableInventoryFetcher
import com.faire.proto.data.FindEligibleProductRequest
import com.faire.proto.data.FindEligibleProductResponse
import com.faire.proto.data.Product
import com.faire.proto.data.SearchEligibleProductsRequest.PreorderFilter
import com.faire.proto.data.SearchEligibleProductsResponse.ProductDetail
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Helper class for implementing the /find-eligible API.
 *
 * Will be used to share logic between backend and catalogs.
 */
@Singleton
internal class FindEligibleProductApiHelper @Inject internal constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val brandProductsSearchService: BrandProductsSearchService,
    private val productOptionAvailableInventoryFetcher: ProductOptionAvailableInventoryFetcher,
    private val productDetailConverter: ProductDetailConverter,
    private val settings: Settings,
) {
    fun findEligibleProduct(request: FindEligibleProductRequest): FindEligibleProductResponse {
        val brandToken = sessionDataProvider.get()?.brandOrEditAsBrandToken ?: throw unauthorized()
        val productToken = request.productToken?.toToken<PRODUCT>()
        val gtin = request.gtin
        requireRequest((productToken == null) != (gtin == null)) { "`productToken` xor `gtin` is required" }
        val product = if (productToken != null) {
            findProductByToken(
                brandToken = brandToken,
                productToken = productToken,
                mergePrePacksIntoOptions = request.mergePrePacksIntoOptions ?: false,
            )
        } else {
            findProductByGtinOrSku(
                brandToken = brandToken,
                scannedValue = gtin!!,
            )
        }

        val inventoryKeys = product.optionDetails.mapNotNullToSet { optionDetail ->
            if (product.productToken == null || optionDetail.productOptionToken == null) return@mapNotNullToSet null
            OptionInventoryKey(product.productToken!!.toToken(), optionDetail.productOptionToken!!.toToken())
        }
        val productOptionAvailableInventory = productOptionAvailableInventoryFetcher.getAvailableUnits(inventoryKeys)

        return FindEligibleProductResponse(
            product = product,
            productOptionAvailableInventory = productOptionAvailableInventory.entries.associate { (key, inventory) ->
                key.optionToken.id to inventory.toProto()
            },
        )
    }

    private fun findProductByToken(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        mergePrePacksIntoOptions: Boolean,
    ): ProductDetail {
        val product = brandProductsSearchService.findProductByToken(
            productToken = productToken,
            brandToken = brandToken,
            mergePrePacksIntoOptions = mergePrePacksIntoOptions,
        ) ?: throw notFound()
        return productDetailConverter.productToProductSearchResult(
            product = product,
            preorderFilter = PreorderFilter.ALL,
            shippingWindow = null,
        )
    }

    /**
     * Try the scanned barcode value as a GTIN first; if there's no match and the brand has SKU fallback enabled,
     * try interpreting the same value as a product option SKU (brandCode). The proto field is `gtin`, but iOS
     * passes whatever the scanner returned — for brands without GTINs that's often an internal SKU barcode.
     */
    private fun findProductByGtinOrSku(brandToken: Token<BRAND>, scannedValue: String): ProductDetail {
        val product = brandProductsSearchService.findProductByGtin(brandToken, scannedValue)
            ?: findProductBySkuFallback(brandToken, scannedValue)
            ?: throw notFound()
        return productDetailConverter.productToProductSearchResult(
            product = product,
            preorderFilter = PreorderFilter.ALL,
            shippingWindow = null,
        )
    }

    private fun findProductBySkuFallback(brandToken: Token<BRAND>, scannedValue: String): Product? {
        if (!settings.get(brandToken, ENABLE_FIND_ELIGIBLE_SKU_FALLBACK_260610)) return null
        return brandProductsSearchService.findProductBySku(brandToken, scannedValue)
    }
}
