package com.faire.category

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.selectProductPrimaryImage
import com.faire.proto.data.Image
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class LayoutSubcategoryImageEntityResolver @Inject internal constructor(
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
) : SubcategoryImageEntityResolver {
    override fun selectTopProductImage(productTokens: List<Token<PRODUCT>>): Image? {
        return layoutEntitiesProvider.getLayoutProducts(productTokens)
            .firstNotNullOfOrNull { it.selectProductPrimaryImage() }
    }

    override fun selectProductImages(productTokens: List<Token<PRODUCT>>): List<Image> {
        return layoutEntitiesProvider.getLayoutProducts(productTokens).mapNotNull { it.selectProductPrimaryImage() }
    }

    override fun selectTopBrandImage(brandTokens: List<Token<BRAND>>): Image? {
        return layoutEntitiesProvider.getLayoutBrands(brandTokens)
            .firstNotNullOfOrNull { it.squaredImage }
    }
}
