package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.service.EntityLevelBulkProductImportRunLogGrouper
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.BulkProductImportRunLog
import com.faire.proto.data.BulkProductImportRunLog.EntityAction.ENTITY_CREATED_DRAFT
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus.ROW_SUCCESS
import com.faire.proto.data.EntityLevelBulkProductImportRunLog
import com.faire.proto.data.GroupedBulkProductImportRunLog
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val GROUPED_PRODUCT_NAME = "Cool Blanket"
private const val GROUPED_PRODUCT_TOKEN = "p_phmm6ws5rz"

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class EntityLevelBulkProductImportRunLogGrouperDraftOriginTest {
    @Test
    fun `create-draft logs with different origins are in separate groups`() {
        val entityLogs = listOf(
            EntityLevelBulkProductImportRunLog(
                rowNumber = 4,
                productName = GROUPED_PRODUCT_NAME,
                productToken = GROUPED_PRODUCT_TOKEN,
                status = ROW_SUCCESS,
                action = ENTITY_CREATED_DRAFT,
                draftOrigin = BulkProductImportRunLog.DraftOrigin.REQUESTED,
            ),
            EntityLevelBulkProductImportRunLog(
                rowNumber = 5,
                productName = GROUPED_PRODUCT_NAME,
                productToken = GROUPED_PRODUCT_TOKEN,
                status = ROW_SUCCESS,
                action = ENTITY_CREATED_DRAFT,
                draftOrigin = BulkProductImportRunLog.DraftOrigin.SYSTEM,
            ),
        )

        val groupedLogs = EntityLevelBulkProductImportRunLogGrouper.getGroupedBulkProductImportRunLogs(
            sequenceOf(entityLogs).iterator(),
        )

        assertThat(groupedLogs).containsExactly(
            GroupedBulkProductImportRunLog(
                rowNumberStart = 4,
                rowNumberEnd = 4,
                productName = GROUPED_PRODUCT_NAME,
                productToken = GROUPED_PRODUCT_TOKEN,
                status = ROW_SUCCESS,
                action = ENTITY_CREATED_DRAFT,
                draftOrigin = BulkProductImportRunLog.DraftOrigin.REQUESTED,
            ),
            GroupedBulkProductImportRunLog(
                rowNumberStart = 5,
                rowNumberEnd = 5,
                productName = GROUPED_PRODUCT_NAME,
                productToken = GROUPED_PRODUCT_TOKEN,
                status = ROW_SUCCESS,
                action = ENTITY_CREATED_DRAFT,
                draftOrigin = BulkProductImportRunLog.DraftOrigin.SYSTEM,
            ),
        )
    }

    @Test
    fun `create-draft logs copy origin onto the grouped log`() {
        val entityLogs = listOf(
            EntityLevelBulkProductImportRunLog(
                rowNumber = 4,
                productName = GROUPED_PRODUCT_NAME,
                productToken = GROUPED_PRODUCT_TOKEN,
                status = ROW_SUCCESS,
                action = ENTITY_CREATED_DRAFT,
                draftOrigin = BulkProductImportRunLog.DraftOrigin.REQUESTED,
            ),
            EntityLevelBulkProductImportRunLog(
                rowNumber = 5,
                productName = GROUPED_PRODUCT_NAME,
                productToken = GROUPED_PRODUCT_TOKEN,
                status = ROW_SUCCESS,
                action = ENTITY_CREATED_DRAFT,
                draftOrigin = BulkProductImportRunLog.DraftOrigin.REQUESTED,
            ),
        )

        val groupedLogs = EntityLevelBulkProductImportRunLogGrouper.getGroupedBulkProductImportRunLogs(
            sequenceOf(entityLogs).iterator(),
        )

        assertThat(groupedLogs).containsExactly(
            GroupedBulkProductImportRunLog(
                rowNumberStart = 4,
                rowNumberEnd = 5,
                productName = GROUPED_PRODUCT_NAME,
                productToken = GROUPED_PRODUCT_TOKEN,
                status = ROW_SUCCESS,
                action = ENTITY_CREATED_DRAFT,
                draftOrigin = BulkProductImportRunLog.DraftOrigin.REQUESTED,
            ),
        )
    }
}
