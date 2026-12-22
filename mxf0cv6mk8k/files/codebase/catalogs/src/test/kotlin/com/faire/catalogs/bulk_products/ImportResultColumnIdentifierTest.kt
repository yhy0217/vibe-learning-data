package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.service.ImportResultColumnIdentifier
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class ImportResultColumnIdentifierTest {
    @Test
    fun `every import result column identifier is reserved`() {
        assertThat(ImportResultColumnIdentifier.entries).allMatch { ImportResultColumnIdentifier.isReserved(it.value) }
    }

    @Test
    fun `no product column identifier is reserved`() {
        assertThat(ProductColumnIdentifier.entries).noneMatch { ImportResultColumnIdentifier.isReserved(it.value) }
    }
}
