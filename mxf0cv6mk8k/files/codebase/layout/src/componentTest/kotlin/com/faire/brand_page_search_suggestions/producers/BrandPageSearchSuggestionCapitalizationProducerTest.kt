package com.faire.brand_page_search_suggestions.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.layout.LayoutComponentTestModule
import com.faire.layout.persistence.LocalizedProductDataProvider
import com.faire.layout_compiler.product_tiles.LayoutAutoCapitalizationFactoryDataLoader
import com.faire.layout_compiler.product_tiles.LayoutAutoCapitalizationFactoryDataLoader.ProductAndBrand
import com.faire.product.AutoCapitalization
import com.faire.product.AutoCapitalizationFactory
import com.faire.proto.data.LayoutProduct
import com.faire.proto.layout.LayoutBrand
import com.google.inject.TypeLiteral
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val BRAND_NAME = "Faire Co"
private const val PRODUCT_NAME = "soy candle jar"
private const val CAPITALIZED_NAME = "Soy Candle Jar"

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_PRODUCT_SEARCH_SUGGESTIONS)
internal class BrandPageSearchSuggestionCapitalizationProducerTest {
    private val mockLocalizedProductDataProvider = mockk<LocalizedProductDataProvider>(relaxed = true)
    private val mockAutoCapitalizationFactory =
        mockk<AutoCapitalizationFactory<ProductAndBrand, LayoutAutoCapitalizationFactoryDataLoader>>(relaxed = true)

    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(LayoutComponentTestModule(installSettingsModules = true))
            bind<LocalizedProductDataProvider>().toInstance(mockLocalizedProductDataProvider)
            bind(
                object : TypeLiteral<AutoCapitalizationFactory<ProductAndBrand, LayoutAutoCapitalizationFactoryDataLoader>>() {},
            ).toInstance(mockAutoCapitalizationFactory)
        }
    }

    @Inject
    private lateinit var producer: BrandPageSearchSuggestionCapitalizationProducer

    private val brandToken: Token<BRAND> = Token.generate()
    private val productToken: Token<PRODUCT> = Token.generate()
    private val brand = Result.success<LayoutBrand?>(LayoutBrand(token = brandToken.id, name = BRAND_NAME))

    @Test
    fun `failed products result returns empty map`() {
        assertThat(producer.produce(products = Result.failure(RuntimeException("timeout")), brand = brand)).isEmpty()
    }

    @Test
    fun `empty products returns empty map`() {
        assertThat(producer.produce(products = Result.success(mapOf()), brand = brand)).isEmpty()
    }

    @Test
    fun `null brand returns empty map`() {
        val product = LayoutProduct(token = productToken.id, name = PRODUCT_NAME)

        assertThat(producer.produce(products = Result.success(mapOf(productToken to product)), brand = Result.success(null))).isEmpty()
    }

    @Test
    fun `failed brand result returns empty map`() {
        val product = LayoutProduct(token = productToken.id, name = PRODUCT_NAME)

        assertThat(
            producer.produce(products = Result.success(mapOf(productToken to product)), brand = Result.failure(RuntimeException("timeout"))),
        ).isEmpty()
    }

    @Test
    fun `successful path returns capitalized names from factory`() {
        val product = LayoutProduct(token = productToken.id, name = PRODUCT_NAME)
        val mockAutoCapitalization = mockk<AutoCapitalization>(relaxed = true)
        every { mockLocalizedProductDataProvider.getLocalizedData(any(), any()) } returns mapOf()
        every { mockAutoCapitalizationFactory.computeCapitalization(any(), any(), any()) } returns mockAutoCapitalization
        every { mockAutoCapitalization.canCapitalizeProduct(productToken) } returns true
        every {
            mockAutoCapitalization.capitalize(
                productToken = productToken,
                capitalizeName = true,
                capitalizeDescription = any(),
            )
        } returns mockk { every { name } returns CAPITALIZED_NAME }

        assertThat(
            producer.produce(products = Result.success(mapOf(productToken to product)), brand = brand),
        ).containsEntry(productToken, CAPITALIZED_NAME)
    }
}
