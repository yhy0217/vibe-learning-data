package com.faire.product.api

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toTokenOrNull
import com.faire.core.cache.WireCache
import com.faire.core.cache.getBrand
import com.faire.core.session.AccountDataProvider
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.buildFromSession
import com.faire.layout.migrating.ProductPromoMessagesCaller
import com.faire.product.OwningBrandCache
import com.faire.proto.data.ProductPromoMessagesResponse
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RealProductPromoMessagesApi @Inject constructor(
    private val accountDataProviderFactory: AccountDataProvider.Factory,
    private val owningBrandCache: OwningBrandCache,
    private val productPromoMessagesCaller: ProductPromoMessagesCaller,
    private val sessionDataProvider: SessionDataProvider,
    private val wireCache: WireCache,
) : ProductPromoMessagesApi {
    override fun getProductPromoMessages(
        productToken: Token<PRODUCT>,
        optionToken: String?,
    ): ProductPromoMessagesResponse {
        val sessionData = sessionDataProvider.getOrThrow()
        val brandToken = owningBrandCache.getOwningBrand(productToken)

        return productPromoMessagesCaller.getProductPromoMessages(
            productToken = productToken,
            optionToken = optionToken?.toTokenOrNull<PRODUCT_OPTION>(),
            sessionData = sessionData,
            retailer = accountDataProviderFactory.buildFromSession(sessionData).retailer,
            brandToken = brandToken,
            brand = wireCache.getBrand(brandToken),
        )
    }
}
