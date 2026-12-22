package com.faire.catalogs.bulk_products.admin.product_csv.imports

import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductCsvImportHelper
import com.faire.catalogs.bulk_products.entities.DbCatalogsProductCsvImportJob
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.internal_service.FakeInternalAdminServiceApi
import com.faire.proto.admin.AdminComment
import com.faire.proto.data.ProductCsvError
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val CSV_FILE_NAME = "uploadProductCsv-NotRandom.csv"
private const val ACTION_DESCRIPTION = "Bulk Upload Product CSV for Brand"

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class ProductCsvImportHelperAdminCommentComponentTest {
    @MiskTestModule
    private val module = ProductCsvImportHelperTestModule

    @Inject
    private lateinit var helper: ProductCsvImportHelper

    @Inject
    private lateinit var seeder: ProductCsvImportJobStatusSeeder

    @Inject
    private lateinit var internalAdminServiceApi: FakeInternalAdminServiceApi

    @Test
    fun `creates a successful admin comment when every import job completed`() {
        val (brandToken, uploaderUserToken) = seeder.seed(CSV_FILE_NAME, DbCatalogsProductCsvImportJob.State.COMPLETED)
        assertThat(importProductCsvComments(brandToken)).isEmpty()

        helper.completeImportAndPerformSideEffects(CSV_FILE_NAME, brandToken.id, uploaderUserToken.id)

        assertThat(importProductCsvComments(brandToken).map { it.comment })
            .containsExactly("Bulk upload for $CSV_FILE_NAME succeeded with no errors")
        assertThat(importProductCsvComments(brandToken).map { it.actionDescription })
            .containsExactly(ACTION_DESCRIPTION)
    }

    @Test
    fun `creates a successful admin comment with the error count when an import job failed`() {
        val (brandToken, uploaderUserToken) = seeder.seed(
            CSV_FILE_NAME,
            DbCatalogsProductCsvImportJob.State.COMPLETED,
            DbCatalogsProductCsvImportJob.State.FAILED,
        )
        assertThat(importProductCsvComments(brandToken)).isEmpty()

        helper.completeImportAndPerformSideEffects(CSV_FILE_NAME, brandToken.id, uploaderUserToken.id)

        assertThat(importProductCsvComments(brandToken).map { it.comment })
            .containsExactly("Bulk upload for $CSV_FILE_NAME succeeded with 1 errors")
    }

    @Test
    fun `creates a failed to validate admin comment when the csv has formatting errors`() {
        val (brandToken, uploaderUserToken) = seeder.seed(CSV_FILE_NAME)
        assertThat(importProductCsvComments(brandToken)).isEmpty()

        helper.saveErrors(
            CSV_FILE_NAME,
            listOf(
                ProductCsvError(
                    type = ProductCsvError.Type.INVALID_CELL_FORMAT,
                    rowNumber = 2L,
                    columnNumber = 2L,
                    columnHeader = "Active",
                    cellContents = "invalid",
                    description = "column \"Active\" (#2) has invalid value \"invalid\": please use BOOLEAN format",
                ),
            ),
        )
        helper.markJobAsFailedWithFormattingErrors(CSV_FILE_NAME)
        helper.maybeCreateAdminCommentsAndSendEmail(CSV_FILE_NAME, brandToken.id, uploaderUserToken.id)

        assertThat(importProductCsvComments(brandToken).map { it.comment })
            .containsExactly("Bulk upload for $CSV_FILE_NAME failed to validate")
    }

    private fun importProductCsvComments(brandToken: Token<BRAND>): List<AdminComment> {
        return internalAdminServiceApi.getAdminComments(brandToken)
            .filter { it.reason == AdminComment.Reason.IMPORT_PRODUCT_CSV }
    }
}
