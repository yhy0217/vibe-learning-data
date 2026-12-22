package com.faire.product_detail_page.producers

import com.faire.category.ProductInformationCategoryProvider
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ProductInformation.ProductInformationCategory.APPAREL
import com.faire.proto.data.ProductInformation.ProductInformationCategory.FOOD_AND_BEVERAGE
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class IsFoodAndBeverageProductProducerTest {
    private val productInformationCategoryProvider = mockk<ProductInformationCategoryProvider>()

    private val producer = IsFoodAndBeverageProductProducer(
        productInformationCategoryProvider = productInformationCategoryProvider,
    )

    private val productToken: Token<PRODUCT> = "p_product".toToken()

    @Test
    fun `returns true when product matches the food and beverage category`() {
        every {
            productInformationCategoryProvider.getMatchingProductInformationCategories(productToken)
        } returns listOf(FOOD_AND_BEVERAGE)

        assertThat(producer.produces(productToken)).isTrue()
    }

    @Test
    fun `returns false when product does not match the food and beverage category`() {
        every {
            productInformationCategoryProvider.getMatchingProductInformationCategories(productToken)
        } returns listOf(APPAREL)

        assertThat(producer.produces(productToken)).isFalse()
    }

    @Test
    fun `returns false when product matches no categories`() {
        every {
            productInformationCategoryProvider.getMatchingProductInformationCategories(productToken)
        } returns listOf()

        assertThat(producer.produces(productToken)).isFalse()
    }
}
