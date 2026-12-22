package com.faire.catalogs.products.endpoint

import com.faire.api.requireRequestNotNull
import com.faire.catalogs.persistence.prepack.queries.ProductCollectionQueries
import com.faire.catalogs.products.service.BrandProductWriteService
import com.faire.catalogs.products.service.ProductTaxProfileManager
import com.faire.catalogs.products.service.RequestedTaxConfigurationResolver
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.protos.withMerchandisingType
import com.faire.persistence.Transactor
import com.faire.proto.data.CreateBrandProductRequest
import com.faire.proto.data.CreateBrandProductResponse
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Combines logic for multiple code paths and multiple services that create products.
 *
 * Use this whenever a [CreateBrandProductResponse] is needed.
 */
@Singleton
internal class ProductCreateApiHelper @Inject constructor(
    private val brandProductWriteService: BrandProductWriteService,
    private val productTaxProfileManager: ProductTaxProfileManager,
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
    private val requestedTaxConfigurationResolver: RequestedTaxConfigurationResolver,
) {
    fun createProduct(request: CreateBrandProductRequest): CreateBrandProductResponse {
        val product = requireRequestNotNull(request.product) { "Product is required" }

        val createdProduct = brandProductWriteService.createProduct(
            product.withMerchandisingType(),
        )

        val requestedTaxConfiguration = requestedTaxConfigurationResolver.resolve(request.taxConfiguration)
        val responseTaxConfiguration = requestedTaxConfiguration?.let { taxConfiguration ->
            // Use setAndGet to guarantee read-your-writes consistency
            productTaxProfileManager.setAndGetProductTaxProfile(
                productToken = createdProduct.token!!.toToken(),
                taxConfiguration = taxConfiguration,
            )
        }

        val prepacks = transactor.callPrimaryReadOnly { session ->
            val prePacks = ProductCollectionQueries.findNonDeletedPrePacksByProductToken(
                session,
                createdProduct.token!!.toToken(),
            )
            prePacks.map { wireAdapter.toWire(it) }
        }

        return CreateBrandProductResponse(
            product = createdProduct, // product manager should return validated created product
            prepacks = prepacks,
            taxConfiguration = responseTaxConfiguration,
        )
    }
}
