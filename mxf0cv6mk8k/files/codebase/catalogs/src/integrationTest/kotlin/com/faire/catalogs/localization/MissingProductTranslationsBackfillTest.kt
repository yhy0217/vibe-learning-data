package com.faire.catalogs.localization

import app.cash.backfila.embedded.Backfila
import com.faire.backfila.client.runBackfill
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.localization.backfill.MissingProductTranslationsBackfill
import com.faire.catalogs.persistence.entities.DbCatalogProduct_DbLocalizedDataTable
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.TRANSLATIONS
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.localization.Translation.State.TRANSLATED
import com.faire.persistence.DeletePublishableEntityQueryInterceptor
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.languages.Language
import com.faire.settings.LocalizationSetting
import com.faire.settings.SettingsMutator
import com.faire.test.RunJobs
import com.faire.translator.client.FakeTranslatorClient
import com.faire.vendor.amazon.FakeAmazonTranslate
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.TRANSLATIONS)
internal class MissingProductTranslationsBackfillTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var amazonTranslate: FakeAmazonTranslate

    @Inject
    private lateinit var translatorClient: FakeTranslatorClient

    @Inject
    private lateinit var deletePublishableEntityQueryInterceptor: DeletePublishableEntityQueryInterceptor

    private lateinit var product: Product

    private val locales = setOf(
        LocaleKey.ENGLISH,
        LocaleKey.FRENCH,
        LocaleKey.GERMAN,
        LocaleKey.PORTUGUESE,
        LocaleKey.SWEDISH,
    )

    @BeforeEach
    fun setUp() {
        val brand = brandBuilderProvider.get().build()
        settingsMutator.writeSingleValue(LocalizationSetting.ENABLE_LOCALIZATION_BACKFILL, true)
        product = productBuilderProvider.get()
            .setName("Dave & Buster")
            .setDescription("Arcade place")
            .build(brand)

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token!!)
            assertThat(dbProduct.getDataForLocale(LocaleKey.PORTUGUESE)).isNull()
            assertThat(dbProduct.getDataForLocale(LocaleKey.SWEDISH)).isNull()
        }

        settingsMutator.writeSingleValue(LocalizationSetting.PENDING_LOCALES, locales)
        settingsMutator.writeSingleValue(LocalizationSetting.SUPPORTED_LOCALES, locales)

        amazonTranslate.translateTextRequests.clear()
        translatorClient.clear()
    }

    @Test
    fun `Dry run doesn't modify translations`() {
        backfila.runBackfill<MissingProductTranslationsBackfill>(
            dryRun = true,
        )
        assertThat(amazonTranslate.translateTextRequests).isEmpty()
        assertThat(translatorClient.enqueueMachineTranslationRequests).isEmpty()

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token!!)
            assertThat(dbProduct.getDataForLocale(LocaleKey.PORTUGUESE)).isNull()
            assertThat(dbProduct.getDataForLocale(LocaleKey.SWEDISH)).isNull()
        }
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `Child entities are also translated through the async pipeline`() {
        val brand = brandBuilderProvider.get().build()
        // A product with a variation entry ("Size") and nested entry values ("S"/"M") exercises the full child tree:
        // a child entity AND a nested grandchild entity.
        val productWithVariations = productBuilderProvider.get()
            .setName("Dave & Buster")
            .addVariations("Size", "S", "M")
            .build(brand)

        backfila.runBackfill<MissingProductTranslationsBackfill>(dryRun = false)

        // Translations were kicked off through the async pipeline rather than written synchronously.
        assertThat(translatorClient.enqueueMachineTranslationRequests).isNotEmpty()

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productWithVariations.token!!)

            for (locale in listOf(LocaleKey.PORTUGUESE, LocaleKey.SWEDISH)) {
                // Product's own field.
                assertThat(dbProduct.getDataForLocale(locale)!!.nameTranslation.state).isEqualTo(TRANSLATED)

                // Child entity: the variation map entry ("Size").
                val entry = dbProduct.variationMap.entries.single()
                assertThat(entry.getDataForLocale(locale)!!.nameTranslation.state).isEqualTo(TRANSLATED)

                // Nested grandchild entities: the variation entry values ("S"/"M").
                assertThat(entry.valueEntries).hasSize(2)
                for (valueEntry in entry.valueEntries) {
                    assertThat(valueEntry.getDataForLocale(locale)!!.valueTranslation.state).isEqualTo(TRANSLATED)
                }
            }
        }
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `Missing Portuguese and Swedish product data can be backfilled`() {
        backfila.runBackfill<MissingProductTranslationsBackfill>(
            dryRun = false,
        )
        assertThat(translatorClient.enqueueMachineTranslationRequests.single().requestItems).hasSize(4)

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token!!)

            val porLocalizedData = dbProduct.getDataForLocale(LocaleKey.PORTUGUESE)
            with(porLocalizedData!!) {
                assertThat(nameTranslation.text).isEqualTo("pt-PT:Dave & Buster")
                assertThat(nameTranslation.state).isEqualTo(TRANSLATED)
                assertThat(descriptionTranslation!!.text).isEqualTo("pt-PT:Arcade place")
                assertThat(descriptionTranslation!!.state).isEqualTo(TRANSLATED)
            }

            val sweLocalizedData = dbProduct.getDataForLocale(LocaleKey.SWEDISH)
            with(sweLocalizedData!!) {
                assertThat(nameTranslation.text).isEqualTo("sv:Dave & Buster")
                assertThat(nameTranslation.state).isEqualTo(TRANSLATED)
                assertThat(descriptionTranslation!!.text).isEqualTo("sv:Arcade place")
                assertThat(descriptionTranslation!!.state).isEqualTo(TRANSLATED)
            }

            val localizedDataList = dbProduct.localizedData
            // Number of localized data entities should match number of pending locales
            assertThat(localizedDataList).hasSize(5)
        }

        amazonTranslate.translateTextRequests.clear()
        translatorClient.enqueueMachineTranslationRequests.clear()

        backfila.runBackfill<MissingProductTranslationsBackfill>(
            dryRun = false,
        )

        assertThat(amazonTranslate.translateTextRequests).isEmpty()
        assertThat(translatorClient.enqueueMachineTranslationRequests).isEmpty()

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token!!)
            val localizedDataList = dbProduct.localizedData
            // Number of localized data entities should match number of pending locales
            assertThat(localizedDataList).hasSize(5)
        }
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `localized product data can be backfilled`() {
        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get()
            .setDescription("  \t")
            .build(brand)

        transactor.callPrimary { session ->
            session.withoutIndexChecking {
                val dbLocalizedData = createYawnCriteria(DbCatalogProduct_DbLocalizedDataTable).list()
                for (data in dbLocalizedData) {
                    val translations = data.getTranslations()
                    deletePublishableEntityQueryInterceptor.temporarilyDisableForTest { session.delete(data) }
                    for (translation in translations) {
                        session.delete(translation)
                    }
                }
            }
        }

        transactor.callPrimaryReadOnly { session ->
            val nodeExists = session.withoutIndexChecking {
                createYawnCriteria(DbCatalogProduct_DbLocalizedDataTable).exists()
            }

            assertThat(nodeExists).isFalse()
        }

        settingsMutator.writeSingleValue(LocalizationSetting.TRANSLATE_LOCALIZED_ENTITIES, true)

        // Make sure we're idempotent
        backfila.runBackfill<MissingProductTranslationsBackfill>()
        backfila.runBackfill<MissingProductTranslationsBackfill>()

        val brandUserTester = brandUserTesterFactory.signUp(brand)

        brandUserTester.updateProduct(
            product.copy(
                shortDescription = "Short description",
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token!!)
            val localizedData = dbProduct.getDataForLocale(LocaleKey(country = null, language = Language.FRA))
            with(localizedData!!) {
                // We don't translate blanks
                assertThat(descriptionTranslation!!.text).isEqualTo("fr:  \t")
                assertThat(descriptionTranslation!!.state).isEqualTo(TRANSLATED)
                assertThat(shortDescriptionTranslation!!.text).isEqualTo("fr:Short description")
                assertThat(shortDescriptionTranslation!!.state).isEqualTo(TRANSLATED)
            }

            val dbProductTranslations = dbProduct.localizedData.flatMap { it.getTranslations() }

            // 2 for each locale (2), and 3 fields (name, description, short description)
            assertThat(dbProductTranslations).hasSize(15)

            val translationsByColumnName = dbProductTranslations.groupBy { it.localizableEntityColumnName }

            for (translations in translationsByColumnName.values) {
                assertThat(translations.filter { it.localeKey.language == Language.ENG }).hasSize(1)
                assertThat(translations.filter { it.localeKey.language == Language.FRA }).hasSize(1)
            }
        }
    }
}
