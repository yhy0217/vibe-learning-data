package com.faire.catalogs.products.tax.classification

import com.faire.catalogs.products.tax.classification.service.AmtccFileNaming
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Instant

@TagProductArea(ProductArea.TAXES)
internal class AmtccFileNamingTest {

    @Test
    fun `productOptionsFileName produces correct CSV name`() {
        val batchId = "batch-123"
        val timestamp = Instant.ofEpochSecond(1_700_000_000L)
        val name = AmtccFileNaming.productOptionsFileName(batchId, timestamp)
        assertThat(name).isEqualTo("faire_products_batch_batch-123_1700000000.csv")
    }

    @Test
    fun `productOptionsFileName always ends with csv extension`() {
        val name = AmtccFileNaming.productOptionsFileName("id", Instant.EPOCH)
        assertThat(name).endsWith(".csv")
        assertThat(name).startsWith("faire_products_batch_id_0")
    }
}
