package com.faire.catalogs.bulk_products.mapper

import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.ENABLED_LINESHEET_INGESTION_USER_TEMPLATES
import com.faire.catalogs.bulk_products.ProductColumnIdentifier
import com.faire.catalogs.bulk_products.mapper.service.LinesheetMapperService
import com.faire.catalogs.bulk_products.metrics.LinesheetMapperFailureMetric
import com.faire.catalogs.bulk_products.metrics.LinesheetMapperFailureMetric.Reason
import com.faire.catalogs.bulk_products.metrics.N41DetectionMetric
import com.faire.catalogs.bulk_products.metrics.N41DetectionMetric.Result.HIT
import com.faire.catalogs.bulk_products.metrics.N41DetectionMetric.Result.NO_MATCH
import com.faire.catalogs.bulk_products.n41.N41SampleRows
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113
import com.faire.common.ResourceReader
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.DOCUMENT
import com.faire.common.toToken
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.documents.FakeInternalDocumentServiceApi
import com.faire.localization.LocaleKey
import com.faire.proto.data.BulkProductImportRun.LinesheetConfigType
import com.faire.proto.data.BulkUploadDocumentClassification.N41_TEMPLATE
import com.faire.proto.data.BulkUploadDocumentClassification.SHOPIFY_TEMPLATE
import com.faire.proto.settings.SettingConfiguration
import com.faire.proto.settings.SettingSegment
import com.faire.settings.SettingsFrameworkMethods
import com.faire.settings.SettingsMutator
import com.faire.test.FaireTestRule
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
import com.faire.test_scenario.MapperTestScenario
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.unmockkObject
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.io.InputStream

private const val BRAND_NAME = "brand-name"
private const val DOCUMENT_FILE_NAME = "my-document"

private const val N41_DETECTION_LOG_MESSAGE = "N41 detection result"
private const val N41_TITLE_ROW = "N41 Style Master Export"

private val N41_CSV_WITH_HEADER_ON_SECOND_ROW = "$N41_TITLE_ROW\n" + N41SampleRows.CSV
private val N41_HEADER_CELLS = N41SampleRows.CSV.lineSequence().first().replace(",", ", ")
private val N41_SAMPLE_DATA_CELLS = listOf("ZZ1001", "Cotton Crew Tee", "Wool Blend Scarf", "100% Cotton")

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class LinesheetMapperServiceTest {
    @get:Rule
    val rule: FaireTestRule = FaireTestRule.Builder()
        .extraModules(LinesheetMapperTestModule)
        .build()

    @Inject
    private lateinit var linesheetMapperService: LinesheetMapperService

    @Inject
    private lateinit var linesheetDocumentUploader: LinesheetDocumentUploader

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var internalDocumentServiceApi: FakeInternalDocumentServiceApi

    private val brandToken: Token<BRAND> = Token.generate()

    private lateinit var etsySample: InputStream
    private lateinit var unmatchedSample: InputStream
    private lateinit var randomFile: InputStream

    @Before
    fun setup() {
        val testScenario = MapperTestScenario.Factory.create()

        etsySample = testScenario.etsySample
        etsySample.reset()

        unmatchedSample = testScenario.randomXlsxFile
        unmatchedSample.reset()

        randomFile = testScenario.randomFile

        TestInfoAppender.reset()
        Logger.addExternalLoggerFactory(TestInfoAppender.getFactory())
    }

    @Test
    fun `config will not be returned if the input can't be matched`() {
        val documentToken = linesheetDocumentUploader.upload(DOCUMENT_FILE_NAME, unmatchedSample)

        assertThat(
            linesheetMapperService.matchConfig(
                documentToken = documentToken,
                locale = LocaleKey.ENGLISH,
                brandShopCurrency = CurrencyUnit.USD,
                brandToken = brandToken,
            ),
        ).isNull()
    }

    @Test
    fun `config is still matched when the enabled templates name a template this build does not know`() {
        settingsMutator.writeConfiguration(
            ENABLED_LINESHEET_INGESTION_USER_TEMPLATES,
            SettingConfiguration(
                values = listOf(
                    SettingSegment(
                        name = SettingsFrameworkMethods.DEFAULT_BUCKET_NAME,
                        active = true,
                        directValue = """["ETSY_TEMPLATE","TEMPLATE_FROM_A_NEWER_BUILD"]""",
                    ),
                ),
            ),
        )
        val documentToken = linesheetDocumentUploader.upload(DOCUMENT_FILE_NAME, etsySample)

        assertThat(
            linesheetMapperService.matchConfig(
                documentToken = documentToken,
                locale = LocaleKey.ENGLISH,
                brandShopCurrency = CurrencyUnit.USD,
                brandToken = brandToken,
            )?.first,
        ).isEqualTo(LinesheetConfigType.ETSY_LINESHEET)
    }

    @Test
    fun `config will be returned if the type is mapper`() {
        val documentToken = linesheetDocumentUploader.upload(DOCUMENT_FILE_NAME, etsySample)

        assertThat(
            linesheetMapperService.matchConfig(
                documentToken = documentToken,
                locale = LocaleKey.ENGLISH,
                brandShopCurrency = CurrencyUnit.USD,
                brandToken = brandToken,
            ),
        ).isNotNull()
    }

    @Test
    fun `linesheet mapping returns null when document cannot be found`() {
        assertThat(
            linesheetMapperService.mapLinesheet(
                locale = LocaleKey.ENGLISH,
                brandName = BRAND_NAME,
                brandToken = brandToken,
                documentToken = "d_abc".toToken(),
                configType = LinesheetConfigType.ETSY_LINESHEET,
                brandShopCurrency = CurrencyUnit.USD,
            ),
        ).isNull()
        assertThatOnlyFailure(Reason.DOCUMENT_MISSING, LinesheetConfigType.ETSY_LINESHEET)
    }

    @Test
    fun `linesheet mapping still returns null when recording the failure throws`() {
        withFailingRecording {
            assertThat(
                linesheetMapperService.mapLinesheet(
                    locale = LocaleKey.ENGLISH,
                    brandName = BRAND_NAME,
                    brandToken = brandToken,
                    documentToken = "d_abc".toToken(),
                    configType = LinesheetConfigType.ETSY_LINESHEET,
                    brandShopCurrency = CurrencyUnit.USD,
                ),
            ).isNull()
        }
    }

    @Test
    fun `linesheet mapping returns null when config type implementation is not found`() {
        val documentToken = linesheetDocumentUploader.upload(DOCUMENT_FILE_NAME, etsySample)

        assertThat(
            linesheetMapperService.mapLinesheet(
                locale = LocaleKey.ENGLISH,
                brandName = BRAND_NAME,
                brandToken = brandToken,
                documentToken = documentToken,
                configType = LinesheetConfigType.LINESHEET_CONFIG_TYPE_UNKNOWN,
                brandShopCurrency = CurrencyUnit.USD,
            ),
        ).isNull()
        assertThatOnlyFailure(Reason.CONFIG_MISSING, LinesheetConfigType.LINESHEET_CONFIG_TYPE_UNKNOWN)
    }

    @Test
    fun `linesheet mapping returns null when the file fails the linesheet type validations`() {
        val documentToken = linesheetDocumentUploader.upload(DOCUMENT_FILE_NAME, randomFile)

        assertThat(
            linesheetMapperService.mapLinesheet(
                locale = LocaleKey.ENGLISH,
                brandName = BRAND_NAME,
                brandToken = brandToken,
                documentToken = documentToken,
                configType = LinesheetConfigType.ETSY_LINESHEET,
                brandShopCurrency = CurrencyUnit.USD,
            ),
        ).isNull()
        assertThatOnlyFailure(Reason.VALIDATION_FAILED, LinesheetConfigType.ETSY_LINESHEET)
    }

    @Test
    fun `linesheet is mapped when the config type is found`() {
        val documentToken = linesheetDocumentUploader.upload(DOCUMENT_FILE_NAME, etsySample)

        assertThat(
            linesheetMapperService.mapLinesheet(
                locale = LocaleKey.ENGLISH,
                brandName = BRAND_NAME,
                brandToken = brandToken,
                documentToken = documentToken,
                configType = LinesheetConfigType.ETSY_LINESHEET,
                brandShopCurrency = CurrencyUnit.USD,
            ),
        ).isNotNull()
        assertThatNoFailureRecorded()
    }

    @Test
    fun `N41 linesheet is neither matched nor mapped when the experiment is off for the brand`() {
        settingsMutator.writeSingleValue(ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113, false)
        settingsMutator.writeSingleValue(ENABLED_LINESHEET_INGESTION_USER_TEMPLATES, setOf(N41_TEMPLATE))
        val documentToken = linesheetDocumentUploader.upload(DOCUMENT_FILE_NAME, N41SampleRows.CSV.byteInputStream())

        assertThat(
            linesheetMapperService.matchConfig(
                documentToken = documentToken,
                locale = LocaleKey.ENGLISH,
                brandShopCurrency = CurrencyUnit.USD,
                brandToken = brandToken,
            ),
        ).isNull()
        assertThat(
            linesheetMapperService.mapLinesheet(
                locale = LocaleKey.ENGLISH,
                brandName = BRAND_NAME,
                brandToken = brandToken,
                documentToken = documentToken,
                configType = LinesheetConfigType.N41_LINESHEET,
                brandShopCurrency = CurrencyUnit.USD,
            ),
        ).isNull()
        assertThatOnlyFailure(Reason.BLOCKED, LinesheetConfigType.N41_LINESHEET)
    }

    @Test
    fun `linesheet mapping returns null when the file cannot be read`() {
        val documentToken = internalDocumentServiceApi.addDocument("never-uploaded")

        assertThat(
            linesheetMapperService.mapLinesheet(
                locale = LocaleKey.ENGLISH,
                brandName = BRAND_NAME,
                brandToken = brandToken,
                documentToken = documentToken,
                configType = LinesheetConfigType.ETSY_LINESHEET,
                brandShopCurrency = CurrencyUnit.USD,
            ),
        ).isNull()
        assertThatOnlyFailure(Reason.MAPPING_FAILED, LinesheetConfigType.ETSY_LINESHEET)
    }

    @Test
    fun `N41 linesheet mapping returns null when the file header does not match N41`() {
        settingsMutator.writeSingleValue(ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113, true)
        val documentToken = linesheetDocumentUploader.upload(DOCUMENT_FILE_NAME, etsySample)

        assertThat(
            linesheetMapperService.mapLinesheet(
                locale = LocaleKey.ENGLISH,
                brandName = BRAND_NAME,
                brandToken = brandToken,
                documentToken = documentToken,
                configType = LinesheetConfigType.N41_LINESHEET,
                brandShopCurrency = CurrencyUnit.USD,
            ),
        ).isNull()
        assertThatOnlyFailure(Reason.NO_MATCH, LinesheetConfigType.N41_LINESHEET)
    }

    @Test
    fun `N41 linesheet is matched and mapped when the experiment is on for the brand`() {
        settingsMutator.writeSingleValue(ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113, true)
        settingsMutator.writeSingleValue(ENABLED_LINESHEET_INGESTION_USER_TEMPLATES, setOf(N41_TEMPLATE))
        val documentToken = linesheetDocumentUploader.upload(DOCUMENT_FILE_NAME, N41SampleRows.CSV.byteInputStream())

        assertThat(
            linesheetMapperService.matchConfig(
                documentToken = documentToken,
                locale = LocaleKey.ENGLISH,
                brandShopCurrency = CurrencyUnit.USD,
                brandToken = brandToken,
            )?.first,
        ).isEqualTo(LinesheetConfigType.N41_LINESHEET)
        val sheets = linesheetMapperService.mapLinesheet(
            locale = LocaleKey.ENGLISH,
            brandName = BRAND_NAME,
            brandToken = brandToken,
            documentToken = documentToken,
            configType = LinesheetConfigType.N41_LINESHEET,
            brandShopCurrency = CurrencyUnit.USD,
        )
        assertThat(sheets).isNotNull()
        assertThatNoFailureRecorded()
        val productNames = sheets.orEmpty().single().rows
            .asSequence()
            .drop(1)
            .map { it.cells.first().value }
            .distinct()
            .toList()
        assertThat(productNames).hasSize(N41SampleRows.EXPECTED_PRODUCTS)
        val rows = sheets.orEmpty().single().rows
        val header = rows.first().cells.map { it.value }
        assertThat(header).contains(ProductColumnIdentifier.STYLE_CODE.value)
        val styleCodeIndex = header.indexOf(ProductColumnIdentifier.STYLE_CODE.value)
        val styleByProductName = rows.drop(1).associate { row ->
            row.cells.first().value to row.cells.single { it.columnIndex == styleCodeIndex }.value
        }
        assertThat(styleByProductName.values).containsExactlyElementsOf(N41SampleRows.STYLES)
        val wholesaleIndex = header.indexOf(ProductColumnIdentifier.USD_PRICE_WHOLESALE.value)
        val retailIndex = header.indexOf(ProductColumnIdentifier.USD_PRICE_RETAIL.value)
        val prices = rows.asSequence()
            .drop(1)
            .map { row ->
                row.cells.single { it.columnIndex == wholesaleIndex }.value to
                    row.cells.single { it.columnIndex == retailIndex }.value
            }
            .distinct()
            .toList()
        assertThat(prices).containsExactlyInAnyOrder(
            "12.50" to "25.00",
            "8.00" to "16.00",
            "6.00" to "15.00",
            "15.00" to "30.00",
        )
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `matching an N41 export records an N41 detection hit`() {
        settingsMutator.writeSingleValue(ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113, true)
        settingsMutator.writeSingleValue(ENABLED_LINESHEET_INGESTION_USER_TEMPLATES, setOf(N41_TEMPLATE))
        val documentToken = linesheetDocumentUploader.upload(DOCUMENT_FILE_NAME, N41SampleRows.CSV.byteInputStream())

        assertThat(matchConfigType(documentToken)).isEqualTo(LinesheetConfigType.N41_LINESHEET)

        n41DetectionMetric(HIT).hasCountOf(1)
        n41DetectionMetric(HIT).recordedNoOtherMetrics()
        val metadata = n41DetectionLogMetadata()
        assertThat(metadata).containsEntry(CustomLogDetails.key("header-cells"), N41_HEADER_CELLS)
        assertThat(metadata.values.map { it.toString() }).noneMatch { value -> N41_SAMPLE_DATA_CELLS.any { value.contains(it) } }
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `an N41-like file whose header the N41 template cannot find records an N41 detection miss`() {
        settingsMutator.writeSingleValue(ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113, true)
        settingsMutator.writeSingleValue(ENABLED_LINESHEET_INGESTION_USER_TEMPLATES, setOf(N41_TEMPLATE))
        val documentToken = linesheetDocumentUploader.upload(
            DOCUMENT_FILE_NAME,
            N41_CSV_WITH_HEADER_ON_SECOND_ROW.byteInputStream(),
        )

        assertThat(matchConfigType(documentToken)).isNull()

        n41DetectionMetric(NO_MATCH).hasCountOf(1)
        n41DetectionMetric(NO_MATCH).recordedNoOtherMetrics()
        val metadata = n41DetectionLogMetadata()
        assertThat(metadata).containsEntry(CustomLogDetails.key("error-stage"), "PARSING")
        assertThat(metadata.values.map { it.toString() })
            .noneMatch { value -> (N41_SAMPLE_DATA_CELLS + N41_TITLE_ROW).any { value.contains(it) } }
    }

    @Test
    fun `a file an earlier template matches records no N41 detection`() {
        settingsMutator.writeSingleValue(ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113, true)
        settingsMutator.writeSingleValue(ENABLED_LINESHEET_INGESTION_USER_TEMPLATES, setOf(SHOPIFY_TEMPLATE, N41_TEMPLATE))
        val documentToken = linesheetDocumentUploader.upload(
            DOCUMENT_FILE_NAME,
            ResourceReader.readBytes("mapper/shopify_sample.xlsx").inputStream(),
        )

        assertThat(matchConfigType(documentToken)).isEqualTo(LinesheetConfigType.SHOPIFY_LINESHEET)

        assertThatMetric(N41DetectionMetric).withAnyLabels().recordedNoMetrics()
    }

    @Test
    fun `an N41 export records no N41 detection when the experiment is off for the brand`() {
        settingsMutator.writeSingleValue(ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113, false)
        settingsMutator.writeSingleValue(ENABLED_LINESHEET_INGESTION_USER_TEMPLATES, setOf(N41_TEMPLATE))
        val documentToken = linesheetDocumentUploader.upload(DOCUMENT_FILE_NAME, N41SampleRows.CSV.byteInputStream())

        assertThat(matchConfigType(documentToken)).isNull()

        assertThatMetric(N41DetectionMetric).withAnyLabels().recordedNoMetrics()
    }

    private fun matchConfigType(documentToken: Token<DOCUMENT>): LinesheetConfigType? {
        return linesheetMapperService.matchConfig(
            documentToken = documentToken,
            locale = LocaleKey.ENGLISH,
            brandShopCurrency = CurrencyUnit.USD,
            brandToken = brandToken,
        )?.first
    }

    private fun n41DetectionLogMetadata(): Map<String, Any> {
        return TestInfoAppender.takeEntries().single { it.message == N41_DETECTION_LOG_MESSAGE }.metadata
    }

    private fun n41DetectionMetric(result: N41DetectionMetric.Result): MetricAssert.CounterAssert<N41DetectionMetric, Long> {
        return assertThatMetric(N41DetectionMetric).withLabels(N41DetectionMetric.Labels.RESULT withValue result)
    }

    private fun assertThatOnlyFailure(reason: Reason, linesheetType: LinesheetConfigType) {
        MetricAssert.assertThatMetric(LinesheetMapperFailureMetric)
            .withLabels(
                LinesheetMapperFailureMetric.Labels.REASON withValue reason,
                LinesheetMapperFailureMetric.Labels.LINESHEET_TYPE withValue linesheetType,
            )
            .hasCountOf(1)
            .recordedNoOtherMetrics()
    }

    private fun withFailingRecording(block: () -> Unit) {
        mockkObject(LinesheetMapperFailureMetric)
        try {
            every { LinesheetMapperFailureMetric.increment(*anyVararg()) } throws IllegalStateException("metrics down")
            block()
        } finally {
            unmockkObject(LinesheetMapperFailureMetric)
        }
    }

    private fun assertThatNoFailureRecorded() {
        MetricAssert.assertThatMetric(LinesheetMapperFailureMetric).withAnyLabels().recordedNoMetrics()
    }
}
