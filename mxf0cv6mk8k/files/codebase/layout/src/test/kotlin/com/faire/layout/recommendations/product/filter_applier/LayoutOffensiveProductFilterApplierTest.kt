package com.faire.layout.recommendations.product.filter_applier

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.recommendations.data_providers.OffensiveProductsDynamoBackedDataProvider
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class LayoutOffensiveProductFilterApplierTest {
    private val offensiveProductsDataProvider = mockk<OffensiveProductsDynamoBackedDataProvider>()

    @Test
    fun `removes products flagged offensive, preserving input order`() {
        val included = Token.generate<PRODUCT>()
        val offensive = Token.generate<PRODUCT>()
        val alsoIncluded = Token.generate<PRODUCT>()
        every { offensiveProductsDataProvider.get(any<Collection<String>>()) } returns mapOf(offensive.id to "offensive")

        val result = applier().filter(listOf(included, offensive, alsoIncluded))

        assertThat(result).containsExactly(included, alsoIncluded)
    }

    @Test
    fun `keeps every product when none are flagged offensive`() {
        val products = List(3) { Token.generate<PRODUCT>() }
        every { offensiveProductsDataProvider.get(any<Collection<String>>()) } returns mapOf()

        val result = applier().filter(products)

        assertThat(result).containsExactlyElementsOf(products)
    }

    private fun applier(): LayoutOffensiveProductFilterApplier = LayoutOffensiveProductFilterApplier(offensiveProductsDataProvider)
}
