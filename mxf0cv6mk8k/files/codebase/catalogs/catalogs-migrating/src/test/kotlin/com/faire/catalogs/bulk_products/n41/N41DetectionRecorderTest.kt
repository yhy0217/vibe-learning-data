package com.faire.catalogs.bulk_products.n41

import com.faire.catalogs.bulk_products.metrics.N41DetectionMetric
import com.faire.catalogs.bulk_products.metrics.N41DetectionMetric.Result.HIT
import com.faire.catalogs.bulk_products.metrics.N41DetectionMetric.Result.NO_MATCH
import com.faire.catalogs.bulk_products.metrics.N41DetectionMetric.Result.VALIDATION_FAILED
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.DOCUMENT
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestAppender
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.RecordedMetrics
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.mapper.common.MapperError
import com.faire.mapper.input.MapperInputResult
import com.faire.xlsx.cells.CellType
import com.faire.xlsx.cells.UnvalidatedCell
import com.faire.xlsx.rows.UnvalidatedRow
import com.faire.xlsx.sheets.UnvalidatedSheet
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

private const val LOG_MESSAGE = "N41 detection result"
private const val RECORDING_FAILED_LOG_MESSAGE = "N41 detection recording failed"
private const val MAX_LOGGED_VALUE_LENGTH = 500

private val BRAND_TOKEN = Token.generate<BRAND>()
private val DOCUMENT_TOKEN = Token.generate<DOCUMENT>()

@ExtendWith(TestMetricsExtension::class)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class N41DetectionRecorderTest {
    @BeforeEach
    fun setUp() {
        RecordedMetrics.clear()
        TestInfoAppender.reset()
        TestWarningAppender.reset()
        Logger.addExternalLoggerFactory(TestInfoAppender.getFactory(), TestWarningAppender.getFactory())
    }

    @Test
    fun `counts each attempt by result`() {
        val input = parsed(row(1, "Style", "Color", "Size Cat."))

        N41DetectionRecorder.record(BRAND_TOKEN, DOCUMENT_TOKEN, input, HIT)
        N41DetectionRecorder.record(BRAND_TOKEN, DOCUMENT_TOKEN, input, NO_MATCH, MapperError.validationError("no header"))
        N41DetectionRecorder.record(BRAND_TOKEN, DOCUMENT_TOKEN, input, NO_MATCH, MapperError.validationError("no header"))
        N41DetectionRecorder.record(BRAND_TOKEN, DOCUMENT_TOKEN, input, VALIDATION_FAILED, MapperError.validationError("row 3"))

        detectionMetric(HIT).hasCountOf(1)
        detectionMetric(NO_MATCH).hasCountOf(2)
        detectionMetric(VALIDATION_FAILED).hasCountOf(1)
    }

    @Test
    fun `logs a hit with the tokens and the first non-empty row's cell count and N41 column names`() {
        val input = parsed(row(1, "", " "), row(2, "Style", "Color", "Size Cat."), row(3, "ZZ1001", "Navy", "S-L"))

        N41DetectionRecorder.record(BRAND_TOKEN, DOCUMENT_TOKEN, input, HIT)

        assertThat(singleDetectionLog().metadata)
            .containsEntry(LogMetadataKeys.BRAND_TOKEN, BRAND_TOKEN.id)
            .containsAllEntriesOf(
                CustomLogDetails.metadata(
                    "document-token" to DOCUMENT_TOKEN.id,
                    "result" to "HIT",
                    "header-cell-count" to 3,
                    "header-cells" to "Style, Color, Size Cat.",
                ),
            )
            .doesNotContainKey(CustomLogDetails.key("brand-token"))
            .doesNotContainKey(CustomLogDetails.key("error-stage"))
    }

    @Test
    fun `logs only the N41 column names of a header row that also has free text`() {
        val input = parsed(row(1, "Style #", "Acme Spring notes", "colour", "Size Cat."))

        N41DetectionRecorder.record(BRAND_TOKEN, DOCUMENT_TOKEN, input, NO_MATCH, MapperError.validationError("no header"))

        val metadata = singleDetectionLog().metadata
        assertThat(metadata)
            .containsEntry(CustomLogDetails.key("header-cell-count"), 4)
            .containsEntry(CustomLogDetails.key("header-cells"), "Style #, colour, Size Cat.")
        assertThat(metadata.values.map { it.toString() }).noneMatch { it.contains("Acme") }
    }

    @Test
    fun `logs no free text from a title row above the header`() {
        val input = parsed(row(1, "Acme Apparel Spring 2027 Line Sheet"), row(2, "Style", "Color", "Size Cat."))

        N41DetectionRecorder.record(BRAND_TOKEN, DOCUMENT_TOKEN, input, NO_MATCH, MapperError.validationError("no header"))

        val metadata = singleDetectionLog().metadata
        assertThat(metadata)
            .containsEntry(CustomLogDetails.key("header-cell-count"), 1)
            .doesNotContainKey(CustomLogDetails.key("header-cells"))
        assertThat(metadata.values.map { it.toString() }).noneMatch { it.contains("Acme") }
    }

    @Test
    fun `logs no free text from a sheet with only data rows`() {
        val input = parsed(row(1, "ZZ1001", "Navy", "Cotton Crew Tee", "12.50"), row(2, "ZZ1002", "Red", "Wool Scarf", "8.00"))

        N41DetectionRecorder.record(BRAND_TOKEN, DOCUMENT_TOKEN, input, NO_MATCH, MapperError.validationError("no header"))

        val metadata = singleDetectionLog().metadata
        assertThat(metadata)
            .containsEntry(CustomLogDetails.key("header-cell-count"), 4)
            .doesNotContainKey(CustomLogDetails.key("header-cells"))
        assertThat(metadata.values.map { it.toString() })
            .noneMatch { value -> listOf("ZZ1001", "Navy", "Cotton Crew Tee", "12.50").any { value.contains(it) } }
    }

    @Test
    fun `logs only the stage of the error that rejected the file, never its message`() {
        val input = parsed(row(1, "Style", "Color"))

        N41DetectionRecorder.record(
            BRAND_TOKEN,
            DOCUMENT_TOKEN,
            input,
            VALIDATION_FAILED,
            MapperError.validationError("Failed to validate the input data: Acme Apparel SKU ZZ1001 is invalid"),
        )

        val metadata = singleDetectionLog().metadata
        assertThat(metadata)
            .containsEntry(CustomLogDetails.key("result"), "VALIDATION_FAILED")
            .containsEntry(CustomLogDetails.key("error-stage"), "VALIDATION")
            .doesNotContainKey(CustomLogDetails.key("reason"))
        assertThat(metadata.values.map { it.toString() })
            .noneMatch { value -> listOf("Acme", "ZZ1001", "Failed to validate").any { value.contains(it) } }
    }

    @Test
    fun `logs the parse error's stage and no header when the file did not parse`() {
        val input = MapperInputResult.error("Failed to parse the input data: Acme Apparel")

        N41DetectionRecorder.record(
            BRAND_TOKEN,
            DOCUMENT_TOKEN,
            input,
            NO_MATCH,
            MapperError.validationError("Failed to parse the input data: Acme Apparel"),
        )

        val metadata = singleDetectionLog().metadata
        assertThat(metadata)
            .containsEntry(CustomLogDetails.key("error-stage"), "PARSING")
            .doesNotContainKey(CustomLogDetails.key("header-cell-count"))
            .doesNotContainKey(CustomLogDetails.key("header-cells"))
        assertThat(metadata.values.map { it.toString() }).noneMatch { it.contains("Acme") }
    }

    @Test
    fun `cuts the header cells to 500 characters`() {
        val input = parsed(row(1, *Array(100) { "Description" }))

        N41DetectionRecorder.record(BRAND_TOKEN, DOCUMENT_TOKEN, input, NO_MATCH, MapperError.validationError("no header"))

        assertThat(singleDetectionLog().metadata[CustomLogDetails.key("header-cells")])
            .isEqualTo(List(100) { "Description" }.joinToString(", ").take(MAX_LOGGED_VALUE_LENGTH))
    }

    @Test
    fun `trims whitespace and control characters around the header cells`() {
        val input = parsed(row(1, "\tStyle\n", "Color"))

        N41DetectionRecorder.record(BRAND_TOKEN, DOCUMENT_TOKEN, input, NO_MATCH, MapperError.validationError("no header"))

        assertThat(singleDetectionLog().metadata).containsEntry(CustomLogDetails.key("header-cells"), "Style, Color")
    }

    @Test
    fun `a failure while summarizing the file still counts the attempt, logs a warning and is not thrown`() {
        val input = parsed(UnvalidatedRow(rowNumber = 1, cells = UnreadableCells))

        assertThatCode { N41DetectionRecorder.record(BRAND_TOKEN, DOCUMENT_TOKEN, input, HIT) }.doesNotThrowAnyException()

        detectionMetric(HIT).hasCountOf(1)

        with(TestWarningAppender.takeEntries().single { it.message == RECORDING_FAILED_LOG_MESSAGE }) {
            assertThat(throwable).hasMessage("cell is unreadable")
            assertThat(metadata)
                .containsEntry(LogMetadataKeys.BRAND_TOKEN, BRAND_TOKEN.id)
                .containsEntry(CustomLogDetails.key("document-token"), DOCUMENT_TOKEN.id)
        }
        assertThat(TestInfoAppender.takeEntries()).noneMatch { it.message == LOG_MESSAGE }
    }

    private fun detectionMetric(result: N41DetectionMetric.Result): MetricAssert.CounterAssert<N41DetectionMetric, Long> {
        return assertThatMetric(N41DetectionMetric).withLabels(N41DetectionMetric.Labels.RESULT withValue result)
    }

    private fun singleDetectionLog(): TestAppender.LogData {
        return TestInfoAppender.takeEntries().single { it.message == LOG_MESSAGE }
    }

    private fun parsed(vararg rows: UnvalidatedRow): MapperInputResult {
        return MapperInputResult.success(listOf(UnvalidatedSheet(name = "Sheet1", rows = rows.toList())))
    }

    private fun row(rowNumber: Int, vararg values: String): UnvalidatedRow {
        return UnvalidatedRow(
            rowNumber = rowNumber,
            cells = values.mapIndexed { index, value ->
                UnvalidatedCell(columnIndex = index, type = CellType.String, value = value)
            },
        )
    }
}

private object UnreadableCells : AbstractList<UnvalidatedCell>() {
    override val size: Int = 1

    override fun get(index: Int): UnvalidatedCell = error("cell is unreadable")
}
