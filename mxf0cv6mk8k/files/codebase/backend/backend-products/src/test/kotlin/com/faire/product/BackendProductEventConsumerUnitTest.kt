package com.faire.product

import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCTS_PLATFORM)
// This is not following our naming convention because we have a BackendProductEventConsumerTest in another module already.
internal class BackendProductEventConsumerUnitTest {

    private val consumer = BackendProductEventConsumer(gson = mockk(relaxed = true))

    private fun productEvent(brandToken: Token<BRAND>): ProductEvent = mockk {
        every { this@mockk.brandToken } returns brandToken
    }

    @Test
    fun `groups products from the same brand into one batch`() {
        val brand = "b_brand1".toToken<BRAND>()
        val events = mapOf(
            "p_product1".toToken<PRODUCT>() to productEvent(brand),
            "p_product2".toToken<PRODUCT>() to productEvent(brand),
        )

        val batches = consumer.groupBatches(events).toList()

        assertThat(batches).hasSize(1)
        assertThat(batches[0]).hasSize(2)
    }

    @Test
    fun `splits products from different brands into separate batches`() {
        val brand1 = "b_brand1".toToken<BRAND>()
        val brand2 = "b_brand2".toToken<BRAND>()
        val events = mapOf(
            "p_product1".toToken<PRODUCT>() to productEvent(brand1),
            "p_product2".toToken<PRODUCT>() to productEvent(brand2),
        )

        val batches = consumer.groupBatches(events).toList()

        assertThat(batches).hasSize(2)
        assertThat(batches.map { it.keys.toSet() }).containsExactlyInAnyOrder(
            setOf("p_product1".toToken()),
            setOf("p_product2".toToken()),
        )
    }

    @Test
    fun `each batch contains only events from one brand`() {
        val brand1 = "b_brand1".toToken<BRAND>()
        val brand2 = "b_brand2".toToken<BRAND>()
        val p1 = "p_product1".toToken<PRODUCT>()
        val p2 = "p_product2".toToken<PRODUCT>()
        val p3 = "p_product3".toToken<PRODUCT>()
        val ev1 = productEvent(brand1)
        val ev2 = productEvent(brand1)
        val ev3 = productEvent(brand2)
        val events = mapOf(p1 to ev1, p2 to ev2, p3 to ev3)

        val batches = consumer.groupBatches(events).toList()

        assertThat(batches).hasSize(2)
        val brand1Batch = batches.single { it.size == 2 }
        assertThat(brand1Batch).containsExactlyInAnyOrderEntriesOf(mapOf(p1 to ev1, p2 to ev2))
        val brand2Batch = batches.single { it.size == 1 }
        assertThat(brand2Batch).containsExactlyInAnyOrderEntriesOf(mapOf(p3 to ev3))
    }

    @Test
    fun `returns empty iterable for empty input`() {
        val batches = consumer.groupBatches(mapOf()).toList()

        assertThat(batches).isEmpty()
    }
}
