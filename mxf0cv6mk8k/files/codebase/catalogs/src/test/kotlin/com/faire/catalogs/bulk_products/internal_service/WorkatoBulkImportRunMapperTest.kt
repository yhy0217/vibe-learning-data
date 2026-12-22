package com.faire.catalogs.bulk_products.internal_service

import com.faire.brand.product_xlsx.internal_service.GetBulkImportRunErrorsResponse.BulkImportRunError.Severity.FILE_ERROR
import com.faire.brand.product_xlsx.internal_service.GetBulkImportRunErrorsResponse.BulkImportRunError.Severity.ROW_ERROR
import com.faire.brand.product_xlsx.internal_service.GetBulkImportRunErrorsResponse.BulkImportRunError.Severity.ROW_WARNING
import com.faire.brand.product_xlsx.internal_service.GetBulkImportRunResponse.Status.COMPLETE
import com.faire.brand.product_xlsx.internal_service.GetBulkImportRunResponse.Status.IN_PROGRESS
import com.faire.catalogs.bulk_products.internal_service.service.WorkatoBulkImportRunMapper
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.BulkProductImportRun
import com.faire.proto.data.BulkProductImportRun.ImportStatus.MAPPING
import com.faire.proto.data.BulkProductImportRun.ImportStatus.PENDING
import com.faire.proto.data.BulkProductImportRun.ImportStatus.SUBMITTED
import com.faire.proto.data.BulkProductImportRunDetails
import com.faire.proto.data.BulkProductImportRunLog.EntityAction.ENTITY_CREATED_DRAFT
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus.ERROR_INVALID_FILE
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus.ERROR_INVALID_ROW
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus.ROW_LISTING_QUALITY_WARNING
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus.ROW_SUCCESS
import com.faire.proto.data.BulkProductImportRunOverview
import com.faire.proto.data.GroupedBulkProductImportRunLog
import com.faire.proto.data.RunLevelBulkProductImportRunLog
import com.faire.proto.languages.Language
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus.ROW_WARNING as LOG_ROW_WARNING

private const val RUN_TOKEN = "bpir_token"
private const val ENGLISH_MISSING_NAME_MESSAGE = "Required fields are missing: Product Name"
private const val ENGLISH_INVALID_FILE_MESSAGE = "Invalid file type: only .xlsx files are accepted"

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class WorkatoBulkImportRunMapperTest {
    @Test
    fun `pending dry run without overview is in progress with no summary`() {
        val response = WorkatoBulkImportRunMapper.toStatusResponse(
            details = details(
                status = PENDING,
                overview = computedOverview(productsWithErrorsCount = 0L),
            ),
            hasPersistedOverview = false,
            importLanguage = Language.FRA,
        )

        with(response) {
            assertThat(runToken).isEqualTo(RUN_TOKEN)
            assertThat(status).isEqualTo(IN_PROGRESS)
            assertThat(summary).isNull()
            assertThat(importLanguage).isEqualTo(Language.FRA)
        }
    }

    @Test
    fun `pending dry run with overview is complete and includes summary`() {
        val response = WorkatoBulkImportRunMapper.toStatusResponse(
            details = details(
                status = PENDING,
                overview = computedOverview(
                    fileIsInvalid = false,
                    productsWithErrorsCount = 2L,
                    productsWithWarningsCount = 1L,
                    productsWithQualityIssuesCount = 2L,
                    productsCreatedCount = 0L,
                    productsUpdatedCount = 0L,
                    productsUnchangedCount = 4L,
                    productsDeletedCount = 1L,
                ),
            ),
            hasPersistedOverview = true,
            importLanguage = Language.ENG,
        )

        assertThat(response.status).isEqualTo(COMPLETE)
        with(response.summary!!) {
            assertThat(fileIsInvalid).isFalse()
            assertThat(rowsWithErrorsCount).isEqualTo(2L)
            assertThat(rowsWithWarningsCount).isEqualTo(3L)
            assertThat(productsCreatedCount).isEqualTo(0L)
            assertThat(productsUpdatedCount).isEqualTo(0L)
            assertThat(productsUnchangedCount).isEqualTo(4L)
            assertThat(productsDeletedCount).isEqualTo(1L)
        }
    }

    @Test
    fun `null unchanged and deleted counts map to absent summary fields`() {
        val response = WorkatoBulkImportRunMapper.toStatusResponse(
            details = details(
                status = PENDING,
                overview = computedOverview(),
            ),
            hasPersistedOverview = true,
            importLanguage = Language.ENG,
        )

        with(response.summary!!) {
            assertThat(productsUnchangedCount).isNull()
            assertThat(productsDeletedCount).isNull()
        }
    }

    @Test
    fun `committed run stays in progress until overview exists`() {
        val response = WorkatoBulkImportRunMapper.toStatusResponse(
            details = details(
                status = BulkProductImportRun.ImportStatus.COMPLETE,
                overview = computedOverview(productsWithErrorsCount = 0L),
            ),
            hasPersistedOverview = false,
            importLanguage = Language.ENG,
        )

        with(response) {
            assertThat(status).isEqualTo(IN_PROGRESS)
            assertThat(summary).isNull()
        }
    }

    @Test
    fun `committed run with overview counts draft creations as created products`() {
        val response = WorkatoBulkImportRunMapper.toStatusResponse(
            details = details(
                status = BulkProductImportRun.ImportStatus.COMPLETE,
                overview = computedOverview(productsCreatedCount = 2L, productsDraftCreatedCount = 3L),
            ),
            hasPersistedOverview = true,
            importLanguage = Language.ENG,
        )

        assertThat(response.status).isEqualTo(COMPLETE)
        assertThat(response.summary!!.productsCreatedCount).isEqualTo(5L)
    }

    @Test
    fun `pass is complete only once a pending or complete run has an overview`() {
        assertThat(WorkatoBulkImportRunMapper.isPassComplete(PENDING, hasPersistedOverview = true)).isTrue()
        assertThat(WorkatoBulkImportRunMapper.isPassComplete(BulkProductImportRun.ImportStatus.COMPLETE, hasPersistedOverview = true)).isTrue()
        assertThat(WorkatoBulkImportRunMapper.isPassComplete(BulkProductImportRun.ImportStatus.COMPLETE, hasPersistedOverview = false)).isFalse()
        assertThat(WorkatoBulkImportRunMapper.isPassComplete(SUBMITTED, hasPersistedOverview = true)).isFalse()
    }

    @Test
    fun `in progress submitted and mapping statuses map to in progress`() {
        for (status in listOf(BulkProductImportRun.ImportStatus.IN_PROGRESS, SUBMITTED, MAPPING)) {
            val response = WorkatoBulkImportRunMapper.toStatusResponse(
                details = details(status = status),
                hasPersistedOverview = false,
                importLanguage = Language.ENG,
            )
            assertThat(response.status).isEqualTo(IN_PROGRESS)
        }
    }

    @Test
    fun `clean pass returns an empty error list`() {
        val response = WorkatoBulkImportRunMapper.toErrorsResponse(
            runLevelLogs = listOf(),
            groupedLogs = listOf(
                GroupedBulkProductImportRunLog(
                    rowNumberStart = 4,
                    rowNumberEnd = 5,
                    productName = "Baby Yoda Robe",
                    status = ROW_SUCCESS,
                    action = ENTITY_CREATED_DRAFT,
                ),
            ),
        )

        assertThat(response.errors).isEmpty()
    }

    @Test
    fun `row errors use english message and collapsed ranges`() {
        val response = WorkatoBulkImportRunMapper.toErrorsResponse(
            runLevelLogs = listOf(),
            groupedLogs = listOf(
                GroupedBulkProductImportRunLog(
                    rowNumberStart = 4,
                    rowNumberEnd = 6,
                    productName = "Nice Blanket",
                    status = ERROR_INVALID_ROW,
                    statusMessage = "Champs obligatoires manquants: Product Name",
                    englishStatusMessage = ENGLISH_MISSING_NAME_MESSAGE,
                ),
            ),
        )

        assertThat(response.errors).hasSize(1)
        with(response.errors.single()) {
            assertThat(rowNumberStart).isEqualTo(4)
            assertThat(rowNumberEnd).isEqualTo(6)
            assertThat(productName).isEqualTo("Nice Blanket")
            assertThat(severity).isEqualTo(ROW_ERROR)
            assertThat(message).isEqualTo(ENGLISH_MISSING_NAME_MESSAGE)
        }
    }

    @Test
    fun `file-level failure maps to file error from run-level logs`() {
        val response = WorkatoBulkImportRunMapper.toErrorsResponse(
            runLevelLogs = listOf(
                RunLevelBulkProductImportRunLog(
                    runToken = RUN_TOKEN,
                    status = ERROR_INVALID_FILE,
                    statusMessage = "Type de fichier invalide",
                    englishStatusMessage = ENGLISH_INVALID_FILE_MESSAGE,
                ),
            ),
            groupedLogs = listOf(),
        )

        assertThat(response.errors).hasSize(1)
        with(response.errors.single()) {
            assertThat(rowNumberStart).isNull()
            assertThat(rowNumberEnd).isNull()
            assertThat(severity).isEqualTo(FILE_ERROR)
            assertThat(message).isEqualTo(ENGLISH_INVALID_FILE_MESSAGE)
        }
    }

    @Test
    fun `warnings map to row warning including listing quality warnings`() {
        val response = WorkatoBulkImportRunMapper.toErrorsResponse(
            runLevelLogs = listOf(),
            groupedLogs = listOf(
                GroupedBulkProductImportRunLog(
                    rowNumberStart = 4,
                    rowNumberEnd = 4,
                    productName = "Warned Product",
                    status = LOG_ROW_WARNING,
                    englishStatusMessage = "Retail price is missing",
                ),
                GroupedBulkProductImportRunLog(
                    rowNumberStart = 5,
                    rowNumberEnd = 5,
                    productName = "Quality Product",
                    status = ROW_LISTING_QUALITY_WARNING,
                    englishStatusMessage = "Add a description",
                ),
            ),
        )

        assertThat(response.errors).hasSize(2)
        assertThat(response.errors.map { it.severity }).containsExactly(ROW_WARNING, ROW_WARNING)
        assertThat(response.errors.map { it.message }).containsExactly("Retail price is missing", "Add a description")
    }

    @Test
    fun `warnings without english message fall back to localized status message`() {
        val response = WorkatoBulkImportRunMapper.toErrorsResponse(
            runLevelLogs = listOf(),
            groupedLogs = listOf(
                GroupedBulkProductImportRunLog(
                    rowNumberStart = 4,
                    rowNumberEnd = 4,
                    productName = "Warned Product",
                    status = LOG_ROW_WARNING,
                    statusMessage = "Le prix de vente est manquant",
                ),
                GroupedBulkProductImportRunLog(
                    rowNumberStart = 5,
                    rowNumberEnd = 5,
                    productName = "Quality Product",
                    status = ROW_LISTING_QUALITY_WARNING,
                    statusMessage = "Ajoutez une description",
                ),
            ),
        )

        assertThat(response.errors).hasSize(2)
        assertThat(response.errors.map { it.severity }).containsExactly(ROW_WARNING, ROW_WARNING)
        assertThat(response.errors.map { it.message }).containsExactly(
            "Le prix de vente est manquant",
            "Ajoutez une description",
        )
    }

    private fun details(
        status: BulkProductImportRun.ImportStatus,
        overview: BulkProductImportRunOverview? = null,
    ): BulkProductImportRunDetails {
        return BulkProductImportRunDetails(
            run = BulkProductImportRun(
                token = RUN_TOKEN,
                status = status,
            ),
            runOverview = overview,
        )
    }

    private fun computedOverview(
        fileIsInvalid: Boolean = false,
        productsWithErrorsCount: Long = 0L,
        productsWithWarningsCount: Long = 0L,
        productsWithQualityIssuesCount: Long = 0L,
        productsCreatedCount: Long = 0L,
        productsDraftCreatedCount: Long = 0L,
        productsUpdatedCount: Long = 0L,
        productsUnchangedCount: Long? = null,
        productsDeletedCount: Long? = null,
    ): BulkProductImportRunOverview {
        return BulkProductImportRunOverview(
            fileIsInvalid = fileIsInvalid,
            productsWithErrorsCount = productsWithErrorsCount,
            productsWithWarningsCount = productsWithWarningsCount,
            productsWithQualityIssuesCount = productsWithQualityIssuesCount,
            productsCreatedCount = productsCreatedCount,
            productsDraftCreatedCount = productsDraftCreatedCount,
            productsUpdatedCount = productsUpdatedCount,
            productsUnchangedCount = productsUnchangedCount,
            productsDeletedCount = productsDeletedCount,
        )
    }
}
