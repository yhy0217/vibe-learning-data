package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PREORDERS)
internal class PreorderSignalSourceTest {
    @Test
    fun `every source except other can contain preorder dates`() {
        val sourcesCarryingPreorderDates = PreorderSignalSource.entries.filter { it.canContainPreorderDates }

        assertThat(sourcesCarryingPreorderDates).containsExactlyInAnyOrderElementsOf(
            PreorderSignalSource.entries - PreorderSignalSource.OTHER,
        )
    }
}
