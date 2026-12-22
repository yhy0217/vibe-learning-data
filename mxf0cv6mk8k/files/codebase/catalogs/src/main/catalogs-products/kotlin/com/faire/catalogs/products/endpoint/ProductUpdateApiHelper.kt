package com.faire.catalogs.products.endpoint

import com.faire.api.requireRequestNotNull
import com.faire.catalogs.persistence.prepack.queries.ProductCollectionQueries
import com.faire.catalogs.products.service.BrandProductWriteService
import com.faire.catalogs.products.service.ProductTaxProfileManager
import com.faire.catalogs.products.service.RequestedTaxConfigurationResolver
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.persistence.Transactor
import com.faire.proto.data.UpdateBrandProductRequest
import com.faire.proto.data.UpdateBrandProductResponse
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Provides a common entry point for implementing Product API update operations for a single product.
 */
@Singleton
class ProductUpdateApiHelper @Inject internal constructor(
    private val brandProductWriteService: BrandProductWriteService,
    private val productTaxProfileManager: ProductTaxProfileManager,
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
    private val requestedTaxConfigurationResolver: RequestedTaxConfigurationResolver,
) {
    fun updateBrandProductUpdate(
        request: UpdateBrandProductRequest,
    ): UpdateBrandProductResponse {
        val product = requireRequestNotNull(request.product) { "Product is required" }
        val productToken = requireRequestNotNull(product.token) { "Product must have token" }
        val requestContainsTaxConfiguration = request.updateTaxConfiguration == true

        val currentTaxConfiguration = if (!requestContainsTaxConfiguration) {
            val currentProduct = brandProductWriteService.getProduct(productToken)
            productTaxProfileManager.getTaxConfigurationForProduct(currentProduct)
        } else {
            null
        }

        val updatedProduct = brandProductWriteService.updateProduct(product)

        // Track the tax configuration that should be in the response
        val responseTaxConfiguration = if (requestContainsTaxConfiguration) {
            val requestedTaxConfiguration = requestedTaxConfigurationResolver.resolve(request.taxConfiguration)
            if (requestedTaxConfiguration != null) {
                // Use setAndGet to guarantee read-your-writes consistency
                productTaxProfileManager.setAndGetProductTaxProfile(
                    productToken = productToken.toToken(),
                    taxConfiguration = requestedTaxConfiguration,
                )
            } else {
                productTaxProfileManager.clearProductTaxProfile(productToken.toToken())
                null
            }
        } else if (currentTaxConfiguration != null) {
            // No tax configuration is given, need to apply current tax configuration to new product options
            // if applicable
            productTaxProfileManager.reapplyProductTaxProfile(productToken.toToken(), currentTaxConfiguration)
            currentTaxConfiguration
        } else {
            // No update to tax configuration, fetch from cache/replica
            productTaxProfileManager.getTaxConfigurationForProduct(updatedProduct)
        }

        val prepacks = transactor.callPrimaryReadOnly { session ->
            val prePacks = ProductCollectionQueries.findNonDeletedPrePacksByProductToken(
                session,
                updatedProduct.token!!.toToken(),
            )
            prePacks.map { wireAdapter.toWire(it) }
        }

        return UpdateBrandProductResponse(
            product = updatedProduct,
            prepacks = prepacks,
            taxConfiguration = responseTaxConfiguration,
        )
    }
}
