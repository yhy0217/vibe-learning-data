package com.faire.catalogs.localization

import app.cash.backfila.embedded.Backfila
import com.faire.backfila.client.runBackfill
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.localization.backfill.CatalogsFixStuckTranslationsBackfill
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.persistence.translations.entities.DbCatalogTranslation
import com.faire.catalogs.persistence.translations.queries.CatalogTranslationQueries
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.localization.LocaleKey
import com.faire.localization.Translation
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.scenario.TestScenario
import com.faire.scenario.TestScenarioFactory
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.LocalizationSetting
import com.faire.settings.SettingsMutator
import com.faire.test.RunJobs
import com.faire.translator.client.backfill.AbstractFixStuckTranslationsBackfill
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import okio.ByteString.Companion.encodeUtf8
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.TRANSLATIONS)
internal class CatalogsFixStuckTranslationsBackfillFilterTest {
    @MiskTestModule
    val module = TestCatalogsAppModule

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var scenarioFactory: FilterScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    private lateinit var danishTranslationId: Id<DbCatalogTranslation>
    private lateinit var frenchTranslationId: Id<DbCatalogTranslation>

    @BeforeEach
    fun setup() {
        val scenario = testScenarioRunner.setup(scenarioFactory)
        danishTranslationId = scenario.danishTranslationId
        frenchTranslationId = scenario.frenchTranslationId
    }

    @Test
    @RunJobs
    fun `should only include entities in includeTableNames`() {
        clock.advance(AbstractFixStuckTranslationsBackfill.DEFAULT_MINIMUM_TIME_STUCK.toMillis())
        backfila.runBackfill<CatalogsFixStuckTranslationsBackfill>(
            // Do not include products here.
            parameters = mapOf(
                AbstractFixStuckTranslationsBackfill.PARAM_INCLUDE_TABLES to
                    "brands,product_variation_map_entries".encodeUtf8(),
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            assertThat(CatalogTranslationQueries.findById(session, danishTranslationId).state).isEqualTo(Translation.State.PENDING)
        }

        backfila.runBackfill<CatalogsFixStuckTranslationsBackfill>(
            // Include products table here.
            parameters = mapOf(AbstractFixStuckTranslationsBackfill.PARAM_INCLUDE_TABLES to "brands,products".encodeUtf8()),
        )

        transactor.callPrimaryReadOnly { session ->
            assertThat(CatalogTranslationQueries.findById(session, danishTranslationId).state).isEqualTo(Translation.State.TRANSLATED)
        }
    }

    @Test
    @RunJobs
    fun `should not include entities in excludeTableNames`() {
        clock.advance(AbstractFixStuckTranslationsBackfill.DEFAULT_MINIMUM_TIME_STUCK.toMillis())
        backfila.runBackfill<CatalogsFixStuckTranslationsBackfill>(
            // Exclude products here.
            parameters = mapOf(AbstractFixStuckTranslationsBackfill.PARAM_EXCLUDE_TABLES to "products".encodeUtf8()),
        )

        transactor.callPrimaryReadOnly { session ->
            assertThat(CatalogTranslationQueries.findById(session, danishTranslationId).state).isEqualTo(Translation.State.PENDING)
        }

        backfila.runBackfill<CatalogsFixStuckTranslationsBackfill>(
            // Do not exclude products table here.
            parameters = mapOf(AbstractFixStuckTranslationsBackfill.PARAM_EXCLUDE_TABLES to "brands".encodeUtf8()),
        )

        transactor.callPrimaryReadOnly { session ->
            assertThat(CatalogTranslationQueries.findById(session, danishTranslationId).state).isEqualTo(Translation.State.TRANSLATED)
        }
    }

    @Test
    @RunJobs
    fun `should only include the specified locale Ids`() {
        clock.advance(AbstractFixStuckTranslationsBackfill.DEFAULT_MINIMUM_TIME_STUCK.toMillis())
        backfila.runBackfill<CatalogsFixStuckTranslationsBackfill>(
            // Do not include Danish.
            parameters = mapOf(AbstractFixStuckTranslationsBackfill.PARAM_LOCALE_IDS to "fr_FR".encodeUtf8()),
        )

        transactor.callPrimaryReadOnly { session ->
            assertThat(CatalogTranslationQueries.findById(session, danishTranslationId).state).isEqualTo(Translation.State.PENDING)
            assertThat(CatalogTranslationQueries.findById(session, frenchTranslationId).state).isEqualTo(Translation.State.TRANSLATED)
        }

        backfila.runBackfill<CatalogsFixStuckTranslationsBackfill>(
            // Include Danish.
            parameters = mapOf(AbstractFixStuckTranslationsBackfill.PARAM_LOCALE_IDS to "da_DK".encodeUtf8()),
        )

        transactor.callPrimaryReadOnly { session ->
            assertThat(CatalogTranslationQueries.findById(session, danishTranslationId).state).isEqualTo(Translation.State.TRANSLATED)
        }
    }

    private data class FilterScenario(
        val danishTranslationId: Id<DbCatalogTranslation>,
        val frenchTranslationId: Id<DbCatalogTranslation>,
    ) : TestScenario {
        @Singleton
        class Factory @Inject private constructor(
            private val brandBuilderProvider: Provider<BrandBuilder>,
            private val productBuilderProvider: Provider<ProductBuilder>,
            private val settingsMutator: SettingsMutator,
            private val transactor: Transactor,
        ) : TestScenarioFactory<FilterScenario>() {
            @RunJobs
            override fun create(): FilterScenario {
                settingsMutator.writeSingleValue(LocalizationSetting.ENABLE_LOCALIZATION_BACKFILL, true)
                settingsMutator.writeSingleValue(
                    LocalizationSetting.PENDING_LOCALES,
                    setOf(LocaleKey.DANISH, LocaleKey.ENGLISH, LocaleKey.FRENCH),
                )
                val brand = brandBuilderProvider.get().build()
                val product = productBuilderProvider.get().build(brand)
                return transactor.callPrimary { session ->
                    val dbProduct = ProductQueries.findByToken(session, product.token!!)
                    val danish = dbProduct.localizedData.single { it.localeKey == LocaleKey.DANISH }.nameTranslation
                    danish.state = Translation.State.PENDING
                    val french = dbProduct.localizedData.single { it.localeKey == LocaleKey.FRENCH }.nameTranslation
                    french.state = Translation.State.PENDING
                    FilterScenario(
                        danishTranslationId = danish.id,
                        frenchTranslationId = french.id,
                    )
                }
            }
        }
    }
}
