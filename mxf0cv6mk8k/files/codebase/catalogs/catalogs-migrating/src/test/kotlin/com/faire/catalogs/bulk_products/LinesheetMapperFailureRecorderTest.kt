package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.metrics.LinesheetMapperFailureMetric
import com.faire.catalogs.bulk_products.metrics.LinesheetMapperFailureMetric.Reason
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.common.TokenType.DOCUMENT
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.proto.data.BulkProductImportRun.ImportStatus
import com.faire.proto.data.BulkProductImportRun.LinesheetConfigType
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
@ExtendWith(TestMetricsExtension::class)
internal class LinesheetMapperFailureRecorderTest {
    private val brandToken = Token.generate<BRAND>()
    private val documentToken = Token.generate<DOCUMENT>()
    private val importRunToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()

    @BeforeEach
    fun setUp() {
        Logger.addExternalLoggerFactory(TestWarningAppender.getFactory())
        TestWarningAppender.reset()
    }

    @ParameterizedTest
    @EnumSource(Reason::class)
    fun `record should count the failure once under its reason and linesheet type`(reason: Reason) {
        LinesheetMapperFailureRecorder.record(reason, LinesheetConfigType.N41_LINESHEET, brandToken, documentToken)

        assertThatMetric(LinesheetMapperFailureMetric)
            .withLabels(
                LinesheetMapperFailureMetric.Labels.REASON withValue reason,
                LinesheetMapperFailureMetric.Labels.LINESHEET_TYPE withValue LinesheetConfigType.N41_LINESHEET,
            )
            .hasCountOf(1)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `record should count each linesheet type apart`() {
        LinesheetMapperFailureRecorder.record(
            reason = Reason.NO_MATCH,
            linesheetType = LinesheetConfigType.N41_LINESHEET,
            brandToken = brandToken,
            documentToken = documentToken,
        )
        LinesheetMapperFailureRecorder.record(
            reason = Reason.NO_MATCH,
            linesheetType = LinesheetConfigType.SHOPIFY_LINESHEET,
            brandToken = brandToken,
            documentToken = documentToken,
        )
        LinesheetMapperFailureRecorder.record(
            reason = Reason.NO_MATCH,
            linesheetType = LinesheetConfigType.SHOPIFY_LINESHEET,
            brandToken = brandToken,
            documentToken = documentToken,
        )

        assertThatMetric(LinesheetMapperFailureMetric)
            .withLabels(
                LinesheetMapperFailureMetric.Labels.REASON withValue Reason.NO_MATCH,
                LinesheetMapperFailureMetric.Labels.LINESHEET_TYPE withValue LinesheetConfigType.N41_LINESHEET,
            )
            .hasCountOf(1)
        assertThatMetric(LinesheetMapperFailureMetric)
            .withLabels(
                LinesheetMapperFailureMetric.Labels.REASON withValue Reason.NO_MATCH,
                LinesheetMapperFailureMetric.Labels.LINESHEET_TYPE withValue LinesheetConfigType.SHOPIFY_LINESHEET,
            )
            .hasCountOf(2)
    }

    @Test
    fun `record should log one submit failure warning with the tokens, observed status and reason`() {
        LinesheetMapperFailureRecorder.record(
            reason = Reason.SUBMIT_FAILED,
            linesheetType = LinesheetConfigType.ETSY_LINESHEET,
            brandToken = brandToken,
            documentToken = documentToken,
            importRunToken = importRunToken,
            importRunStatus = ImportStatus.PENDING,
        )

        with(TestWarningAppender.takeEntries().single()) {
            assertThat(message).isEqualTo("Linesheet mapper failure")
            assertThat(metadata)
                .containsEntry(CustomLogDetails.key("reason"), "SUBMIT_FAILED")
                .containsEntry(CustomLogDetails.key("linesheet-type"), "ETSY_LINESHEET")
                .containsEntry(LogMetadataKeys.BRAND_TOKEN, brandToken.id)
                .containsEntry(CustomLogDetails.key("document-token"), documentToken.id)
                .containsEntry(CustomLogDetails.key("bulk-product-import-run-token"), importRunToken.id)
                .containsEntry(CustomLogDetails.key("bulk-product-import-run-status"), "PENDING")
        }
    }

    @Test
    fun `warnLeftByAnotherDelivery should log the run status and not count a failure`() {
        LinesheetMapperFailureRecorder.warnLeftByAnotherDelivery(
            linesheetType = LinesheetConfigType.ETSY_LINESHEET,
            brandToken = brandToken,
            documentToken = documentToken,
            importRunToken = importRunToken,
            status = ImportStatus.SUBMITTED,
        )

        with(TestWarningAppender.takeEntries().single()) {
            assertThat(message).isEqualTo("Import run was left as SUBMITTED by another delivery of the mapper job")
            assertThat(metadata)
                .containsEntry(CustomLogDetails.key("linesheet-type"), "ETSY_LINESHEET")
                .containsEntry(LogMetadataKeys.BRAND_TOKEN, brandToken.id)
                .containsEntry(CustomLogDetails.key("document-token"), documentToken.id)
                .containsEntry(CustomLogDetails.key("bulk-product-import-run-token"), importRunToken.id)
                .containsEntry(CustomLogDetails.key("bulk-product-import-run-status"), "SUBMITTED")
                .doesNotContainKey(CustomLogDetails.key("reason"))
        }
        assertThatMetric(LinesheetMapperFailureMetric).withAnyLabels().recordedNoMetrics()
    }

    @Test
    fun `failure metadata should name the run when it is known`() {
        val metadata = LinesheetMapperFailureRecorder.failureMetadata(
            linesheetType = LinesheetConfigType.N41_LINESHEET,
            brandToken = brandToken,
            documentToken = documentToken,
            importRunToken = importRunToken,
        )

        assertThat(metadata).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                CustomLogDetails.key("linesheet-type") to "N41_LINESHEET",
                LogMetadataKeys.BRAND_TOKEN to brandToken.id,
                CustomLogDetails.key("document-token") to documentToken.id,
                CustomLogDetails.key("bulk-product-import-run-token") to importRunToken.id,
            ),
        )
    }

    @Test
    fun `failure metadata should leave the run out when it is not known`() {
        val metadata = LinesheetMapperFailureRecorder.failureMetadata(
            linesheetType = LinesheetConfigType.N41_LINESHEET,
            brandToken = brandToken,
            documentToken = documentToken,
        )

        assertThat(metadata).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                CustomLogDetails.key("linesheet-type") to "N41_LINESHEET",
                LogMetadataKeys.BRAND_TOKEN to brandToken.id,
                CustomLogDetails.key("document-token") to documentToken.id,
            ),
        )
    }

    @Test
    fun `record should log the recording failure and return normally when its input throws`() {
        val throwingDocumentToken = throwingDocumentToken()

        LinesheetMapperFailureRecorder.record(
            reason = Reason.MAPPING_FAILED,
            linesheetType = LinesheetConfigType.N41_LINESHEET,
            brandToken = brandToken,
            documentToken = throwingDocumentToken,
        )

        val warning = TestWarningAppender.takeEntries().single()
        assertThat(warning.message).isEqualTo("Failed to record linesheet mapper failure")
        assertThat(warning.throwable).isInstanceOf(IllegalStateException::class.java)
        assertThatMetric(LinesheetMapperFailureMetric)
            .withLabels(
                LinesheetMapperFailureMetric.Labels.REASON withValue Reason.MAPPING_FAILED,
                LinesheetMapperFailureMetric.Labels.LINESHEET_TYPE withValue LinesheetConfigType.N41_LINESHEET,
            )
            .hasCountOf(1)
    }

    @Test
    fun `record should still log the failure with its tokens when the metric increment throws`() {
        mockkObject(LinesheetMapperFailureMetric)
        try {
            every { LinesheetMapperFailureMetric.increment(*anyVararg()) } throws IllegalStateException("metrics down")

            LinesheetMapperFailureRecorder.record(
                reason = Reason.DEAD_LETTERED,
                linesheetType = LinesheetConfigType.N41_LINESHEET,
                brandToken = brandToken,
                documentToken = documentToken,
                importRunToken = importRunToken,
            )
        } finally {
            unmockkObject(LinesheetMapperFailureMetric)
        }

        val warnings = TestWarningAppender.takeEntries()
        assertThat(warnings.map { it.message })
            .containsExactly("Linesheet mapper failure", "Failed to record linesheet mapper failure")
        assertThat(warnings.first().metadata)
            .containsEntry(CustomLogDetails.key("reason"), "DEAD_LETTERED")
            .containsEntry(LogMetadataKeys.BRAND_TOKEN, brandToken.id)
            .containsEntry(CustomLogDetails.key("document-token"), documentToken.id)
            .containsEntry(CustomLogDetails.key("bulk-product-import-run-token"), importRunToken.id)
        assertThat(warnings.last().throwable).isInstanceOf(IllegalStateException::class.java)
    }

    @Test
    fun `failure metadata should log the failure and return no keys when its input throws`() {
        val metadata = LinesheetMapperFailureRecorder.failureMetadata(
            linesheetType = LinesheetConfigType.N41_LINESHEET,
            brandToken = brandToken,
            documentToken = throwingDocumentToken(),
        )

        assertThat(metadata).isEmpty()
        assertThat(TestWarningAppender.takeEntries().single().message)
            .isEqualTo("Failed to record linesheet mapper failure")
    }

    private fun throwingDocumentToken(): Token<DOCUMENT> = mockk {
        every { id } throws IllegalStateException("token cannot be read")
    }
}
