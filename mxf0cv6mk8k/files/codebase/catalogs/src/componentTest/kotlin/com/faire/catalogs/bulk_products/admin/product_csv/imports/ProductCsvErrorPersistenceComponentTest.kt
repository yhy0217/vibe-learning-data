package com.faire.catalogs.bulk_products.admin.product_csv.imports

import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.Errors
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductCsvImportHelper
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductCsvImportJobStatusWireConverter
import com.faire.catalogs.bulk_products.queries.CatalogsProductCsvQueries
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.csv.columns.Column
import com.faire.persistence.Transactor
import com.faire.proto.data.ProductCsvError
import com.faire.proto.data.ProductCsvImportJobStatus
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val CSV_FILE_NAME = "uploadProductCsv-NotRandom.csv"
private const val MAX_COLUMN_HEADER_LENGTH = 100
private const val MAX_DESCRIPTION_LENGTH = 255

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class ProductCsvErrorPersistenceComponentTest {
    @MiskTestModule
    private val module = ProductCsvImportHelperTestModule

    @Inject
    private lateinit var helper: ProductCsvImportHelper

    @Inject
    private lateinit var seeder: ProductCsvImportJobStatusSeeder

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `truncates an over-long column header and description when saving an error`() {
        seeder.seed(CSV_FILE_NAME)
        val longHeader = "1--------0".repeat(30)

        helper.saveErrors(CSV_FILE_NAME, listOf(Errors.unmappedColumnError(Column(name = longHeader, index = 5))))

        val error = savedErrors().single()
        assertThat(error.cellContents).isEqualTo(longHeader)
        assertThat(error.columnNumber).isEqualTo(6)
        assertThat(error.columnHeader).hasSize(MAX_COLUMN_HEADER_LENGTH)
        assertThat(error.columnHeader).isEqualTo(longHeader.take(MAX_COLUMN_HEADER_LENGTH - 3) + "...")
        val fullDescription = "Skipping unknown column \"$longHeader\" (#6)"
        assertThat(error.description)
            .isEqualTo(fullDescription.take(MAX_DESCRIPTION_LENGTH - 3) + "...")
    }

    @Test
    fun `saves a short error unchanged`() {
        seeder.seed(CSV_FILE_NAME)

        helper.saveErrors(CSV_FILE_NAME, listOf(Errors.unmappedColumnError(Column(name = "Category", index = 7))))

        val error = savedErrors().single()
        assertThat(error.columnHeader).isEqualTo("Category")
        assertThat(error.description).isEqualTo("Skipping unknown column \"Category\" (#8)")
    }

    @Test
    fun `records a fatal exception against the import`() {
        seeder.seed(CSV_FILE_NAME)

        helper.saveFatalError(CSV_FILE_NAME, IllegalStateException("simulated failure"))
        helper.markJobAsFailedWithFatalError(CSV_FILE_NAME)

        val error = savedErrors().single()
        assertThat(error.type).isEqualTo(ProductCsvError.Type.FATAL_EXCEPTION)
        assertThat(error.description)
            .matches("java\\.lang\\.IllegalStateException thrown with message simulated failure\\. Op: .*")
        assertThat(savedStatus().resultType).isEqualTo(ProductCsvImportJobStatus.ResultType.FAILED)
    }

    private fun savedErrors(): List<ProductCsvError> = savedStatus().errors

    private fun savedStatus(): ProductCsvImportJobStatus = transactor.callPrimaryReadOnly { session ->
        ProductCsvImportJobStatusWireConverter.toWire(
            session,
            CatalogsProductCsvQueries.findJobStatusByFileName(session, CSV_FILE_NAME)!!,
        )
    }
}
