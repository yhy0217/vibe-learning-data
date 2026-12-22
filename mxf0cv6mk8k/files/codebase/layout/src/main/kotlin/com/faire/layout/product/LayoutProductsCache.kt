package com.faire.layout.product

import com.faire.api.ApiException.Companion.notFound
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.session.CurrentUser
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.machineTranslatedEnglishDescription
import com.faire.layout.machineTranslatedEnglishName
import com.faire.layout.persistence.LocalizedProductDataProvider
import com.faire.layout.selectProductPrimaryImage
import com.faire.localization.LocaleKey
import com.faire.product.ProductsCache
import com.faire.product.ProductsCache.LocalizedProduct
import com.faire.product.ProductsCache.LocalizedProductOption
import com.faire.proto.data.LayoutProduct
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

@Singleton
internal class LayoutProductsCache @Inject constructor(
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
    private val localizedProductDataProvider: LocalizedProductDataProvider,
    @CurrentUser private val localeKeyProvider: ActionScoped<LocaleKey>,
) : ProductsCache {
    override fun getProductsByTokens(
        productTokens: Collection<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, LocalizedProduct> {
        return getProductsByTokens(getLocaleKey(), productTokens)
    }

    override fun getProductsByTokens(
        localeKey: LocaleKey,
        productTokens: Collection<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, LocalizedProduct> {
        if (productTokens.isEmpty()) {
            return mapOf()
        }

        val layoutProducts = layoutEntitiesProvider.getLayoutProductsByToken(productTokens)
        val localizedDataByToken = localizedProductDataProvider.getLocalizedData(
            productTokens.toList(),
            localeKey,
        )
        return layoutProducts.mapValues { (productToken, layoutProduct) ->
            layoutProduct.toLocalizedProduct(
                productToken = productToken,
                localizedData = localizedDataByToken[productToken],
            )
        }
    }

    override fun getProduct(productToken: Token<PRODUCT>): LocalizedProduct {
        return getProductsByTokens(listOf(productToken)).values.singleOrNull()
            ?: throw notFound(entityToken = productToken, message = "Product does not exist")
    }

    override fun getProductOptions(
        optionKeys: Collection<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, LocalizedProductOption> {
        TODO("Not yet implemented")
    }

    override fun getProductOption(optionToken: Token<PRODUCT_OPTION>): LocalizedProductOption {
        TODO("Not yet implemented")
    }

    override fun getProductTokensForOptions(
        optionTokens: Collection<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, Token<PRODUCT>> {
        TODO("Not yet implemented")
    }

    override fun getOptionTokensByProduct(
        productTokens: Collection<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, Set<Token<PRODUCT_OPTION>>> {
        TODO("Not yet implemented")
    }

    private fun getLocaleKey(): LocaleKey {
        return try {
            localeKeyProvider.get()
        } catch (_: IllegalStateException) {
            LocaleKey.ENGLISH
        }
    }
}

private fun LayoutProduct.toLocalizedProduct(
    productToken: Token<PRODUCT>,
    localizedData: LocalizedProductDataProvider.LocalizedData?,
): LocalizedProduct {
    return LocalizedProduct(
        brandToken = brandToken!!.toToken(),
        token = productToken,
        name = localizedData?.name ?: machineTranslatedEnglishName() ?: "",
        description = localizedData?.description ?: machineTranslatedEnglishDescription(),
        lifecycleState = lifecycleState!!,
        saleState = state!!,
        preorderable = preorderable == true,
        bestImage = selectProductPrimaryImage(),
        images = images,
        taxonomyType = taxonomyType,
        options = optionTokens.mapToSet { it.toToken() },
    )
}
