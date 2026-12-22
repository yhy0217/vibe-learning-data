package com.faire.layout.product

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.persistence.LocalizedProductDataProvider
import com.faire.localization.LocaleKey
import com.faire.proto.data.Image
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.LayoutProductOption
import com.faire.proto.data.Product
import com.faire.proto.data.TaxonomyType
import io.mockk.every
import io.mockk.mockk
import misk.scope.ActionScoped
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class LayoutProductsCacheTest {
    private val layoutEntitiesProvider = mockk<LayoutEntitiesProvider>()
    private val localizedProductDataProvider = mockk<LocalizedProductDataProvider>()
    private val localeKeyProvider = ActionScoped.of(LocaleKey.FRENCH)
    private val cache = LayoutProductsCache(
        layoutEntitiesProvider = layoutEntitiesProvider,
        localizedProductDataProvider = localizedProductDataProvider,
        localeKeyProvider = localeKeyProvider,
    )

    @Test
    fun `getProductsByTokens uses localized data and layout product fields`() {
        val productToken = Token.generate<PRODUCT>()
        val brandToken = Token.generate<BRAND>()
        val optionToken = Token.generate<PRODUCT_OPTION>()
        val layoutProduct = LayoutProduct(
            token = productToken.id,
            brandToken = brandToken.id,
            name = "english name",
            machineTranslatedEnglishName = "mt english name",
            description = "english description",
            machineTranslatedEnglishDescription = "mt english description",
            lifecycleState = Product.LifecycleState.PUBLISHED,
            state = Product.State.FOR_SALE,
            preorderable = false,
            images = listOf(Image(token = "img_1", url = "https://example.com/img_1")),
            optionTokens = listOf(optionToken.id),
            options = listOf(
                LayoutProductOption(
                    images = listOf(Image(token = "option_img", url = "https://example.com/option")),
                ),
            ),
            taxonomyType = TaxonomyType(token = "tt_1", name = "Candles"),
        )
        every {
            layoutEntitiesProvider.getLayoutProductsByToken(listOf(productToken))
        } returns mapOf(productToken to layoutProduct)
        every {
            localizedProductDataProvider.getLocalizedData(listOf(productToken), LocaleKey.FRENCH)
        } returns mapOf(
            productToken to LocalizedProductDataProvider.LocalizedData(
                name = "french name",
                description = "french description",
            ),
        )

        val localizedProduct = cache.getProductsByTokens(listOf(productToken)).getValue(productToken)

        assertThat(localizedProduct.brandToken).isEqualTo(brandToken)
        assertThat(localizedProduct.token).isEqualTo(productToken)
        assertThat(localizedProduct.name).isEqualTo("french name")
        assertThat(localizedProduct.description).isEqualTo("french description")
        assertThat(localizedProduct.bestImage?.token).isEqualTo("img_1")
        assertThat(localizedProduct.options).containsExactly(optionToken)
        assertThat(localizedProduct.taxonomyType?.token).isEqualTo("tt_1")
    }

    @Test
    fun `getProductsByTokens falls back to machine translated english when localized data is missing`() {
        val productToken = Token.generate<PRODUCT>()
        val brandToken = Token.generate<BRAND>()
        val layoutProduct = LayoutProduct(
            token = productToken.id,
            brandToken = brandToken.id,
            name = "english name",
            machineTranslatedEnglishName = "mt english name",
            description = "english description",
            machineTranslatedEnglishDescription = "mt english description",
            lifecycleState = Product.LifecycleState.PUBLISHED,
            state = Product.State.FOR_SALE,
        )
        every {
            layoutEntitiesProvider.getLayoutProductsByToken(listOf(productToken))
        } returns mapOf(productToken to layoutProduct)
        every {
            localizedProductDataProvider.getLocalizedData(listOf(productToken), LocaleKey.FRENCH)
        } returns mapOf()

        val localizedProduct = cache.getProductsByTokens(listOf(productToken)).getValue(productToken)

        assertThat(localizedProduct.name).isEqualTo("mt english name")
        assertThat(localizedProduct.description).isEqualTo("mt english description")
    }
}
