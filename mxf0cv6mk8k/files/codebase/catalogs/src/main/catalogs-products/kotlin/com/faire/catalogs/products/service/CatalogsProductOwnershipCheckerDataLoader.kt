package com.faire.catalogs.products.service

import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.persistence.ReadSession
import com.faire.product.ProductOwnershipChecker
import com.faire.product.ProductsCache
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CatalogsProductOwnershipCheckerDataLoader @Inject constructor(
    private val productsCache: ProductsCache,
) : ProductOwnershipChecker.DataLoader {
    override fun brandOwnsAllProducts(
        session: ReadSession,
        brandToken: Token<BRAND>,
        productTokens: Collection<Token<PRODUCT>>,
    ): Boolean {
        return ProductQueries.brandOwnsAllProducts(session, brandToken, productTokens.toSet())
    }

    override fun brandOwnsAllProductOptions(
        session: ReadSession,
        brandToken: Token<BRAND>,
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
    ): Boolean {
        return ProductOptionQueries.brandOwnsAllProductOptions(session, brandToken, productOptionTokens.toList())
    }

    override fun optionsBelongToProduct(
        session: ReadSession,
        productToken: Token<PRODUCT>,
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): Boolean {
        // check the products cache first, option tokens are globally unique. If they are found within the cache they
        // belongs to the product at _some point_ which is good enough for this verification. Otherwise, we fallback to
        // fetching from the database.
        val fromCache = productsCache.getProductTokensForOptions(productOptionTokens).entries.asSequence()
            .filter { (_, optionProductToken) -> optionProductToken == productToken }
            .mapToSet { (optionToken, _) -> optionToken }

        val missingOptions = productOptionTokens - fromCache
        if (missingOptions.isEmpty()) {
            return true
        }

        val existingOptionTokens = ProductOptionQueries.findByTokens(session, missingOptions).asSequence()
            .filter { it.productToken == productToken }
            .mapToSet { it.token }

        return (missingOptions - existingOptionTokens).isEmpty()
    }
}
