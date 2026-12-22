package com.faire.product_detail_page.producers

import com.faire.category.ProductInformationCategoryProvider
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.ProductInformation.ProductInformationCategory.FOOD_AND_BEVERAGE
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class IsFoodAndBeverageProductProducer @Inject constructor(
    private val productInformationCategoryProvider: ProductInformationCategoryProvider,
) : Producer {
    @Produces
    fun produces(productToken: Token<PRODUCT>): Boolean {
        return FOOD_AND_BEVERAGE in productInformationCategoryProvider.getMatchingProductInformationCategories(productToken)
    }
}
