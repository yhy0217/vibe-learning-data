// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.ReadSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BackendProductOwnershipCheckerDataLoader @Inject constructor() : ProductOwnershipChecker.DataLoader {
    override fun brandOwnsAllProducts(
        session: ReadSession,
        brandToken: Token<BRAND>,
        productTokens: Collection<Token<PRODUCT>>,
    ): Boolean {
        return ProductQueries.brandOwnsAllProducts(session, brandToken, productTokens)
    }

    override fun brandOwnsAllProductOptions(
        session: ReadSession,
        brandToken: Token<BRAND>,
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
    ): Boolean {
        return ProductOptionQueries.brandOwnsAllProductOptions(session, brandToken, productOptionTokens)
    }

    override fun optionsBelongToProduct(
        session: ReadSession,
        productToken: Token<PRODUCT>,
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): Boolean {
        return ProductOptionQueries.optionsBelongToProduct(
            session = session,
            productToken = productToken,
            productOptionTokens = productOptionTokens,
        )
    }
}
