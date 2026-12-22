package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.service.BulkImportDraftOrigin
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.service.ProductOrOptionStatus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.BulkProductImportRunLog.DraftOrigin.REQUESTED
import com.faire.proto.data.BulkProductImportRunLog.DraftOrigin.SYSTEM
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BulkImportDraftOriginTest {
    @Test
    fun `isRequested when every non-deleted row was sheet Draft`() {
        val rows = listOf(
            ProductOrOptionData(status = ProductOrOptionStatus.DRAFT, sheetStatus = ProductOrOptionStatus.DRAFT),
            ProductOrOptionData(status = ProductOrOptionStatus.DELETED, sheetStatus = ProductOrOptionStatus.PUBLISHED),
        )

        assertThat(BulkImportDraftOrigin.isRequested(rows)).isTrue()
        assertThat(BulkImportDraftOrigin.originForCreateDraft(rows)).isEqualTo(REQUESTED)
    }

    @Test
    fun `is not requested when a non-deleted row was not sheet Draft`() {
        val rows = listOf(
            ProductOrOptionData(status = ProductOrOptionStatus.DRAFT, sheetStatus = ProductOrOptionStatus.PUBLISHED),
            ProductOrOptionData(status = ProductOrOptionStatus.DRAFT, sheetStatus = ProductOrOptionStatus.DRAFT),
        )

        assertThat(BulkImportDraftOrigin.isRequested(rows)).isFalse()
        assertThat(BulkImportDraftOrigin.originForCreateDraft(rows)).isEqualTo(SYSTEM)
    }

    @Test
    fun `is not requested when status was mutated to Draft after a Published sheet`() {
        val data = ProductOrOptionData(
            status = ProductOrOptionStatus.PUBLISHED,
            sheetStatus = ProductOrOptionStatus.PUBLISHED,
        )
        data.status = ProductOrOptionStatus.DRAFT

        assertThat(BulkImportDraftOrigin.isRequested(listOf(data))).isFalse()
        assertThat(BulkImportDraftOrigin.originForCreateDraft(listOf(data))).isEqualTo(SYSTEM)
    }

    @Test
    fun `is not requested when every row is deleted`() {
        val rows = listOf(
            ProductOrOptionData(status = ProductOrOptionStatus.DELETED, sheetStatus = ProductOrOptionStatus.DRAFT),
        )

        assertThat(BulkImportDraftOrigin.isRequested(rows)).isFalse()
        assertThat(BulkImportDraftOrigin.originForCreateDraft(rows)).isEqualTo(SYSTEM)
    }
}
