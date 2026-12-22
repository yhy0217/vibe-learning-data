package com.faire.catalogs.products

import com.faire.catalogs.products.entities.ProductOptionUpdateStatus.HasUpdates
import com.faire.catalogs.products.entities.ProductOptionUpdateStatus.NoUpdates
import com.faire.catalogs.products.entities.ProductOptionUpdateStatuses
import com.faire.catalogs.products.entities.ProductOptionUpdateStatuses.Companion.merge
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCTS_PLATFORM)
internal class ProductOptionUpdateStatusesTest {
    private val optionToken1 = "po_1".toToken<PRODUCT_OPTION>()
    private val optionToken2 = "po_2".toToken<PRODUCT_OPTION>()
    private val optionToken3 = "po_3".toToken<PRODUCT_OPTION>()

    @Test
    fun `from filters values`() {
        val statuses = ProductOptionUpdateStatuses.from(optionToken1 to HasUpdates, optionToken2 to NoUpdates)
        assertThat(statuses.updatedTokenSet).containsExactly(optionToken1)

        assertThat(statuses.isUpdated(optionToken1)).isTrue()
        assertThat(statuses.isUpdated(optionToken2)).isFalse()
        assertThat(statuses.isUpdated(optionToken3)).isFalse()
    }

    @Test
    fun `from returns empty if there's no values`() {
        val statuses = ProductOptionUpdateStatuses.from()
        assertThat(statuses).isSameAs(ProductOptionUpdateStatuses.EMPTY)
    }

    @Test
    fun `buildUpdates creates an identical input to vararg from`() {
        val fromPairs = ProductOptionUpdateStatuses.from(optionToken1 to HasUpdates, optionToken2 to NoUpdates)
        val buildUpdates = ProductOptionUpdateStatuses.buildUpdates {
            put(optionToken1, HasUpdates)
            put(optionToken2, NoUpdates)
        }

        assertThat(buildUpdates).isEqualTo(fromPairs)
    }

    @Test
    fun `+ is symmetrical`() {
        val fromPairs1 = ProductOptionUpdateStatuses.from(optionToken1 to HasUpdates, optionToken2 to NoUpdates)
        val fromPairs2 = ProductOptionUpdateStatuses.from(optionToken2 to HasUpdates, optionToken3 to NoUpdates)

        assertThat(fromPairs1 + fromPairs2)
            .isEqualTo(fromPairs2 + fromPairs1)
    }

    @Test
    fun `merge groups together option updates and compresses the result`() {
        val fromPairs1 = ProductOptionUpdateStatuses.from(optionToken1 to HasUpdates, optionToken2 to NoUpdates)
        val fromPairs2 = ProductOptionUpdateStatuses.from(optionToken2 to HasUpdates, optionToken3 to NoUpdates)

        val merged = merge(fromPairs1, fromPairs2)

        assertThat(merged.updatedTokenSet).hasSize(2)

        assertThat(merged.isUpdated(optionToken1)).isTrue()
        // 2 gets overridden by fromPairs2
        assertThat(merged.isUpdated(optionToken2)).isTrue()
        assertThat(merged.isUpdated(optionToken3)).isFalse()
    }
}
