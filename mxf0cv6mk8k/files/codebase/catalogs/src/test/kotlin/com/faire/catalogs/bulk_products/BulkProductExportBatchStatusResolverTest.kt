package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.file_stores.service.BrandExportedCatalogFileStore.Companion.CATALOG_EXPIRATION_DAYS
import com.faire.catalogs.bulk_products.service.BulkProductExportBatchStatus
import com.faire.catalogs.bulk_products.service.BulkProductExportBatchStatusResolver
import com.faire.catalogs.bulk_products.service.BulkProductExportChunkStatus
import com.faire.catalogs.bulk_products.service.BulkProductExportItemState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

private const val ERROR_MESSAGE = "Job retry limit exceeded"
private val FIRST_COMPLETED_AT = DateTime(2026, 5, 19, 12, 0)
private val LAST_COMPLETED_AT = FIRST_COMPLETED_AT.plusHours(1)

@TagProductArea(ProductArea.BULK_PRODUCT_EXPORT)
internal class BulkProductExportBatchStatusResolverTest {
    private val pending = BulkProductExportItemState(completedAt = null, errorMessage = null)
    private val firstSucceeded = BulkProductExportItemState(completedAt = FIRST_COMPLETED_AT, errorMessage = null)
    private val lastSucceeded = BulkProductExportItemState(completedAt = LAST_COMPLETED_AT, errorMessage = null)
    private val failed = BulkProductExportItemState(completedAt = LAST_COMPLETED_AT, errorMessage = ERROR_MESSAGE)
    private val expiresAt = FIRST_COMPLETED_AT.plusDays(CATALOG_EXPIRATION_DAYS)

    @Test
    fun `chunk is pending when its item has not completed`() {
        assertThat(BulkProductExportBatchStatusResolver.resolveChunkStatus(pending)).isEqualTo(BulkProductExportChunkStatus.PENDING)
    }

    @Test
    fun `chunk is pending when it has no item`() {
        assertThat(BulkProductExportBatchStatusResolver.resolveChunkStatus(null)).isEqualTo(BulkProductExportChunkStatus.PENDING)
    }

    @Test
    fun `chunk succeeded when its item completed without an error`() {
        assertThat(BulkProductExportBatchStatusResolver.resolveChunkStatus(firstSucceeded)).isEqualTo(BulkProductExportChunkStatus.SUCCEEDED)
    }

    @Test
    fun `chunk failed when its item has an error`() {
        assertThat(BulkProductExportBatchStatusResolver.resolveChunkStatus(failed)).isEqualTo(BulkProductExportChunkStatus.FAILED)
    }

    @Test
    fun `batch is in progress while any item is pending`() {
        val items = listOf(firstSucceeded, pending)

        assertThat(BulkProductExportBatchStatusResolver.resolveBatchStatus(items, FIRST_COMPLETED_AT)).isEqualTo(BulkProductExportBatchStatus.IN_PROGRESS)
        assertThat(BulkProductExportBatchStatusResolver.resolveCompletedAt(items)).isNull()
        assertThat(BulkProductExportBatchStatusResolver.resolveExpiresAt(items)).isNull()
    }

    @Test
    fun `batch failed when any item failed, even while others are pending`() {
        val items = listOf(firstSucceeded, failed, pending)

        assertThat(BulkProductExportBatchStatusResolver.resolveBatchStatus(items, FIRST_COMPLETED_AT)).isEqualTo(BulkProductExportBatchStatus.FAILED)
        assertThat(BulkProductExportBatchStatusResolver.resolveExpiresAt(items)).isNull()
    }

    @Test
    fun `failed batch reports the latest completion but no expiry once every item completed`() {
        val items = listOf(firstSucceeded, failed)

        assertThat(BulkProductExportBatchStatusResolver.resolveCompletedAt(items)).isEqualTo(LAST_COMPLETED_AT)
        assertThat(BulkProductExportBatchStatusResolver.resolveExpiresAt(items)).isNull()
    }

    @Test
    fun `batch is completed before it expires`() {
        val items = listOf(lastSucceeded, firstSucceeded)

        assertThat(BulkProductExportBatchStatusResolver.resolveBatchStatus(items, LAST_COMPLETED_AT)).isEqualTo(BulkProductExportBatchStatus.COMPLETED)
        assertThat(BulkProductExportBatchStatusResolver.resolveCompletedAt(items)).isEqualTo(LAST_COMPLETED_AT)
        assertThat(BulkProductExportBatchStatusResolver.resolveExpiresAt(items)).isEqualTo(expiresAt)
    }

    @Test
    fun `batch is still completed when now is exactly the expiry time`() {
        val items = listOf(firstSucceeded, lastSucceeded)

        assertThat(BulkProductExportBatchStatusResolver.resolveBatchStatus(items, expiresAt)).isEqualTo(BulkProductExportBatchStatus.COMPLETED)
    }

    @Test
    fun `batch is expired once now is past the expiry time`() {
        val items = listOf(firstSucceeded, lastSucceeded)

        assertThat(BulkProductExportBatchStatusResolver.resolveBatchStatus(items, expiresAt.plusMillis(1))).isEqualTo(BulkProductExportBatchStatus.EXPIRED)
    }

    @Test
    fun `batch without items has no completion or expiry`() {
        assertThat(BulkProductExportBatchStatusResolver.resolveCompletedAt(listOf())).isNull()
        assertThat(BulkProductExportBatchStatusResolver.resolveExpiresAt(listOf())).isNull()
    }
}
