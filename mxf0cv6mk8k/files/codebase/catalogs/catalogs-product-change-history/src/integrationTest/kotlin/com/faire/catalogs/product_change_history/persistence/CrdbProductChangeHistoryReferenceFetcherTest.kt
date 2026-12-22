package com.faire.catalogs.product_change_history.persistence

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.product_change_history.TestProductChangeHistoryEntitiesModule
import com.faire.catalogs.product_change_history.persistence.entities.ProductChangeHistoryPersistenceModule
import com.faire.catalogs.product_change_history.service.recording.ProductChangeHistoryReferenceFetcher
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.product.ProductBuilder
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_CHANGE_HISTORY)
internal class CrdbProductChangeHistoryReferenceFetcherTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(TestCatalogsAppModule)
            install(ProductChangeHistoryPersistenceModule)
            install(TestProductChangeHistoryEntitiesModule)
        }
    }

    @Inject
    private lateinit var referenceFetcher: ProductChangeHistoryReferenceFetcher

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Test
    fun `fetches product option name by token`() {
        val productOptionToken = createProductOption(
            ProductOption(variations = listOf(ProductVariation("Size", "Large"), ProductVariation("Color", "Blue"))),
        )

        assertThat(referenceFetcher.getProductOptionName(productOptionToken)).isEqualTo("Blue / Large")
    }

    @Test
    fun `filters out default option name when fetching by token`() {
        val productOptionToken = createProductOption(ProductOption(variations = listOf()))

        assertThat(referenceFetcher.getProductOptionName(productOptionToken)).isNull()
    }

    @Test
    fun `returns no option name when the option no longer exists`() {
        assertThat(referenceFetcher.getProductOptionName(Token.generate<PRODUCT_OPTION>())).isNull()
    }

    private fun createProductOption(productOption: ProductOption): Token<PRODUCT_OPTION> {
        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get().addProductOptions(productOption).build(brand)

        return product.options.single().token!!.toToken()
    }
}
