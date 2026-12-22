package com.faire.catalogs.client

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.test.ResettableFake
import com.faire.product.ProductCreationSource
import com.faire.test.throwingProxy
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

@Singleton
class RecordingCatalogsServiceClient @Inject constructor() :
    CatalogsServiceClient by throwingProxy<CatalogsServiceClient>(),
    ResettableFake {
    private val discontinuedOptionTokens: MutableList<Token<PRODUCT_OPTION>> = mutableListOf()
    private val backorderedOptionTokens: MutableList<Token<PRODUCT_OPTION>> = mutableListOf()

    @Synchronized
    fun discontinuedOptionTokens(): List<Token<PRODUCT_OPTION>> = discontinuedOptionTokens.toList()

    @Synchronized
    fun backorderedOptionTokens(): List<Token<PRODUCT_OPTION>> = backorderedOptionTokens.toList()

    @Synchronized
    override fun reset() {
        discontinuedOptionTokens.clear()
        backorderedOptionTokens.clear()
    }

    @Synchronized
    override fun discontinueProductOptionsAsync(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        options: Set<Token<PRODUCT_OPTION>>,
        changeSource: ProductCreationSource?,
    ) {
        discontinuedOptionTokens += options
    }

    @Synchronized
    override fun backorderProductOptionsAsync(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        options: Map<Token<PRODUCT_OPTION>, DateTime>,
        changeSource: ProductCreationSource?,
    ) {
        backorderedOptionTokens += options.keys
    }
}
