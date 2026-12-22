package com.faire.catalogs.products

import app.cash.backfila.embedded.Backfila
import com.faire.backfila.client.runBackfill
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.backfill.CatalogsMissingProductVariationMapEntryTranslationsBackfill
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.TRANSLATIONS
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.localization.Translation.State.TRANSLATED
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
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
internal class CatalogMissingProductVariationMapEntryTranslationsBackfillTest {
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
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var amazonTranslate: FakeAmazonTranslate

    @Inject
    private lateinit var translatorClient: FakeTranslatorClient

    private lateinit var product: Product

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(LocalizationSetting.ENABLE_LOCALIZATION_BACKFILL, true)
        val brand = brandBuilderProvider.get().build()
        product = productBuilderProvider.get()
            .setName("Dave & Buster")
            .addVariations("val", "1")
            .setDescription("Arcade place")
            .build(brand)

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token!!)
            val dbProductVariationMapEntries = dbProduct.variationMap.entries
            val entry = dbProductVariationMapEntries.single()

            // PORTUGUESE and SWEDISH aren't on default pending locales list so they won't be here
            assertThat(entry.getDataForLocale(LocaleKey.PORTUGUESE)).isNull()
            assertThat(entry.getDataForLocale(LocaleKey.SWEDISH)).isNull()
        }

        settingsMutator.writeSingleValue(
            LocalizationSetting.PENDING_LOCALES,
            setOf(
                LocaleKey.ENGLISH,
                LocaleKey.FRENCH,
                LocaleKey.GERMAN,
                LocaleKey.PORTUGUESE,
                LocaleKey.SWEDISH,
            ),
        )

        amazonTranslate.translateTextRequests.clear()
        translatorClient.clear()
    }

    @Test
    fun `Dry run doesn't modify translations`() {
        backfila.runBackfill<CatalogsMissingProductVariationMapEntryTranslationsBackfill>(
            dryRun = true,
        )

        assertThat(amazonTranslate.translateTextRequests).isEmpty()
        assertThat(translatorClient.enqueueMachineTranslationRequests).isEmpty()

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token!!)
            val dbProductVariationMapEntries = dbProduct.variationMap.entries
            val entry = dbProductVariationMapEntries.single()

            assertThat(entry.getDataForLocale(LocaleKey.PORTUGUESE)).isNull()
            assertThat(entry.getDataForLocale(LocaleKey.SWEDISH)).isNull()
        }
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `Missing Portuguese and Swedish product data can be backfilled`() {
        backfila.runBackfill<CatalogsMissingProductVariationMapEntryTranslationsBackfill>(
            dryRun = false,
        )
        assertThat(translatorClient.enqueueMachineTranslationRequests.single().requestItems).hasSize(2)

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token!!)
            val dbProductVariationMapEntries = dbProduct.variationMap.entries
            val entry = dbProductVariationMapEntries.single()

            val porLocalizedData = entry.getDataForLocale(LocaleKey.PORTUGUESE)
            with(porLocalizedData!!) {
                assertThat(nameTranslation.text).isEqualTo("pt-PT:val")
                assertThat(nameTranslation.state).isEqualTo(TRANSLATED)
            }

            val sweLocalizedData = entry.getDataForLocale(LocaleKey.SWEDISH)
            with(sweLocalizedData!!) {
                assertThat(nameTranslation.text).isEqualTo("sv:val")
                assertThat(nameTranslation.state).isEqualTo(TRANSLATED)
            }

            val localizedDataList = entry.localizedData
            // Number of localized data entities should match number of pending locales
            assertThat(localizedDataList).hasSize(5)
        }

        amazonTranslate.translateTextRequests.clear()
        backfila.runBackfill<CatalogsMissingProductVariationMapEntryTranslationsBackfill>(
            dryRun = false,
        )
        // We already have translations, so we don't need new ones
        assertThat(amazonTranslate.translateTextRequests).isEmpty()

        // Check that running the backfill doesn't lead to extra localized data entities
        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token!!)
            val dbProductVariationMapEntries = dbProduct.variationMap.entries
            val entry = dbProductVariationMapEntries.single()

            val localizedDataList = entry.localizedData
            // Number of localized data entities should match number of pending locales
            assertThat(localizedDataList).hasSize(5)
        }
    }
}
