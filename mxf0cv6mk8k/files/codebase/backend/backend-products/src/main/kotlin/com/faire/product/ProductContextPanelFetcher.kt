// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

@file:TagProductArea(ProductArea.MESSENGER_CONTEXT_PANEL)

package com.faire.product

import com.faire.api.ApiException.Companion.notFound
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.UrlFactory
import com.faire.core.context_panel.SingleProductSection
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.isDefaultOption
import com.faire.core.session.SessionDataProvider
import com.faire.persistence.Transactor
import com.faire.product.ProductBrandOwnershipResult.OWNED_BY_BRAND
import com.faire.products.inventory.ProductOptionAvailableInventoryFetcher
import com.faire.products.inventory.maybeGetInventoryKey
import com.faire.proto.data.Product
import com.faire.retailers.RetailerQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ProductContextPanelFetcher @Inject constructor(
    private val productOwnershipChecker: ProductOwnershipChecker,
    private val enhancedProductFetcher: EnhancedProductFetcher,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val sessionDataProvider: SessionDataProvider,
    private val transactor: Transactor,
    private val assembler: SingleProductContextPanelAssembler,
    private val productOptionAvailableInventoryFetcher: ProductOptionAvailableInventoryFetcher,
) {
    fun getProductContextPanel(productToken: Token<PRODUCT>): SingleProductSection {
        val sessionData = sessionDataProvider.getOrThrow()
        val brandToken = sessionData.brandToken
        val retailerToken = sessionData.retailerToken

        if (
            brandToken != null &&
            productOwnershipChecker.isProductOwnedByBrand(productToken, brandToken) != OWNED_BY_BRAND
        ) {
            throw notFound(productToken)
        }

        val urlFactory = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)
        val urlLink = if (brandToken != null) {
            urlFactory.brandProductPage(productToken)
        } else {
            urlFactory.productPage(productToken)
        }

        val retailerCountry = retailerToken?.let {
            transactor.callReplicaReadOnly { session ->
                RetailerQueries.getRetailerCountry(session, retailerToken)
            }
        }

        val (productData, defaultOptionAvailableQuantity) = transactor.callReplicaReadOnly { session ->
            val enhancedProductData = enhancedProductFetcher.getEnhancedProduct(
                session = session,
                productToken = productToken,
                overrideLocaleKey = null,
                includeInactivePrepacks = false,
                mergePrepacksIntoOptions = false,
                includeNotForIndividualSaleOptions = true,
                includeBackordered = false,
                includeTranslationOverrides = false,
            )
            val defaultOptionKey = enhancedProductData.product.options.singleOrNull()
                ?.takeIf { it.isDefaultOption() }
                ?.maybeGetInventoryKey()
            enhancedProductData to defaultOptionKey?.let { key ->
                productOptionAvailableInventoryFetcher.getAvailableUnitsInSession(session, setOf(key))[key]
            }
        }
        val product = productData.product

        if (retailerToken != null && product.lifecycleState != Product.LifecycleState.PUBLISHED) {
            throw notFound(productToken)
        }

        return assembler.assemble(
            product = product,
            prePacks = productData.prePacks,
            defaultOptionAvailableQuantity = defaultOptionAvailableQuantity,
            retailerCountry = retailerCountry,
            productPageUrl = urlLink.toString(),
        )
    }
}
