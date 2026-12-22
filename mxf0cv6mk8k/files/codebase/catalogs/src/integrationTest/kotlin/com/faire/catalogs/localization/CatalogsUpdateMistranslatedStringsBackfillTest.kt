package com.faire.catalogs.localization

import app.cash.backfila.embedded.Backfila
import com.faire.backfila.client.runBackfill
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.localization.backfill.CatalogsUpdateMistranslatedStringsBackfill
import com.faire.catalogs.persistence.translations.entities.DbCatalogTranslatedString
import com.faire.catalogs.persistence.translations.entities.DbCatalogTranslation
import com.faire.catalogs.persistence.translations.queries.CatalogTranslationQueries
import com.faire.core.env.FakeEnv
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.vendor.amazon.s3.FakeAmazonS3
import com.faire.core.vendor.amazon.s3.S3Buckets
import com.faire.jobqueue.TestJobPublisher
import com.faire.localization.LocaleKey
import com.faire.localization.Translation
import com.faire.localization.TranslationSource
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.proto.languages.Language
import com.faire.scenario.TestScenario
import com.faire.scenario.TestScenarioFactory
import com.faire.scenario.TestScenarioRunner
import com.faire.test.RunJobs
import com.faire.translator.client.jobs.BumpEntityVersionJob
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import okio.ByteString.Companion.encodeUtf8
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val DEFAULT_CORRECT_TEXT = "correct text"
private const val DEFAULT_ENTITY_TEXT = "original text"
private const val DEFAULT_INCORRECT_TEXT = "incorrect text"
private const val TEST_TRANSLATIONS_FILE_NAME = "test_translations.csv"

@MiskTest(startService = true)
@TagProductArea(ProductArea.TRANSLATIONS)
internal class CatalogsUpdateMistranslatedStringsBackfillTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var amazonS3: FakeAmazonS3

    @Inject
    private lateinit var env: FakeEnv

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var testScenarioFactory: BackfillTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    private lateinit var testScenario: BackfillTestScenario

    @BeforeEach
    fun setUp() {
        testScenario = testScenarioRunner.setup(testScenarioFactory)
        jobPublisher.clearJobs<BumpEntityVersionJob>()
    }

    @Test
    @RunJobs
    fun `update translations from S3 file`() {
        val (frenchTranslationId, germanTranslationId, originalStringId, targetStringId) = configureTranslationTestData(
            includeGerman = true,
            incorrectText = "mauvaise traduction",
            correctText = "bonne traduction",
        )

        uploadTranslationIds(frenchTranslationId)
        runBackfill(targetStringId = targetStringId)

        assertThat(jobPublisher.takePublishedJobs<BumpEntityVersionJob>()).hasSize(1)

        transactor.callPrimaryReadOnly { session ->
            val frenchTranslation = CatalogTranslationQueries.findById(session, frenchTranslationId)
            with(frenchTranslation) {
                assertThat(text).isEqualTo("bonne traduction")
                assertThat(translatedString.id).isEqualTo(targetStringId)
            }

            val germanTranslation = CatalogTranslationQueries.findById(session, germanTranslationId!!)
            with(germanTranslation) {
                assertThat(text).isEqualTo("mauvaise traduction")
                assertThat(translatedString.id).isEqualTo(originalStringId)
                assertThat(translatedString.id).isNotEqualTo(targetStringId)
            }
        }
    }

    @Test
    @RunJobs
    fun `update all translations in S3 file`() {
        val (frenchTranslationId, germanTranslationId, _, targetStringId) = configureTranslationTestData(
            includeGerman = true,
        )

        uploadTranslationIds(frenchTranslationId, germanTranslationId!!)
        runBackfill(targetStringId = targetStringId)

        // Jobs are merged by BumpEntityVersionJobPreprocessor when they share the same entity
        val jobs = jobPublisher.takePublishedJobs<BumpEntityVersionJob>()
        assertThat(jobs).hasSize(1)
        assertThat(jobs.single().localeKeys).hasSize(2)

        transactor.callPrimaryReadOnly { session ->
            val frenchTranslation = CatalogTranslationQueries.findById(session, frenchTranslationId)
            with(frenchTranslation) {
                assertThat(text).isEqualTo("correct text")
                assertThat(translatedString.id).isEqualTo(targetStringId)
            }

            val germanTranslation = CatalogTranslationQueries.findById(session, germanTranslationId!!)
            with(germanTranslation) {
                assertThat(text).isEqualTo("correct text")
                assertThat(translatedString.id).isEqualTo(targetStringId)
            }
        }
    }

    @Test
    @RunJobs
    fun `dry run does not modify translations`() {
        val (frenchTranslationId, _, originalStringId, targetStringId) = configureTranslationTestData(
            includeGerman = false,
            incorrectText = "wrong text",
        )

        uploadTranslationIds(frenchTranslationId)
        runBackfill(targetStringId = targetStringId, dryRun = true)

        assertThat(jobPublisher.takePublishedJobs<BumpEntityVersionJob>()).isEmpty()

        transactor.callPrimaryReadOnly { session ->
            val frenchTranslation = CatalogTranslationQueries.findById(session, frenchTranslationId)
            with(frenchTranslation) {
                assertThat(text).isEqualTo("wrong text")
                assertThat(translatedString.id).isEqualTo(originalStringId)
                assertThat(translatedString.id).isNotEqualTo(targetStringId)
            }
        }
    }

    @Test
    @RunJobs
    fun `backfill preserves translation state and source`() {
        val (translationId, _, _, targetStringId) = configureTranslationTestData(
            includeGerman = false,
            translationState = Translation.State.DIRTY,
            translationSource = TranslationSource.TRANSLATOR,
            incorrectText = "wrong text",
        )

        uploadTranslationIds(translationId)
        runBackfill(targetStringId = targetStringId)

        transactor.callPrimaryReadOnly { session ->
            val translation = CatalogTranslationQueries.findById(session, translationId)
            with(translation) {
                assertThat(text).isEqualTo("correct text")
                assertThat(translatedString.id).isEqualTo(targetStringId)
                assertThat(state).isEqualTo(Translation.State.DIRTY)
                assertThat(source).isEqualTo(TranslationSource.TRANSLATOR)
            }
        }
    }

    @Test
    @RunJobs
    fun `backfill skips translations with USER source`() {
        val (userTranslationId, _, originalStringId, targetStringId) = configureTranslationTestData(
            includeGerman = false,
            translationSource = TranslationSource.USER,
            incorrectText = "user provided text",
        )

        uploadTranslationIds(userTranslationId)
        runBackfill(targetStringId = targetStringId)

        assertThat(jobPublisher.takePublishedJobs<BumpEntityVersionJob>()).isEmpty()

        transactor.callPrimaryReadOnly { session ->
            val translation = CatalogTranslationQueries.findById(session, userTranslationId)
            with(translation) {
                assertThat(text).isEqualTo("user provided text")
                assertThat(translatedString.id).isEqualTo(originalStringId)
                assertThat(source).isEqualTo(TranslationSource.USER)
            }
        }
    }

    @Test
    @RunJobs
    fun `backfill handles empty S3 file`() {
        uploadS3File(content = "")

        // Should not throw, just log and return
        runBackfill(targetStringId = testScenario.targetStringId)
    }

    private fun configureTranslationTestData(
        includeGerman: Boolean = true,
        translationState: Translation.State = Translation.State.TRANSLATED,
        translationSource: TranslationSource? = null,
        incorrectText: String = DEFAULT_INCORRECT_TEXT,
        correctText: String = DEFAULT_CORRECT_TEXT,
    ): TestData {
        return transactor.callPrimary { session ->
            val originalString = DbCatalogTranslatedString.createOrGetForEntity(session, incorrectText)
            val targetString = DbCatalogTranslatedString.createOrGetForEntity(session, correctText)

            val french = CatalogTranslationQueries.findById(session, testScenario.frenchTranslationId)
            french.translatedString = originalString
            french.state = translationState
            if (translationSource != null) {
                french.source = translationSource
            }
            session.update(french)

            var germanTranslationId: Id<DbCatalogTranslation>? = null
            if (includeGerman) {
                val german = CatalogTranslationQueries.findById(session, testScenario.germanTranslationId)
                german.translatedString = originalString
                german.state = translationState
                if (translationSource != null) {
                    german.source = translationSource
                }
                session.update(german)
                germanTranslationId = german.id
            }

            TestData(
                frenchTranslationId = french.id,
                germanTranslationId = germanTranslationId,
                originalStringId = originalString.id,
                targetStringId = targetString.id,
            )
        }
    }

    private fun uploadTranslationIds(vararg translationIds: Id<DbCatalogTranslation>) {
        uploadS3File(content = translationIds.joinToString(separator = "\n"))
    }

    private fun uploadS3File(content: String) {
        amazonS3.putObject(
            bucketName = S3Buckets.getBucket(env, S3Buckets.TEMP_ENGINEER_BUCKET_SUFFIX),
            key = TEST_TRANSLATIONS_FILE_NAME,
            content = content,
        )
    }

    private fun runBackfill(
        targetStringId: Id<DbCatalogTranslatedString>,
        dryRun: Boolean = false,
    ) {
        backfila.runBackfill<CatalogsUpdateMistranslatedStringsBackfill>(
            parameters = mapOf(
                "s3FileName" to TEST_TRANSLATIONS_FILE_NAME.encodeUtf8(),
                "targetTranslatedStringId" to targetStringId.toString().encodeUtf8(),
            ),
            dryRun = dryRun,
        )
    }

    private data class BackfillTestScenario(
        val frenchTranslationId: Id<DbCatalogTranslation>,
        val germanTranslationId: Id<DbCatalogTranslation>,
        val targetStringId: Id<DbCatalogTranslatedString>,
    ) : TestScenario {
        @Singleton
        class Factory @Inject private constructor(
            private val transactor: Transactor,
        ) : TestScenarioFactory<BackfillTestScenario>() {
            override fun create(): BackfillTestScenario {
                return transactor.callPrimary { session ->
                    val entity = DbCatalogTestLocalizableEntity.create(session, DEFAULT_ENTITY_TEXT)
                    val originalString = DbCatalogTranslatedString.createOrGetForEntity(session, DEFAULT_INCORRECT_TEXT)
                    val targetString = DbCatalogTranslatedString.createOrGetForEntity(session, DEFAULT_CORRECT_TEXT)

                    val french = entity.getDataForLocale(LocaleKey(country = null, language = Language.FRA))!!
                    french.firstStringTranslation.translatedString = originalString
                    session.update(french.firstStringTranslation)

                    val german = entity.getDataForLocale(LocaleKey(country = null, language = Language.DEU))!!
                    german.firstStringTranslation.translatedString = originalString
                    session.update(german.firstStringTranslation)

                    BackfillTestScenario(
                        frenchTranslationId = french.firstStringTranslation.id,
                        germanTranslationId = german.firstStringTranslation.id,
                        targetStringId = targetString.id,
                    )
                }
            }
        }
    }

    private data class TestData(
        val frenchTranslationId: Id<DbCatalogTranslation>,
        val germanTranslationId: Id<DbCatalogTranslation>?,
        val originalStringId: Id<DbCatalogTranslatedString>,
        val targetStringId: Id<DbCatalogTranslatedString>,
    )
}
