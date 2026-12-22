package com.faire.catalogs.localization

import com.faire.api.isBadRequest
import com.faire.brand.upsertBrandCatalogLocaleKey
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.localization.service.ProductTranslationOverrideManager
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.persistence.translations.entities.DbCatalogTranslation
import com.faire.catalogs.test.test_scenario.BrandWithProductTestScenario
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.localization.InternalTranslationOverride
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.localization.LocaleKey
import com.faire.localization.LocaleKey.Companion.FRENCH
import com.faire.localization.LocaleKey.Companion.SPANISH
import com.faire.localization.LocalizableField
import com.faire.localization.LocalizableField.PRODUCTS__DESCRIPTION
import com.faire.localization.LocalizableField.PRODUCTS__NAME
import com.faire.localization.LocalizableStringId
import com.faire.localization.Translation
import com.faire.localization.Translation.State.PENDING
import com.faire.localization.Translation.State.TRANSLATED
import com.faire.localization.TranslationSource
import com.faire.localization.TranslationSource.OVERRIDE
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.data.Product
import com.faire.proto.data.Product.TranslatableField.DESCRIPTION
import com.faire.proto.data.Product.TranslatableField.NAME
import com.faire.proto.data.Product.TranslatableField.SHORT_DESCRIPTION
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.LocalizationSetting.DEFAULT_MACHINE_TRANSLATION_SOURCE
import com.faire.settings.LocalizationSetting.ON_DEMAND_DESCRIPTION_LOCALES
import com.faire.settings.Settings
import com.faire.settings.SettingsMutator
import com.faire.translator.client.jobs.LocalizationOverrideRemoveJob
import com.faire.translator.client.jobs.LocalizationTranslationSetJob
import com.faire.translator.client.jobs.RequestMachineTranslationJob
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.UUID

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogProductTranslationOverrideManagerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var translationOverrideManager: ProductTranslationOverrideManager

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testScenarioFactory: BrandWithProductTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var settings: Settings

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var brand: BrandEvent
    private lateinit var product: Product
    private lateinit var productToken: Token<PRODUCT>

    @BeforeEach
    fun setUp() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brand = testScenario.brand
        product = testScenario.product
        productToken = product.token!!.toToken()
        jobPublisher.clearAllJobs()
    }

    @Test
    fun `should override the translation correctly`() {
        // should throw if the locale is not supported for the brand
        assertThatThrownBy {
            transactor.callPrimary { session ->
                val dbProduct = ProductQueries.findByToken(session, productToken)
                translationOverrideManager.overrideTranslations(
                    session = session,
                    dbLocalizableEntity = dbProduct,
                    translationOverrides = listOf(
                        InternalTranslationOverride(NAME.name, "fr-name-1", FRENCH),
                    ),
                )
            }
        }.isBadRequest("Translation overrides must only be for catalog locales")

        serviceEventFixture.upsertBrandCatalogLocaleKey(
            brandToken = brand.token,
            localeKey = FRENCH,
            active = true,
        )

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            translationOverrideManager.overrideTranslations(
                session = session,
                dbLocalizableEntity = dbProduct,
                translationOverrides = listOf(
                    InternalTranslationOverride(NAME.name, "fr-name-1", FRENCH),
                    InternalTranslationOverride(DESCRIPTION.name, "fr-desc-1", FRENCH),
                    InternalTranslationOverride(SHORT_DESCRIPTION.name, "fr-short-desc-1", FRENCH),
                ),
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val localizedData = ProductQueries.findByToken(session, productToken)
                .localizedData
                .single { it.localeKey == FRENCH }
            assertOverrideWithValue(
                session = session,
                dbTranslation = localizedData.nameTranslation,
                value = "fr-name-1",
            )
            assertOverrideWithValue(
                session = session,
                dbTranslation = localizedData.descriptionTranslation!!,
                value = "fr-desc-1",
            )
            assertOverrideWithValue(
                session = session,
                dbTranslation = localizedData.shortDescriptionTranslation!!,
                value = "fr-short-desc-1",
            )
        }
    }

    @Test
    fun `setting a new override publishes a set job`() {
        activateFrenchLocale()

        val expected = overrideAndCapture(
            InternalTranslationOverride(NAME.name, "fr-name-1", FRENCH),
        )

        val setJobs = jobPublisher.takePublishedJobs<LocalizationTranslationSetJob>()
        assertThat(setJobs).hasSize(1)
        val job = setJobs.single()
        assertThat(job.rootEntityId).isEqualTo(productToken.id)
        assertThat(job.entries).hasSize(1)
        val entry = job.entries.single()
        assertThat(entry.localizableStringId)
            .isEqualTo(LocalizableStringId(productToken.id, PRODUCTS__NAME, expected.nameStringId))
        assertThat(entry.locale).isEqualTo(FRENCH)
        assertThat(entry.text).isEqualTo("fr-name-1")
        assertThat(entry.version).isEqualTo(expected.version)

        assertThat(jobPublisher.takePublishedJobs<LocalizationOverrideRemoveJob>()).isEmpty()
    }

    @Test
    fun `replacing an existing override publishes a single set job`() {
        activateFrenchLocale()

        overrideAndCapture(InternalTranslationOverride(NAME.name, "fr-name-1", FRENCH))
        jobPublisher.clearAllJobs()

        overrideAndCapture(InternalTranslationOverride(NAME.name, "fr-name-2", FRENCH))

        val setJobs = jobPublisher.takePublishedJobs<LocalizationTranslationSetJob>()
        assertThat(setJobs).hasSize(1)
        assertThat(setJobs.single().entries).singleElement()
            .satisfies({ entry ->
                assertThat(entry.localizableStringId.field).isEqualTo(PRODUCTS__NAME)
                assertThat(entry.text).isEqualTo("fr-name-2")
            })

        assertThat(jobPublisher.takePublishedJobs<LocalizationOverrideRemoveJob>()).isEmpty()
    }

    @Test
    fun `clearing an existing override publishes a remove job`() {
        activateFrenchLocale()

        val expected = overrideAndCapture(InternalTranslationOverride(NAME.name, "fr-name-1", FRENCH))
        jobPublisher.clearAllJobs()

        overrideAndCapture(
            InternalTranslationOverride(NAME.name, null, FRENCH),
        )

        val removeJobs = jobPublisher.takePublishedJobs<LocalizationOverrideRemoveJob>()
        assertThat(removeJobs).hasSize(1)
        val job = removeJobs.single()
        assertThat(job.rootEntityId).isEqualTo(productToken.id)
        assertThat(job.entries).hasSize(1)
        val entry = job.entries.single()
        assertThat(entry.localizableStringId)
            .isEqualTo(LocalizableStringId(productToken.id, PRODUCTS__NAME, expected.nameStringId))
        assertThat(entry.locale).isEqualTo(FRENCH)

        assertThat(jobPublisher.takePublishedJobs<LocalizationTranslationSetJob>()).isEmpty()
    }

    @Test
    fun `clearing a never-overridden field publishes no remove job`() {
        activateFrenchLocale()

        overrideAndCapture(
            InternalTranslationOverride(NAME.name, null, FRENCH),
        )

        assertThat(jobPublisher.takePublishedJobs<LocalizationOverrideRemoveJob>()).isEmpty()
        assertThat(jobPublisher.takePublishedJobs<LocalizationTranslationSetJob>()).isEmpty()
    }

    @Test
    fun `an empty string with no existing override publishes neither a set nor a remove job`() {
        activateFrenchLocale()

        overrideAndCapture(
            InternalTranslationOverride(NAME.name, "", FRENCH),
        )

        assertThat(jobPublisher.takePublishedJobs<LocalizationTranslationSetJob>()).isEmpty()
        assertThat(jobPublisher.takePublishedJobs<LocalizationOverrideRemoveJob>()).isEmpty()
    }

    @Test
    fun `a blank value with no existing override publishes neither a set nor a remove job`() {
        activateFrenchLocale()

        overrideAndCapture(
            InternalTranslationOverride(NAME.name, "   ", FRENCH),
        )

        assertThat(jobPublisher.takePublishedJobs<LocalizationTranslationSetJob>()).isEmpty()
        assertThat(jobPublisher.takePublishedJobs<LocalizationOverrideRemoveJob>()).isEmpty()

        transactor.callPrimaryReadOnly { session ->
            val localizedData = ProductQueries.findByToken(session, productToken)
                .localizedData
                .single { it.localeKey == FRENCH }
            assertThat(localizedData.nameTranslation.source).isNotEqualTo(OVERRIDE)
        }
    }

    @Test
    fun `an empty string with an existing CRDB override publishes only a remove job`() {
        activateFrenchLocale()

        val expected = overrideAndCapture(InternalTranslationOverride(NAME.name, "fr-name-1", FRENCH))
        jobPublisher.clearAllJobs()

        overrideAndCapture(
            InternalTranslationOverride(NAME.name, "", FRENCH),
        )

        val removeJobs = jobPublisher.takePublishedJobs<LocalizationOverrideRemoveJob>()
        assertThat(removeJobs).hasSize(1)
        val entry = removeJobs.single().entries.single()
        assertThat(entry.localizableStringId)
            .isEqualTo(LocalizableStringId(productToken.id, PRODUCTS__NAME, expected.nameStringId))
        assertThat(entry.locale).isEqualTo(FRENCH)

        assertThat(jobPublisher.takePublishedJobs<LocalizationTranslationSetJob>()).isEmpty()
    }

    @Test
    fun `a mixed batch publishes both a set and a remove job`() {
        activateFrenchLocale()

        overrideAndCapture(InternalTranslationOverride(DESCRIPTION.name, "fr-desc-1", FRENCH))
        jobPublisher.clearAllJobs()

        overrideAndCapture(
            InternalTranslationOverride(NAME.name, "fr-name-1", FRENCH),
            InternalTranslationOverride(DESCRIPTION.name, null, FRENCH),
        )

        val setJobs = jobPublisher.takePublishedJobs<LocalizationTranslationSetJob>()
        assertThat(setJobs).hasSize(1)
        assertThat(setJobs.single().entries).singleElement()
            .satisfies({ entry ->
                assertThat(entry.localizableStringId.field).isEqualTo(PRODUCTS__NAME)
                assertThat(entry.text).isEqualTo("fr-name-1")
            })

        val removeJobs = jobPublisher.takePublishedJobs<LocalizationOverrideRemoveJob>()
        assertThat(removeJobs).hasSize(1)
        assertThat(removeJobs.single().entries).singleElement()
            .satisfies({ entry ->
                assertThat(entry.localizableStringId.field).isEqualTo(PRODUCTS__DESCRIPTION)
            })
    }

    @Test
    fun `overriding the name in a locale without localized data requests machine translation for the description`() {
        activateSpanishLocale()
        assertNoLocalizedData(SPANISH)

        overrideAndCapture(InternalTranslationOverride(NAME.name, "es-name-1", SPANISH))

        val descriptionTranslationId = transactor.callPrimaryReadOnly { session ->
            val localizedData = ProductQueries.findByToken(session, productToken)
                .localizedData
                .single { it.localeKey == SPANISH }
            assertOverrideWithValue(session, localizedData.nameTranslation, "es-name-1")
            assertThat(localizedData.shortDescriptionTranslation).isNull()

            val descriptionTranslation = localizedData.descriptionTranslation!!
            assertThat(descriptionTranslation.text).isEqualTo(product.description)
            assertThat(descriptionTranslation.source).isEqualTo(settings.get(DEFAULT_MACHINE_TRANSLATION_SOURCE))
            assertThat(descriptionTranslation.state).isEqualTo(PENDING)
            descriptionTranslation.id
        }

        assertThat(jobPublisher.takePublishedJobs<RequestMachineTranslationJob>().flatMap { it.translationsToRequest })
            .singleElement()
            .satisfies({ translationToRequest ->
                assertThat(translationToRequest.translationId).isEqualTo(descriptionTranslationId)
                assertThat(translationToRequest.targetLocaleKey).isEqualTo(SPANISH)
            })
    }

    @Test
    fun `overriding one field in a locale without localized data sends every override in that locale to Dynamo`() {
        activateSpanishLocale()
        assertNoLocalizedData(SPANISH)

        overrideAndCapture(InternalTranslationOverride(NAME.name, "es-name-1", SPANISH))

        val spanishTranslations = transactor.callPrimaryReadOnly { session ->
            ProductQueries.findByToken(session, productToken)
                .getDataForLocale(SPANISH)!!
                .getTranslations()
                .map { translation ->
                    LocaleTranslation(
                        field = LocalizableField.valueOf(
                            "${translation.localizableEntityTableName}__${translation.localizableEntityColumnName}"
                                .uppercase(),
                        ),
                        text = translation.text,
                        source = translation.source,
                        state = translation.state,
                    )
                }
        }
        val crdbOverrides = spanishTranslations.filter { it.source == OVERRIDE }.map { it.field to it.text }
        val dynamoSets = jobPublisher.takePublishedJobs<LocalizationTranslationSetJob>()
            .flatMap { it.entries }
            .map { it.localizableStringId.field to it.text }

        assertThat(dynamoSets).containsExactlyInAnyOrderElementsOf(crdbOverrides)
        assertThat(crdbOverrides).containsExactly(PRODUCTS__NAME to "es-name-1")
        assertThat(spanishTranslations.filter { it.source != OVERRIDE })
            .isNotEmpty()
            .allSatisfy({ translation -> assertThat(translation.state).isEqualTo(PENDING) })
    }

    @Test
    fun `overriding the name in a new on-demand locale leaves the description untranslated`() {
        activateSpanishLocale()
        assertNoLocalizedData(SPANISH)
        settingsMutator.writeSingleValue(ON_DEMAND_DESCRIPTION_LOCALES, setOf(SPANISH.toLocaleId()))

        overrideAndCapture(
            InternalTranslationOverride(NAME.name, "es-name-1", SPANISH),
            InternalTranslationOverride(DESCRIPTION.name, "", SPANISH),
        )

        transactor.callPrimaryReadOnly { session ->
            val localizedData = ProductQueries.findByToken(session, productToken)
                .localizedData
                .single { it.localeKey == SPANISH }
            assertOverrideWithValue(session, localizedData.nameTranslation, "es-name-1")
            assertThat(localizedData.descriptionTranslation).isNull()
        }
        assertThat(jobPublisher.takePublishedJobs<RequestMachineTranslationJob>()).isEmpty()
    }

    private data class CapturedOverride(
        val version: Long,
        val nameStringId: UUID,
    )

    private data class LocaleTranslation(
        val field: LocalizableField,
        val text: String,
        val source: TranslationSource,
        val state: Translation.State,
    )

    private fun overrideAndCapture(
        vararg overrides: InternalTranslationOverride,
    ): CapturedOverride {
        return transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            val captured = CapturedOverride(
                version = dbProduct.version,
                nameStringId = dbProduct.nameLocalizableStringId!!.value,
            )
            translationOverrideManager.overrideTranslations(
                session = session,
                dbLocalizableEntity = dbProduct,
                translationOverrides = overrides.toList(),
            )
            captured
        }
    }

    private fun activateFrenchLocale() {
        serviceEventFixture.upsertBrandCatalogLocaleKey(
            brandToken = brand.token,
            localeKey = FRENCH,
            active = true,
        )
    }

    private fun activateSpanishLocale() {
        serviceEventFixture.upsertBrandCatalogLocaleKey(
            brandToken = brand.token,
            localeKey = SPANISH,
            active = true,
        )
    }

    private fun assertNoLocalizedData(localeKey: LocaleKey) {
        transactor.callPrimaryReadOnly { session ->
            assertThat(ProductQueries.findByToken(session, productToken).getDataForLocale(localeKey)).isNull()
        }
    }

    private fun assertOverrideWithValue(
        session: ReadSession,
        dbTranslation: DbCatalogTranslation,
        value: String,
    ) {
        assertThat(dbTranslation.text).isEqualTo(value)
        assertThat(dbTranslation.source).isEqualTo(OVERRIDE)
        assertThat(dbTranslation.state).isEqualTo(TRANSLATED)
    }
}
