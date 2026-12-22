package com.faire.product_detail_page.producers

import com.faire.catalogs.products.ApparelCategoryProductCache
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class IsProductEligibleForVerticalImageryProducerTest {
    private val apparelCategoryProductCache = mockk<ApparelCategoryProductCache>()

    private val producer = IsProductEligibleForVerticalImageryProducer(apparelCategoryProductCache)

    private val productToken = "p_test_product".toToken<PRODUCT>()

    @Test
    fun `returns true when the product is in an apparel category`() {
        every { apparelCategoryProductCache.isApparelCategoryProduct(productToken) } returns true

        assertThat(producer.produces(productToken)).isTrue()
    }

    @Test
    fun `returns false when the product is not in an apparel category`() {
        every { apparelCategoryProductCache.isApparelCategoryProduct(productToken) } returns false

        assertThat(producer.produces(productToken)).isFalse()
    }
}
