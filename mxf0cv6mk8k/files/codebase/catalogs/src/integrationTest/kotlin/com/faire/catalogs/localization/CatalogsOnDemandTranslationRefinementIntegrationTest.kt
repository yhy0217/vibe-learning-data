package com.faire.catalogs.localization

import com.faire.brand.upsertBrandCatalogLocaleKey
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.client.events.OnDemandTranslationProducedEvent
import com.faire.catalogs.localization.jobs.CatalogsOnDemandTranslationRefinementJob
import com.faire.catalogs.localization.jobs.CatalogsWriteOnDemandTranslationJob
import com.faire.catalogs.localization.service.OnDemandTranslationRefinementAttemptMarkers
import com.faire.catalogs.localization.service.RedisOnDemandTranslationRefinementAttemptMarkers
import com.faire.catalogs.localization.service.metrics.OnDemandTranslationRefinementMetric
import com.faire.catalogs.localization.service.metrics.OnDemandTranslationRefinementMetric.TranslationRefinementOutcome
import com.faire.catalogs.localization.service.metrics.OnDemandTranslationRefinementRepeatMetric
import com.faire.catalogs.localization.service.metrics.OnDemandTranslationWriteBackMetric
import com.faire.catalogs.localization.service.metrics.OnDemandTranslationWriteBackMetric.WriteBackOutcome
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductTable
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.TokenType.PRODUCT
import com.faire.common.test.ResettableFake
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.TRANSLATIONS
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.jobqueue.TestJobPublisher
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableField
import com.faire.localization.Translation
import com.faire.localization.TranslationSource
import com.faire.localization.TranslationSourceHash
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.settings.LocalizationSetting
import com.faire.settings.SettingsMutator
import com.faire.test.RunJobs
import com.faire.translations.FakeGptTranslationHandler
import com.faire.translations.GptTranslationHandler
import com.faire.translator.WriteTranslationForLocaleRequest.WriteTranslationForLocaleRequestItem
import com.faire.translator.client.FakeTranslatorClient
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.junit.jupiter.params.provider.ValueSource
import java.util.concurrent.atomic.AtomicInteger
import com.faire.catalogs.localization.service.metrics.OnDemandTranslationRefinementMetric.Labels as TranslationRefinementLabels
import com.faire.catalogs.localization.service.metrics.OnDemandTranslationRefinementRepeatMetric.Labels as RepeatLabels
import com.faire.catalogs.localization.service.metrics.OnDemandTranslationWriteBackMetric.Labels as WriteBackLabels

private val ON_DEMAND_TRANSLATION_RESULT by
    ServiceEventFixture.eventIdentifier<String, OnDemandTranslationProducedEvent>()

private const val AMAZON_TRANSLATION = "Ręcznie wylewana świeca sojowa."
private const val GPT_TRANSLATION = "Ręcznie odlewana świeca z wosku sojowego."

@MiskTest(startService = true)
@TagProductArea(ProductArea.TRANSLATIONS)
@ExtendWith(TestMetricsExtension::class)
internal class CatalogsOnDemandTranslationRefinementIntegrationTest {
    @MiskTestModule
    private val module = Modules.override(TestCatalogsAppModule).with(
        object : KAbstractModule() {
            override fun configure() {
                bind<GptTranslationHandler>().to<FakeGptTranslationHandler>()
                bind<OnDemandTranslationRefinementAttemptMarkers>().to<FailableAttemptMarkers>()
            }
        },
    )

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var gptTranslationHandler: FakeGptTranslationHandler

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var translatorClient: FakeTranslatorClient

    @Inject
    private lateinit var refinementJobHandler: CatalogsOnDemandTranslationRefinementJobHandler

    @Inject
    private lateinit var attemptMarkers: FailableAttemptMarkers

    private lateinit var brand: BrandEvent

    private val longEnglishDescription = "A hand-poured soy candle with a cotton wick. ".repeat(100).trim()

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(
            setting = LocalizationSetting.PENDING_LOCALES,
            value = setOf(LocaleKey.ENGLISH, LocaleKey.POLISH, LocaleKey.FRENCH, LocaleKey.GERMAN),
        )
        settingsMutator.writeSingleValue(
            setting = LocalizationSetting.ON_DEMAND_DESCRIPTION_LOCALES,
            value = setOf(LocaleKey.POLISH.toLocaleId(), LocaleKey.FRENCH.toLocaleId()),
        )
        settingsMutator.writeSingleValue(
            setting = LocalizationSetting.ON_DEMAND_DESCRIPTION_TWO_STEP_LOCALES,
            value = setOf(LocaleKey.POLISH.toLocaleId()),
        )
        brand = brandBuilderProvider.get().build()
        serviceEventFixture.upsertBrandCatalogLocaleKey(brand.token, LocaleKey.ENGLISH, active = true)
        gptTranslationHandler.translation = GPT_TRANSLATION
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `replaces the Amazon write with a GPT translation of the full source`() {
        val product = buildProduct()

        publishAmazonTranslation(product.token!!, LocaleKey.POLISH)

        assertThat(gptTranslationHandler.requests).containsExactly(longEnglishDescription)
        assertThat(descriptionTranslation(LocaleKey.POLISH)).isEqualTo(
            Translation(text = GPT_TRANSLATION, state = Translation.State.TRANSLATED, source = TranslationSource.GPT5_MINI),
        )
        assertWriteBack(WriteBackOutcome.WRITTEN, TranslationSource.AMAZON)
        assertWriteBack(WriteBackOutcome.WRITTEN, TranslationSource.GPT5_MINI)
        assertRefinementOutcome(TranslationRefinementOutcome.TRANSLATED)
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `replaces the Amazon translation with GPT in Dynamo when Dynamo writes are enabled`() {
        settingsMutator.writeSingleValue(LocalizationSetting.ENABLE_DYNAMO_WRITES_IN_BATCH_MT_CALLBACK_260617, true)
        val product = buildProduct()
        translatorClient.clear()

        publishAmazonTranslation(product.token!!, LocaleKey.POLISH)

        val dynamoWrites = polishDynamoWrites()
        assertThat(dynamoWrites.map { it.text to it.source }).containsExactly(
            AMAZON_TRANSLATION to TranslationSource.AMAZON.toProto(),
            GPT_TRANSLATION to TranslationSource.GPT5_MINI.toProto(),
        )
        assertThat(dynamoWrites.last().version).isGreaterThanOrEqualTo(dynamoWrites.first().version)
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `does not write a late Amazon translation to Dynamo once the GPT translation has landed`() {
        settingsMutator.writeSingleValue(LocalizationSetting.ENABLE_DYNAMO_WRITES_IN_BATCH_MT_CALLBACK_260617, true)
        val product = buildProduct()
        publishAmazonTranslation(product.token!!, LocaleKey.POLISH)
        translatorClient.clear()

        publishAmazonTranslation(product.token!!, LocaleKey.POLISH, translation = "Spóźnione tłumaczenie Amazon.")

        assertThat(polishDynamoWrites()).isEmpty()
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `rejects a late Amazon write once the GPT translation has landed`() {
        val product = buildProduct()
        publishAmazonTranslation(product.token!!, LocaleKey.POLISH)

        publishAmazonTranslation(product.token!!, LocaleKey.POLISH, translation = "Spóźnione tłumaczenie Amazon.")

        assertThat(descriptionTranslation(LocaleKey.POLISH)?.text).isEqualTo(GPT_TRANSLATION)
        assertThat(descriptionTranslation(LocaleKey.POLISH)?.source).isEqualTo(TranslationSource.GPT5_MINI)
        assertWriteBack(WriteBackOutcome.SKIPPED_AMAZON_OVER_GPT, TranslationSource.AMAZON)
        assertThat(gptTranslationHandler.requests).hasSize(1)
    }

    @ParameterizedTest
    @EnumSource(value = Translation.State::class, names = ["DIRTY", "PENDING"])
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `replaces an outdated GPT translation with Amazon and then GPT`(state: Translation.State) {
        val product = buildProduct()
        publishTranslation(product.token!!, LocaleKey.POLISH, "Starsze tłumaczenie GPT.", TranslationSource.GPT5_MINI)
        jobPublisher.runJobs(shouldRunJobs = false)
        jobPublisher.takePublishedJobs<CatalogsWriteOnDemandTranslationJob>()
        setPolishDescriptionState(state)

        publishAmazonTranslation(product.token!!, LocaleKey.POLISH)
        jobPublisher.processJobsOfType<CatalogsWriteOnDemandTranslationJob>()
        jobPublisher.takePublishedJobs<CatalogsWriteOnDemandTranslationJob>()
        jobPublisher.processJobsOfType<CatalogsOnDemandTranslationRefinementJob>()
        jobPublisher.processJobsOfType<CatalogsWriteOnDemandTranslationJob>()

        assertThat(descriptionTranslation(LocaleKey.POLISH)).isEqualTo(
            Translation(text = GPT_TRANSLATION, state = Translation.State.TRANSLATED, source = TranslationSource.GPT5_MINI),
        )
        assertWriteBack(WriteBackOutcome.WRITTEN, TranslationSource.AMAZON)
        assertWriteBack(WriteBackOutcome.WRITTEN, TranslationSource.GPT5_MINI, count = 2)
        assertThat(gptTranslationHandler.requests).hasSize(1)
    }

    @ParameterizedTest
    @ValueSource(strings = ["", "  "])
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `replaces a blank GPT translation with Amazon and then GPT`(blankText: String) {
        val product = buildProduct()
        publishTranslation(product.token!!, LocaleKey.POLISH, blankText, TranslationSource.GPT5_MINI)
        jobPublisher.runJobs(shouldRunJobs = false)
        jobPublisher.takePublishedJobs<CatalogsWriteOnDemandTranslationJob>()

        publishAmazonTranslation(product.token!!, LocaleKey.POLISH)
        jobPublisher.processJobsOfType<CatalogsWriteOnDemandTranslationJob>()
        jobPublisher.takePublishedJobs<CatalogsWriteOnDemandTranslationJob>()
        jobPublisher.processJobsOfType<CatalogsOnDemandTranslationRefinementJob>()
        jobPublisher.processJobsOfType<CatalogsWriteOnDemandTranslationJob>()

        assertThat(descriptionTranslation(LocaleKey.POLISH)).isEqualTo(
            Translation(text = GPT_TRANSLATION, state = Translation.State.TRANSLATED, source = TranslationSource.GPT5_MINI),
        )
        assertWriteBack(WriteBackOutcome.WRITTEN, TranslationSource.AMAZON)
        assertWriteBack(WriteBackOutcome.WRITTEN, TranslationSource.GPT5_MINI, count = 2)
        assertThat(gptTranslationHandler.requests).containsExactly(longEnglishDescription)
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `does not enqueue the refinement when Amazon is rejected over a current GPT translation`() {
        val product = buildProduct()
        publishTranslation(product.token!!, LocaleKey.POLISH, "Starsze tłumaczenie GPT.", TranslationSource.GPT5_MINI)

        publishAmazonTranslation(product.token!!, LocaleKey.POLISH)

        assertThat(descriptionTranslation(LocaleKey.POLISH)?.source).isEqualTo(TranslationSource.GPT5_MINI)
        assertWriteBack(WriteBackOutcome.SKIPPED_AMAZON_OVER_GPT, TranslationSource.AMAZON)
        assertThat(jobPublisher.publishedJobs<CatalogsOnDemandTranslationRefinementJob>()).isEmpty()
        assertThat(gptTranslationHandler.requests).isEmpty()
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `drops the refinement without calling GPT when the source was edited after the Amazon write`() {
        val product = buildProduct()
        jobPublisher.runJobs(shouldRunJobs = false)
        publishAmazonTranslation(product.token!!, LocaleKey.POLISH)
        jobPublisher.processJobsOfType<CatalogsWriteOnDemandTranslationJob>()
        assertThat(jobPublisher.publishedJobs<CatalogsOnDemandTranslationRefinementJob>()).hasSize(1)
        editDescription("An edited description.")

        jobPublisher.processJobsOfType<CatalogsOnDemandTranslationRefinementJob>()

        assertThat(gptTranslationHandler.requests).isEmpty()
        assertThat(descriptionTranslation(LocaleKey.POLISH)?.text).isEqualTo(AMAZON_TRANSLATION)
        assertRefinementOutcome(TranslationRefinementOutcome.SKIPPED_SOURCE_CHANGED)
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `keeps the Amazon translation and retries when GPT fails`() {
        val product = buildProduct()
        gptTranslationHandler.exceptionToThrow = IllegalStateException("Portkey unavailable")

        publishAmazonTranslation(product.token!!, LocaleKey.POLISH)

        assertThat(descriptionTranslation(LocaleKey.POLISH)?.text).isEqualTo(AMAZON_TRANSLATION)
        assertThat(descriptionTranslation(LocaleKey.POLISH)?.source).isEqualTo(TranslationSource.AMAZON)
        assertRefinementOutcome(TranslationRefinementOutcome.FAILED)
        assertOnlyRefinementRetriesLogged()
    }

    @Test
    fun `fails the refinement job with a retry so the queue backs off when GPT fails`() {
        val product = buildProduct()
        gptTranslationHandler.exceptionToThrow = IllegalStateException("Portkey unavailable")

        val jobRun = refinementJobHandler.handle(
            CatalogsOnDemandTranslationRefinementJob(
                field = LocalizableField.PRODUCTS__DESCRIPTION,
                entityToken = product.token!!.toToken<PRODUCT>(),
                sourceLocaleKey = LocaleKey.ENGLISH,
                targetLocaleKey = LocaleKey.POLISH,
                sourceHash = TranslationSourceHash.of(longEnglishDescription),
            ),
        )

        assertThat(jobRun.state).isEqualTo(RunState.RETRY)
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `records a repeat and still calls GPT when a second refinement shares the key`() {
        val product = buildProduct()
        jobPublisher.runJobs(shouldRunJobs = false)
        publishAmazonTranslation(product.token!!, LocaleKey.POLISH)
        publishAmazonTranslation(product.token!!, LocaleKey.POLISH)
        jobPublisher.processJobsOfType<CatalogsWriteOnDemandTranslationJob>()
        jobPublisher.takePublishedJobs<CatalogsWriteOnDemandTranslationJob>()
        assertThat(jobPublisher.publishedJobs<CatalogsOnDemandTranslationRefinementJob>()).hasSize(2)

        jobPublisher.processJobsOfType<CatalogsOnDemandTranslationRefinementJob>()

        assertThat(gptTranslationHandler.requests).hasSize(2)
        assertRepeatAttempts(1)
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `counts the retry of a failed refinement as a repeat`() {
        val product = buildProduct()
        gptTranslationHandler.exceptionToThrow = IllegalStateException("Portkey unavailable")
        publishAmazonTranslation(product.token!!, LocaleKey.POLISH)
        gptTranslationHandler.exceptionToThrow = null

        jobPublisher.processJobsOfType<CatalogsOnDemandTranslationRefinementJob>()

        assertThat(gptTranslationHandler.requests).hasSize(2)
        assertRepeatAttempts(1)
        assertOnlyRefinementRetriesLogged()
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `proceeds with the GPT call when the attempt marker cannot reach Redis`() {
        attemptMarkers.failing = true
        val product = buildProduct()

        publishAmazonTranslation(product.token!!, LocaleKey.POLISH)

        assertThat(attemptMarkers.failedCalls).isEqualTo(1)
        assertThat(gptTranslationHandler.requests).hasSize(1)
        assertThat(descriptionTranslation(LocaleKey.POLISH)?.text).isEqualTo(GPT_TRANSLATION)
        assertRefinementOutcome(TranslationRefinementOutcome.TRANSLATED)
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `does not store an empty GPT translation`() {
        val product = buildProduct()
        gptTranslationHandler.translation = " "

        publishAmazonTranslation(product.token!!, LocaleKey.POLISH)

        assertThat(descriptionTranslation(LocaleKey.POLISH)?.text).isEqualTo(AMAZON_TRANSLATION)
        assertRefinementOutcome(TranslationRefinementOutcome.FAILED)
        assertOnlyRefinementRetriesLogged()
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `refines the Amazon write that had to create the target locale row first`() {
        settingsMutator.writeSingleValue(
            setting = LocalizationSetting.PENDING_LOCALES,
            value = setOf(LocaleKey.ENGLISH),
        )
        val product = buildProduct()
        assertThat(descriptionTranslation(LocaleKey.POLISH)).isNull()

        publishAmazonTranslation(product.token!!, LocaleKey.POLISH)

        assertThat(gptTranslationHandler.requests).containsExactly(longEnglishDescription)
        assertThat(descriptionTranslation(LocaleKey.POLISH)).isEqualTo(
            Translation(text = GPT_TRANSLATION, state = Translation.State.TRANSLATED, source = TranslationSource.GPT5_MINI),
        )
        assertWriteBack(WriteBackOutcome.WRITTEN_AFTER_CREATING_LOCALE_ROW, TranslationSource.AMAZON)
        assertWriteBack(WriteBackOutcome.WRITTEN, TranslationSource.GPT5_MINI)
        assertRefinementOutcome(TranslationRefinementOutcome.TRANSLATED)
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `never enqueues the refinement for a locale without the GPT leg`() {
        val product = buildProduct()

        publishAmazonTranslation(product.token!!, LocaleKey.FRENCH)
        publishAmazonTranslation(product.token!!, LocaleKey.GERMAN)

        assertThat(jobPublisher.publishedJobs<CatalogsOnDemandTranslationRefinementJob>()).isEmpty()
        assertThat(gptTranslationHandler.requests).isEmpty()
        assertThat(descriptionTranslation(LocaleKey.FRENCH)?.source).isEqualTo(TranslationSource.AMAZON)
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `does not enqueue the refinement when the setting is off`() {
        settingsMutator.writeSingleValue(LocalizationSetting.ON_DEMAND_DESCRIPTION_TWO_STEP_LOCALES, setOf())
        val product = buildProduct()

        publishAmazonTranslation(product.token!!, LocaleKey.POLISH)

        assertThat(jobPublisher.publishedJobs<CatalogsOnDemandTranslationRefinementJob>()).isEmpty()
        assertThat(descriptionTranslation(LocaleKey.POLISH)?.source).isEqualTo(TranslationSource.AMAZON)
    }

    private fun assertWriteBack(outcome: WriteBackOutcome, translationSource: TranslationSource, count: Int = 1) {
        assertThatMetric(OnDemandTranslationWriteBackMetric)
            .withLabels(
                WriteBackLabels.OUTCOME withValue outcome,
                WriteBackLabels.TARGET_LANGUAGE withValue LocaleKey.POLISH.language,
                WriteBackLabels.TRANSLATION_SOURCE withValue translationSource,
            )
            .hasCountOf(count)
    }

    private fun assertRepeatAttempts(count: Int) {
        assertThatMetric(OnDemandTranslationRefinementRepeatMetric)
            .withLabels(
                RepeatLabels.SOURCE_LANGUAGE withValue LocaleKey.ENGLISH.language,
                RepeatLabels.TARGET_LANGUAGE withValue LocaleKey.POLISH.language,
            )
            .hasCountOf(count)
    }

    private fun assertRefinementOutcome(outcome: TranslationRefinementOutcome) {
        assertThatMetric(OnDemandTranslationRefinementMetric)
            .withLabels(
                TranslationRefinementLabels.OUTCOME withValue outcome,
                TranslationRefinementLabels.TARGET_LANGUAGE withValue LocaleKey.POLISH.language,
            )
            .hasCountOf(1)
    }

    private fun assertOnlyRefinementRetriesLogged() {
        assertThat(TestErrorAppender.takeEntries())
            .isNotEmpty()
            .allSatisfy { assertThat(it.message).contains("job.state=RETRY", "On-demand refinement failed") }
    }

    private fun buildProduct(): Product = productBuilderProvider.get()
        .setName("Soy candle")
        .setDescription(longEnglishDescription)
        .setLocaleKey(LocaleKey.ENGLISH)
        .build(brand)

    private fun editDescription(description: String) {
        transactor.callPrimary { session ->
            val product = findProduct(session)
            product.setDescription(session, description, LocaleKey.ENGLISH)
            session.update(product)
        }
    }

    private fun setPolishDescriptionState(state: Translation.State) {
        transactor.callPrimary { session ->
            val translation = findProduct(session).getDataForLocale(LocaleKey.POLISH)!!.descriptionTranslation!!
            translation.state = state
            session.update(translation)
        }
    }

    private fun polishDynamoWrites(): List<WriteTranslationForLocaleRequestItem> =
        translatorClient.writeTranslationForLocaleProtoRequests
            .flatMap { it.requestItems }
            .filter { it.locale == LocaleKey.POLISH.toProto() }

    private fun descriptionTranslation(localeKey: LocaleKey): Translation? = transactor.callPrimaryReadOnly { session ->
        findProduct(session).getDataForLocale(localeKey)?.descriptionTranslation?.toTranslation()
    }

    private fun publishAmazonTranslation(
        productTokenId: String,
        targetLocaleKey: LocaleKey,
        translation: String = AMAZON_TRANSLATION,
    ) {
        publishTranslation(productTokenId, targetLocaleKey, translation, TranslationSource.AMAZON)
    }

    private fun publishTranslation(
        productTokenId: String,
        targetLocaleKey: LocaleKey,
        translation: String,
        translationSource: TranslationSource,
    ) {
        serviceEventFixture.createEvent(ON_DEMAND_TRANSLATION_RESULT, productTokenId) {
            OnDemandTranslationProducedEvent(
                field = LocalizableField.PRODUCTS__DESCRIPTION,
                entityToken = productTokenId.toToken<PRODUCT>(),
                sourceLocaleKey = LocaleKey.ENGLISH,
                targetLocaleKey = targetLocaleKey,
                sourceHash = TranslationSourceHash.of(longEnglishDescription),
                translation = translation,
                translationSource = translationSource,
            )
        }
    }

    private fun findProduct(session: ReadSession): DbCatalogProduct {
        return session.createYawnCriteria(DbCatalogProductTable) { product ->
            addEq(product.brandToken, brand.token)
        }.list().single()
    }
}

@Singleton
internal class FailableAttemptMarkers @Inject constructor(
    private val delegate: RedisOnDemandTranslationRefinementAttemptMarkers,
) : OnDemandTranslationRefinementAttemptMarkers, ResettableFake {
    @Volatile
    var failing = false

    private val failedCallCount = AtomicInteger()

    val failedCalls: Int
        get() = failedCallCount.get()

    override fun markAndCheckRepeat(job: CatalogsOnDemandTranslationRefinementJob): Boolean {
        if (failing) {
            failedCallCount.incrementAndGet()
            error("Redis unavailable")
        }
        return delegate.markAndCheckRepeat(job)
    }

    override fun reset() {
        failing = false
        failedCallCount.set(0)
    }
}
