package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.validators.service.PrepackRestockDateCheck
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock.Companion.FAIRE_EPOCH
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class PrepackRestockDateCheckTest {
    @Test
    fun `rejects when row is a prepack and restock date is set`() {
        assertThat(PrepackRestockDateCheck.isRejected(isPrePack = true, restockDate = FAIRE_EPOCH)).isTrue()
    }

    @Test
    fun `accepts when row is a prepack but restock date is null`() {
        assertThat(PrepackRestockDateCheck.isRejected(isPrePack = true, restockDate = null)).isFalse()
    }

    @Test
    fun `accepts non-prepack rows with restock date set`() {
        assertThat(PrepackRestockDateCheck.isRejected(isPrePack = false, restockDate = FAIRE_EPOCH)).isFalse()
    }

    @Test
    fun `accepts non-prepack rows without restock date`() {
        assertThat(PrepackRestockDateCheck.isRejected(isPrePack = false, restockDate = null)).isFalse()
    }
}
