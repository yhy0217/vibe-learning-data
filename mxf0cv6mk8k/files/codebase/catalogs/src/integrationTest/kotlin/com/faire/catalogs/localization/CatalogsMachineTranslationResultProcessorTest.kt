package com.faire.catalogs.localization

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.localization.jobs.BatchProcessMachineTranslationResultsJob
import com.faire.catalogs.localization.service.CatalogsMachineTranslationResultProcessor
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableEntityId
import com.faire.localization.Translation
import com.faire.localization.TranslationSource
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.test.RunJobs
import com.faire.translator.client.MachineTranslationResult
import com.faire.translator.client.jobs.BumpEntityVersionJob
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/**
 * End-to-end wiring: [CatalogsMachineTranslationResultProcessor] publishes
 * [BatchProcessMachineTranslationResultsJob], which [RunJobs] executes to update catalog translations.
 * Behavioral coverage lives in component tests on [BatchProcessMachineTranslationResultsJobHandler]
 * and [CatalogsMachineTranslationResultProcessorComponentTest].
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.TRANSLATIONS)
internal class CatalogsMachineTranslationResultProcessorTest {

    @MiskTestModule
    val module = TestCatalogsAppModule

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var machineTranslationResultProcessor: CatalogsMachineTranslationResultProcessor

    @Inject
    private lateinit var transactor: Transactor

    @Test
    @RunJobs
    fun `consumeLocalBatch publishes batch jobs that run and update French translation`() {
        val entityId = transactor.callPrimary { session ->
            DbCatalogTestLocalizableEntity.create(session, "foo").id
        }
        val identifier = LocalizableEntityId(entityId)

        val machineTranslationResult = MachineTranslationResult(
            sourceLocaleKey = LocaleKey.ENGLISH,
            targetLocaleKey = LocaleKey.FRENCH,
            sourceContent = "foo",
            translation = "fr:foo",
            fieldIdentifier = "test_localizable_entities.first_string.${identifier.asFieldIdentifier()}",
            translationSource = TranslationSource.FAKE,
        )

        jobPublisher.clearJobs<BumpEntityVersionJob>()
        machineTranslationResultProcessor.consumeLocalBatch(listOf(machineTranslationResult))

        assertThat(jobPublisher.takePublishedJobs<BumpEntityVersionJob>()).hasSize(1)

        transactor.callPrimary { session ->
            val dbTestLocalizableEntity = session.load<DbCatalogTestLocalizableEntity>(entityId)
            with(dbTestLocalizableEntity.getDataForLocale(LocaleKey.FRENCH)!!.firstStringTranslation) {
                assertThat(text).isEqualTo("fr:foo")
                assertThat(source).isEqualTo(TranslationSource.FAKE)
                assertThat(state).isEqualTo(Translation.State.TRANSLATED)
            }
        }
    }
}
