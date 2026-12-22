package com.faire.category

import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LayoutEntitiesProvider
import com.faire.proto.data.Image
import com.faire.proto.data.LayoutProduct
import com.faire.proto.layout.LayoutBrand
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.NAVIGATION_INFRASTRUCTURE)
internal class LayoutSubcategoryImageEntityResolverTest {
    private val layoutEntitiesProvider: LayoutEntitiesProvider = mockk()
    private val resolver = LayoutSubcategoryImageEntityResolver(layoutEntitiesProvider = layoutEntitiesProvider)

    @Test
    fun `selects the first product token with a usable image`() {
        val noImageToken = "prod_1".toToken<PRODUCT>()
        val withImageToken = "prod_2".toToken<PRODUCT>()
        val image = Image(url = "https://cdn.faire.com/product.jpeg")

        every { layoutEntitiesProvider.getLayoutProducts(listOf(noImageToken, withImageToken)) } returns listOf(
            LayoutProduct(token = noImageToken.id, images = listOf()),
            LayoutProduct(token = withImageToken.id, images = listOf(image)),
        )

        assertThat(resolver.selectTopProductImage(listOf(noImageToken, withImageToken))?.url)
            .isEqualTo(image.url)
    }

    @Test
    fun `selects every usable image for the given product tokens, in order`() {
        val noImageToken = "prod_1".toToken<PRODUCT>()
        val firstImageToken = "prod_2".toToken<PRODUCT>()
        val secondImageToken = "prod_3".toToken<PRODUCT>()
        val firstImage = Image(url = "https://cdn.faire.com/product-2.jpeg")
        val secondImage = Image(url = "https://cdn.faire.com/product-3.jpeg")

        every {
            layoutEntitiesProvider.getLayoutProducts(listOf(noImageToken, firstImageToken, secondImageToken))
        } returns listOf(
            LayoutProduct(token = noImageToken.id, images = listOf()),
            LayoutProduct(token = firstImageToken.id, images = listOf(firstImage)),
            LayoutProduct(token = secondImageToken.id, images = listOf(secondImage)),
        )

        val result = resolver.selectProductImages(listOf(noImageToken, firstImageToken, secondImageToken))

        assertThat(result.map { it.url }).containsExactly(firstImage.url, secondImage.url)
    }

    @Test
    fun `selects the first brand token with a squared image`() {
        val brandToken = "brand_1".toToken<BRAND>()
        val image = Image(url = "https://cdn.faire.com/brand.jpeg")

        every { layoutEntitiesProvider.getLayoutBrands(listOf(brandToken)) } returns
            listOf(LayoutBrand(token = brandToken.id, squaredImage = image))

        assertThat(resolver.selectTopBrandImage(listOf(brandToken))?.url).isEqualTo(image.url)
    }
}
