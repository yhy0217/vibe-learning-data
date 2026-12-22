package com.faire.catalogs.persistence

import com.faire.catalogs.inventory.api.ProductOptionInventoryStatus
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.INVENTORY)
internal class ProductOptionInventoryStatusTest {
    @Test
    fun `inventory status enum names match database CHECK constraint values`() {
        assertThat(ProductOptionInventoryStatus.entries.mapToSet { it.name })
            .containsExactlyInAnyOrder("IN_STOCK", "LOW_STOCK", "OUT_OF_STOCK")
    }
}
