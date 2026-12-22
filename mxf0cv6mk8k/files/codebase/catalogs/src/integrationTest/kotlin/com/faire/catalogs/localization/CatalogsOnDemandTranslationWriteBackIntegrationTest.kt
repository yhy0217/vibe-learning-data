package com.faire.catalogs.localization

import com.faire.brand.upsertBrandCatalogLocaleKey
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.client.events.OnDemandTranslationProducedEvent
import com.faire.catalogs.localization.service.metrics.OnDemandTranslationWriteBackMetric
import com.faire.catalogs.localization.service.metrics.OnDemandTranslationWriteBackMetric.WriteBackOutcome
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductTable
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.ServiceEventFixture.Companion.eventIdentifier
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.TRANSLATIONS
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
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
import com.faire.settings.Settings
import com.faire.settings.SettingsMutator
import com.faire.test.RunJobs
import com.faire.translator.client.FakeTranslatorClient
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import com.faire.catalogs.localization.service.metrics.OnDemandTranslationWriteBackMetric.Labels as MetricLabels

private val ON_DEMAND_TRANSLATION_RESULT by eventIdentifier<String, OnDemandTranslationProducedEvent>()

@MiskTest(startService = true)
@TagProductArea(ProductArea.TRANSLATIONS)
@ExtendWith(TestMetricsExtension::class)
internal class CatalogsOnDemandTranslationWriteBackIntegrationTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var settings: Settings

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var translatorClient: FakeTranslatorClient

    private lateinit var brand: BrandEvent

    private val englishDescription = "A hand-poured soy candle."

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(
            setting = LocalizationSetting.SUPPORTED_LOCALES,
            value = setOf(LocaleKey.ENGLISH),
        )
        brand = brandBuilderProvider.get().build()
        serviceEventFixture.upsertBrandCatalogLocaleKey(brand.token, LocaleKey.ENGLISH, active = true)
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `writes the French description translation when the source still matches`() {
        val product = buildProduct()

        publishOnDemandTranslation(
            productTokenId = product.token!!,
            translation = "Une bougie de soja coulée à la main.",
            sourceHash = TranslationSourceHash.of(englishDescription),
        )

        val descriptionTranslation = frenchDescriptionTranslation()
        assertThat(descriptionTranslation?.text).isEqualTo("Une bougie de soja coulée à la main.")
        assertThat(descriptionTranslation?.source).isEqualTo(TranslationSource.AMAZON)
        assertThat(descriptionTranslation?.state).isEqualTo(Translation.State.TRANSLATED)
        assertWriteBackOutcome(WriteBackOutcome.WRITTEN)
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `drops the write when the source changed since the translation was produced`() {
        val product = buildProduct()

        val staleTranslation = "Une bougie de soja coulée à la main."
        publishOnDemandTranslation(
            productTokenId = product.token!!,
            translation = staleTranslation,
            sourceHash = TranslationSourceHash.of("A different, edited description."),
        )

        assertThat(frenchDescriptionTranslation()?.text).isNotEqualTo(staleTranslation)
        assertWriteBackOutcome(WriteBackOutcome.SKIPPED_SOURCE_CHANGED)
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `creates the target locale row and writes the description when the product has no localized data row`() {
        settingsMutator.writeSingleValue(
            setting = LocalizationSetting.PENDING_LOCALES,
            value = setOf(LocaleKey.ENGLISH),
        )
        settingsMutator.writeSingleValue(
            setting = LocalizationSetting.ON_DEMAND_DESCRIPTION_LOCALES,
            value = setOf(LocaleKey.FRENCH.toLocaleId()),
        )
        val product = buildProduct()
        assertThat(frenchDescriptionTranslation()).isNull()

        publishOnDemandTranslation(
            productTokenId = product.token!!,
            translation = "Une bougie de soja coulée à la main.",
            sourceHash = TranslationSourceHash.of(englishDescription),
        )

        val descriptionTranslation = frenchDescriptionTranslation()
        assertThat(descriptionTranslation?.text).isEqualTo("Une bougie de soja coulée à la main.")
        assertThat(descriptionTranslation?.source).isEqualTo(TranslationSource.AMAZON)
        assertThat(descriptionTranslation?.state).isEqualTo(Translation.State.TRANSLATED)
        assertThat(frenchNameTranslationSource())
            .isEqualTo(settings.get(LocalizationSetting.DEFAULT_MACHINE_TRANSLATION_SOURCE))
        assertWriteBackOutcome(WriteBackOutcome.WRITTEN_AFTER_CREATING_LOCALE_ROW)
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `writes the translation to Dynamo when the target locale row is created`() {
        settingsMutator.writeSingleValue(LocalizationSetting.ENABLE_DYNAMO_WRITES_IN_BATCH_MT_CALLBACK_260617, true)
        settingsMutator.writeSingleValue(
            setting = LocalizationSetting.PENDING_LOCALES,
            value = setOf(LocaleKey.ENGLISH),
        )
        settingsMutator.writeSingleValue(
            setting = LocalizationSetting.ON_DEMAND_DESCRIPTION_LOCALES,
            value = setOf(LocaleKey.FRENCH.toLocaleId()),
        )
        val product = buildProduct()
        assertThat(localeKeys()).doesNotContain(LocaleKey.FRENCH)
        translatorClient.clear()

        publishOnDemandTranslation(
            productTokenId = product.token!!,
            translation = "Une bougie de soja coulée à la main.",
            sourceHash = TranslationSourceHash.of(englishDescription),
        )

        assertThat(localeKeys()).contains(LocaleKey.FRENCH)
        val writeRequestItems = translatorClient.writeTranslationForLocaleProtoRequests.flatMap { it.requestItems }
        assertThat(writeRequestItems)
            .filteredOn { it.text == "Une bougie de soja coulée à la main." }
            .singleElement()
            .satisfies({ assertThat(it.locale).isEqualTo(LocaleKey.FRENCH.toProto()) })
        assertWriteBackOutcome(WriteBackOutcome.WRITTEN_AFTER_CREATING_LOCALE_ROW)
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `reports the skipped write when the product belongs to an E2E test brand`() {
        settingsMutator.writeSingleValue(
            setting = LocalizationSetting.PENDING_LOCALES,
            value = setOf(LocaleKey.ENGLISH),
        )
        val e2eBrand = brandBuilderProvider.get().setName("E2E Test Brand").build()
        serviceEventFixture.upsertBrandCatalogLocaleKey(e2eBrand.token, LocaleKey.ENGLISH, active = true)
        val product = buildProduct(e2eBrand)

        publishOnDemandTranslation(
            productTokenId = product.token!!,
            translation = "Une bougie de soja coulée à la main.",
            sourceHash = TranslationSourceHash.of(englishDescription),
        )

        assertThat(frenchDescriptionTranslation(e2eBrand)).isNull()
        assertWriteBackOutcome(WriteBackOutcome.SKIPPED_NO_LOCALE_ROW)
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `reports the skipped write without creating a row when the product is unpublished`() {
        settingsMutator.writeSingleValue(
            setting = LocalizationSetting.PENDING_LOCALES,
            value = setOf(LocaleKey.ENGLISH),
        )
        val product = productBuilderProvider.get()
            .setName("Soy candle")
            .setDescription(englishDescription)
            .setLocaleKey(LocaleKey.ENGLISH)
            .setLifecycleState(Product.LifecycleState.UNPUBLISHED)
            .build(brand)

        publishOnDemandTranslation(
            productTokenId = product.token!!,
            translation = "Une bougie de soja coulée à la main.",
            sourceHash = TranslationSourceHash.of(englishDescription),
        )

        assertThat(localeKeys()).doesNotContain(LocaleKey.FRENCH)
        assertWriteBackOutcome(WriteBackOutcome.SKIPPED_NO_LOCALE_ROW)
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `reports the skipped write without creating a row when machine translations are disabled`() {
        settingsMutator.writeSingleValue(
            setting = LocalizationSetting.PENDING_LOCALES,
            value = setOf(LocaleKey.ENGLISH),
        )
        val product = buildProduct()
        settingsMutator.writeSingleValue(LocalizationSetting.TRANSLATE_LOCALIZED_ENTITIES, false)

        publishOnDemandTranslation(
            productTokenId = product.token!!,
            translation = "Une bougie de soja coulée à la main.",
            sourceHash = TranslationSourceHash.of(englishDescription),
        )

        assertThat(localeKeys()).doesNotContain(LocaleKey.FRENCH)
        assertWriteBackOutcome(WriteBackOutcome.SKIPPED_NO_LOCALE_ROW)
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `also writes the translation to Dynamo when Dynamo writes are enabled`() {
        settingsMutator.writeSingleValue(LocalizationSetting.ENABLE_DYNAMO_WRITES_IN_BATCH_MT_CALLBACK_260617, true)
        val product = buildProduct()
        translatorClient.clear()

        publishOnDemandTranslation(
            productTokenId = product.token!!,
            translation = "Une bougie de soja coulée à la main.",
            sourceHash = TranslationSourceHash.of(englishDescription),
        )

        val writeRequestItems = translatorClient.writeTranslationForLocaleProtoRequests.flatMap { it.requestItems }
        assertThat(writeRequestItems)
            .filteredOn { it.text == "Une bougie de soja coulée à la main." }
            .singleElement()
            .satisfies({ assertThat(it.locale).isEqualTo(LocaleKey.FRENCH.toProto()) })
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `rejects an Amazon write over a GPT translation and counts it`() {
        val product = buildProduct()
        setFrenchDescriptionSource(TranslationSource.GPT5_MINI)
        val gptText = frenchDescriptionTranslation()?.text

        publishOnDemandTranslation(
            productTokenId = product.token!!,
            translation = "Une bougie de soja coulée à la main.",
            sourceHash = TranslationSourceHash.of(englishDescription),
            translationSource = TranslationSource.AMAZON,
        )

        val descriptionTranslation = frenchDescriptionTranslation()
        assertThat(descriptionTranslation?.text).isEqualTo(gptText)
        assertThat(descriptionTranslation?.source).isEqualTo(TranslationSource.GPT5_MINI)
        assertWriteBackOutcome(WriteBackOutcome.SKIPPED_AMAZON_OVER_GPT)
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `writes an Amazon translation over an outdated GPT translation`() {
        val product = buildProduct()
        setFrenchDescriptionSource(TranslationSource.GPT5_MINI, Translation.State.DIRTY)

        publishOnDemandTranslation(
            productTokenId = product.token!!,
            translation = "Une bougie de soja coulée à la main.",
            sourceHash = TranslationSourceHash.of(englishDescription),
            translationSource = TranslationSource.AMAZON,
        )

        val descriptionTranslation = frenchDescriptionTranslation()
        assertThat(descriptionTranslation?.text).isEqualTo("Une bougie de soja coulée à la main.")
        assertThat(descriptionTranslation?.source).isEqualTo(TranslationSource.AMAZON)
        assertThat(descriptionTranslation?.state).isEqualTo(Translation.State.TRANSLATED)
        assertWriteBackOutcome(WriteBackOutcome.WRITTEN)
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `writes a GPT translation over an Amazon translation`() {
        val product = buildProduct()
        setFrenchDescriptionSource(TranslationSource.AMAZON)

        publishOnDemandTranslation(
            productTokenId = product.token!!,
            translation = "Une bougie de soja coulée à la main.",
            sourceHash = TranslationSourceHash.of(englishDescription),
            translationSource = TranslationSource.GPT5_MINI,
        )

        val descriptionTranslation = frenchDescriptionTranslation()
        assertThat(descriptionTranslation?.text).isEqualTo("Une bougie de soja coulée à la main.")
        assertThat(descriptionTranslation?.source).isEqualTo(TranslationSource.GPT5_MINI)
        assertWriteBackOutcome(WriteBackOutcome.WRITTEN, TranslationSource.GPT5_MINI)
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `leaves user-owned descriptions untouched for Amazon and GPT writes`() {
        val product = buildProduct()
        setFrenchDescriptionSource(TranslationSource.USER)
        val userText = frenchDescriptionTranslation()?.text

        for (incomingSource in listOf(TranslationSource.AMAZON, TranslationSource.GPT5_MINI)) {
            publishOnDemandTranslation(
                productTokenId = product.token!!,
                translation = "Une bougie de soja coulée à la main $incomingSource.",
                sourceHash = TranslationSourceHash.of(englishDescription),
                translationSource = incomingSource,
            )
        }

        val descriptionTranslation = frenchDescriptionTranslation()
        assertThat(descriptionTranslation?.text).isEqualTo(userText)
        assertThat(descriptionTranslation?.source).isEqualTo(TranslationSource.USER)
        assertWriteBackOutcome(WriteBackOutcome.SKIPPED_USER_OWNED_TARGET, TranslationSource.AMAZON)
        assertWriteBackOutcome(WriteBackOutcome.SKIPPED_USER_OWNED_TARGET, TranslationSource.GPT5_MINI)
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `leaves override descriptions untouched for Amazon and GPT writes`() {
        val product = buildProduct()
        setFrenchDescriptionSource(TranslationSource.OVERRIDE)
        val overrideText = frenchDescriptionTranslation()?.text

        for (incomingSource in listOf(TranslationSource.AMAZON, TranslationSource.GPT5_MINI)) {
            publishOnDemandTranslation(
                productTokenId = product.token!!,
                translation = "Une bougie de soja coulée à la main $incomingSource.",
                sourceHash = TranslationSourceHash.of(englishDescription),
                translationSource = incomingSource,
            )
        }

        val descriptionTranslation = frenchDescriptionTranslation()
        assertThat(descriptionTranslation?.text).isEqualTo(overrideText)
        assertThat(descriptionTranslation?.source).isEqualTo(TranslationSource.OVERRIDE)
        assertWriteBackOutcome(WriteBackOutcome.SKIPPED_INELIGIBLE_TARGET_SOURCE, TranslationSource.AMAZON)
        assertWriteBackOutcome(WriteBackOutcome.SKIPPED_INELIGIBLE_TARGET_SOURCE, TranslationSource.GPT5_MINI)
    }

    private fun setFrenchDescriptionSource(
        source: TranslationSource,
        state: Translation.State = Translation.State.TRANSLATED,
    ) {
        transactor.callPrimary { session ->
            val translation = findProduct(session).getDataForLocale(LocaleKey.FRENCH)!!.descriptionTranslation!!
            translation.source = source
            translation.state = state
            session.update(translation)
        }
    }

    private fun assertWriteBackOutcome(
        outcome: WriteBackOutcome,
        translationSource: TranslationSource = TranslationSource.AMAZON,
    ) {
        assertThatMetric(OnDemandTranslationWriteBackMetric)
            .withLabels(
                MetricLabels.OUTCOME withValue outcome,
                MetricLabels.TARGET_LANGUAGE withValue LocaleKey.FRENCH.language,
                MetricLabels.TRANSLATION_SOURCE withValue translationSource,
            )
            .hasCountOf(1)
    }

    private fun buildProduct(productBrand: BrandEvent = brand) = productBuilderProvider.get()
        .setName("Soy candle")
        .setDescription(englishDescription)
        .setLocaleKey(LocaleKey.ENGLISH)
        .build(productBrand)

    private fun frenchDescriptionTranslation(productBrand: BrandEvent = brand) =
        transactor.callPrimaryReadOnly { session ->
            findProduct(session, productBrand).localizedData
                .firstOrNull { it.localeKey == LocaleKey.FRENCH }
                ?.descriptionTranslation
                ?.toTranslation()
        }

    private fun localeKeys(): List<LocaleKey> = transactor.callPrimaryReadOnly { session ->
        findProduct(session).localizedData.map { it.localeKey }
    }

    private fun frenchNameTranslationSource(): TranslationSource? = transactor.callPrimaryReadOnly { session ->
        findProduct(session).getDataForLocale(LocaleKey.FRENCH)?.nameTranslation?.source
    }

    private fun publishOnDemandTranslation(
        productTokenId: String,
        translation: String,
        sourceHash: String,
        translationSource: TranslationSource = TranslationSource.AMAZON,
    ) {
        serviceEventFixture.createEvent(ON_DEMAND_TRANSLATION_RESULT, productTokenId) {
            OnDemandTranslationProducedEvent(
                field = LocalizableField.PRODUCTS__DESCRIPTION,
                entityToken = productTokenId.toToken<PRODUCT>(),
                sourceLocaleKey = LocaleKey.ENGLISH,
                targetLocaleKey = LocaleKey.FRENCH,
                sourceHash = sourceHash,
                translation = translation,
                translationSource = translationSource,
            )
        }
    }

    private fun findProduct(session: ReadSession, productBrand: BrandEvent = brand): DbCatalogProduct {
        return session.createYawnCriteria(DbCatalogProductTable) { product ->
            addEq(product.brandToken, productBrand.token)
        }.list().single()
    }
}
