package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRunLog.Companion.MAX_ERROR_COLUMN_IDENTIFIER_LENGTH
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class ProductColumnIdentifierTest {
    @Test
    fun `every product column identifier name fits in the run log error column`() {
        assertThat(ProductColumnIdentifier.entries)
            .allMatch { it.name.length <= MAX_ERROR_COLUMN_IDENTIFIER_LENGTH }
    }
}
