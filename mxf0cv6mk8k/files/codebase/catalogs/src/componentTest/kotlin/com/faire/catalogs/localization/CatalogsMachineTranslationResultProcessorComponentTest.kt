package com.faire.catalogs.localization

import com.faire.catalogs.localization.service.CatalogsMachineTranslationResultProcessor
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.localization.LocaleKey
import com.faire.localization.TranslationSource
import com.faire.metrics.FakeMetricsClient
import com.faire.metrics.MetricLabel
import com.faire.metrics.model.TypedMetric
import com.faire.persistence.Transactor
import com.faire.translator.client.MachineTranslationMetrics
import com.faire.translator.client.MachineTranslationResult
import com.faire.translator.client.jobs.BumpEntityVersionJob
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.TRANSLATIONS)
internal class CatalogsMachineTranslationResultProcessorComponentTest {

    @MiskTestModule
    val module = CatalogsLocalizationComponentTestModule

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var machineTranslationResultProcessor: CatalogsMachineTranslationResultProcessor

    @Inject
    private lateinit var metricsClient: FakeMetricsClient

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `consumeTranslatorBatch updates metric counters`() {
        val id = transactor.callPrimary { session ->
            val entity = DbCatalogTestLocalizableEntity.create(session, "foo")
            entity.id
        }
        val machineTranslationResult = MachineTranslationResult(
            sourceLocaleKey = LocaleKey.ENGLISH,
            targetLocaleKey = LocaleKey.FRENCH,
            sourceContent = "foo",
            translation = "fr:foo",
            fieldIdentifier = "test_localizable_entities.first_string.$id",
            translationSource = TranslationSource.FAKE,
        )

        jobPublisher.clearJobs<BumpEntityVersionJob>()
        machineTranslationResultProcessor.consumeTranslatorBatch(listOf(machineTranslationResult))

        val activeTranslationRequests = metricsClient.getLastMetricByTypeAndIdentifier(
            type = TypedMetric.MetricType.COUNTER,
            name = MachineTranslationMetrics.ACTIVE_TRANSLATION_REQUEST_IDENTIFIER,
            dimensions = listOf(MetricLabel(MachineTranslationMetrics.SERVICE_NAME_LABEL, "catalogs")),
        )
        assertThat(activeTranslationRequests!!.metric.value).isEqualTo(-1.0)

        val translationResultsProcessed = metricsClient.getLastMetricByTypeAndIdentifier(
            type = TypedMetric.MetricType.COUNTER,
            name = MachineTranslationMetrics.TRANSLATION_RESULTS_PROCESSED_IDENTIFIER,
            dimensions = listOf(MetricLabel(MachineTranslationMetrics.SERVICE_NAME_LABEL, "catalogs")),
        )
        assertThat(translationResultsProcessed!!.metric.value).isEqualTo(1.0)
    }
}
