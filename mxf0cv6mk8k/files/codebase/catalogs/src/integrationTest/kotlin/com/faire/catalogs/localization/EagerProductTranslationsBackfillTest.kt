package com.faire.catalogs.localization

import app.cash.backfila.embedded.Backfila
import com.faire.backfila.client.runBackfill
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.localization.backfill.EagerProductTranslationsBackfill
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.TRANSLATIONS
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.localization.LocaleKey
import com.faire.localization.LocaleKey.Companion.ENGLISH
import com.faire.localization.Translation.State.DIRTY
import com.faire.localization.Translation.State.PENDING
import com.faire.localization.Translation.State.TRANSLATED
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.DRAFT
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
internal class EagerProductTranslationsBackfillTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: Clock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var amazonTranslate: FakeAmazonTranslate

    @Inject
    private lateinit var translatorClient: FakeTranslatorClient

    private lateinit var product: Product

    private val pendingLocales = setOf(ENGLISH, LocaleKey.POLISH, LocaleKey.FRENCH)

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(LocalizationSetting.PENDING_LOCALES, setOf(ENGLISH))
        val brand = brandBuilderProvider.get().build()
        product = productBuilderProvider.get()
            .setName("Handmade Candle")
            .setDescription("A lovely scented candle")
            .build(brand)

        settingsMutator.writeSingleValue(LocalizationSetting.ENABLE_LOCALIZATION_BACKFILL, true)
        settingsMutator.writeSingleValue(LocalizationSetting.PENDING_LOCALES, pendingLocales)
        settingsMutator.writeSingleValue(LocalizationSetting.SUPPORTED_LOCALES, pendingLocales)

        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token!!)
            assertThat(dbProduct.getDataForLocale(LocaleKey.POLISH)).isNull()
            assertThat(dbProduct.getDataForLocale(LocaleKey.FRENCH)).isNull()
        }

        amazonTranslate.translateTextRequests.clear()
        translatorClient.clear()
    }

    @Test
    fun `dry run does not create localized data or request translations`() {
        backfila.runBackfill<EagerProductTranslationsBackfill>(dryRun = true)

        assertThat(translatorClient.enqueueMachineTranslationRequests).isEmpty()

        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token!!)
            assertThat(dbProduct.getDataForLocale(LocaleKey.POLISH)).isNull()
        }
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `creates localized data for all PENDING_LOCALES with only the name translation`() {
        backfila.runBackfill<EagerProductTranslationsBackfill>(dryRun = false)

        assertThat(translatorClient.enqueueMachineTranslationRequests).isNotEmpty()

        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token!!)

            for (locale in listOf(LocaleKey.POLISH, LocaleKey.FRENCH)) {
                val localizedData = dbProduct.getDataForLocale(locale)
                assertThat(localizedData).isNotNull()
                assertThat(localizedData!!.nameTranslation).isNotNull()
                assertThat(localizedData.descriptionTranslation).isNull()
                assertThat(localizedData.shortDescriptionTranslation).isNull()
            }
        }
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `creates localized data for variation map entries and values`() {
        settingsMutator.writeSingleValue(LocalizationSetting.PENDING_LOCALES, setOf(ENGLISH))
        val brand = brandBuilderProvider.get().build()
        val productWithVariations = productBuilderProvider.get()
            .setName("Handmade Scarf")
            .addVariations("Color", "Red", "Blue")
            .build(brand)
        settingsMutator.writeSingleValue(LocalizationSetting.PENDING_LOCALES, pendingLocales)

        backfila.runBackfill<EagerProductTranslationsBackfill>(dryRun = false)

        assertThat(translatorClient.enqueueMachineTranslationRequests).isNotEmpty()

        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, productWithVariations.token!!)

            for (locale in listOf(LocaleKey.POLISH, LocaleKey.FRENCH)) {
                val entry = dbProduct.variationMap.entries.single()
                assertThat(entry.getDataForLocale(locale)).isNotNull()

                assertThat(entry.valueEntries).hasSize(2)
                for (valueEntry in entry.valueEntries) {
                    assertThat(valueEntry.getDataForLocale(locale)).isNotNull()
                }
            }
        }
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `products without variation maps are handled gracefully`() {
        backfila.runBackfill<EagerProductTranslationsBackfill>(dryRun = false)

        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token!!)
            for (locale in listOf(LocaleKey.POLISH, LocaleKey.FRENCH)) {
                assertThat(dbProduct.getDataForLocale(locale)).isNotNull()
            }
        }
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `is idempotent - running twice does not duplicate translations`() {
        settingsMutator.writeSingleValue(LocalizationSetting.PENDING_LOCALES, setOf(ENGLISH))
        val brand = brandBuilderProvider.get().build()
        val productWithVariations = productBuilderProvider.get()
            .setName("Idempotent Scarf")
            .addVariations("Color", "Red", "Blue")
            .build(brand)
        settingsMutator.writeSingleValue(LocalizationSetting.PENDING_LOCALES, pendingLocales)

        backfila.runBackfill<EagerProductTranslationsBackfill>(dryRun = false)

        translatorClient.clear()
        amazonTranslate.translateTextRequests.clear()

        backfila.runBackfill<EagerProductTranslationsBackfill>(dryRun = false)

        assertThat(translatorClient.enqueueMachineTranslationRequests).isEmpty()
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `soft-deleted products are excluded`() {
        settingsMutator.writeSingleValue(LocalizationSetting.PENDING_LOCALES, setOf(ENGLISH))
        val brand = brandBuilderProvider.get().build()
        val deletedProduct = productBuilderProvider.get()
            .setName("Deleted Product")
            .build(brand)
        settingsMutator.writeSingleValue(LocalizationSetting.PENDING_LOCALES, pendingLocales)

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, deletedProduct.token!!)
            dbProduct.delete()
            session.update(dbProduct)
        }

        backfila.runBackfill<EagerProductTranslationsBackfill>(dryRun = false)

        transactor.callPrimaryReadOnly { session ->
            val dbDeletedProduct = ProductQueries.findByToken(session, deletedProduct.token!!)
            assertThat(dbDeletedProduct.getDataForLocale(LocaleKey.POLISH)).isNull()
        }
    }

    @Test
    fun `draft products are excluded`() {
        settingsMutator.writeSingleValue(LocalizationSetting.PENDING_LOCALES, setOf(ENGLISH))
        val brand = brandBuilderProvider.get().build()
        val draftProduct = productBuilderProvider.get()
            .setName("Draft Product")
            .setLifecycleState(DRAFT)
            .build(brand)
        settingsMutator.writeSingleValue(LocalizationSetting.PENDING_LOCALES, pendingLocales)

        backfila.runBackfill<EagerProductTranslationsBackfill>(dryRun = false)

        transactor.callPrimaryReadOnly { session ->
            val dbDraftProduct = ProductQueries.findByToken(session, draftProduct.token!!)
            assertThat(dbDraftProduct.getDataForLocale(LocaleKey.POLISH)).isNull()
        }
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `createdAfter parameter filters products created before the cutoff`() {
        settingsMutator.writeSingleValue(LocalizationSetting.PENDING_LOCALES, setOf(ENGLISH))
        val brand = brandBuilderProvider.get().build()
        val futureProduct = productBuilderProvider.get()
            .setName("Future Product")
            .build(brand)
        settingsMutator.writeSingleValue(LocalizationSetting.PENDING_LOCALES, pendingLocales)

        val farFuture = "2099-01-01T00:00:00.000Z"
        backfila.runBackfill<EagerProductTranslationsBackfill, EagerProductTranslationsBackfill.Params>(
            params = EagerProductTranslationsBackfill.Params(createdAfter = farFuture),
            dryRun = false,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token!!)
            assertThat(dbProduct.getDataForLocale(LocaleKey.POLISH)).isNull()

            val dbFutureProduct = ProductQueries.findByToken(session, futureProduct.token!!)
            assertThat(dbFutureProduct.getDataForLocale(LocaleKey.POLISH)).isNull()
        }
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `a name stuck in the requested state is re-requested`() {
        backfila.runBackfill<EagerProductTranslationsBackfill>(dryRun = false)
        stickPolishName()
        translatorClient.clear()

        // Polish is no longer a missing locale, so the default run has nothing to do.
        backfila.runBackfill<EagerProductTranslationsBackfill>(dryRun = false)
        assertThat(translatorClient.enqueueMachineTranslationRequests).isEmpty()

        backfila.runBackfill<EagerProductTranslationsBackfill, EagerProductTranslationsBackfill.Params>(
            params = EagerProductTranslationsBackfill.Params(reTranslateStuckNamesInState = PENDING.name),
            dryRun = false,
        )

        assertThat(translatorClient.enqueueMachineTranslationRequests).isNotEmpty()

        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token!!)
            assertThat(dbProduct.getDataForLocale(LocaleKey.POLISH)!!.nameTranslation.state).isEqualTo(TRANSLATED)
        }
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `a name that only recently became PENDING is left alone`() {
        backfila.runBackfill<EagerProductTranslationsBackfill>(dryRun = false)
        stickPolishName(hoursAgo = 1)
        translatorClient.clear()

        backfila.runBackfill<EagerProductTranslationsBackfill, EagerProductTranslationsBackfill.Params>(
            params = EagerProductTranslationsBackfill.Params(reTranslateStuckNamesInState = PENDING.name),
            dryRun = false,
        )

        assertThat(translatorClient.enqueueMachineTranslationRequests).isEmpty()
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `stuckForAtLeastHours shortens the grace period`() {
        backfila.runBackfill<EagerProductTranslationsBackfill>(dryRun = false)
        stickPolishName(hoursAgo = 1)
        translatorClient.clear()

        backfila.runBackfill<EagerProductTranslationsBackfill, EagerProductTranslationsBackfill.Params>(
            params = EagerProductTranslationsBackfill.Params(
                reTranslateStuckNamesInState = PENDING.name,
                stuckForAtLeastHours = 0,
            ),
            dryRun = false,
        )

        assertThat(translatorClient.enqueueMachineTranslationRequests).isNotEmpty()
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `a name stuck in a different state is left alone`() {
        backfila.runBackfill<EagerProductTranslationsBackfill>(dryRun = false)
        stickPolishName()
        translatorClient.clear()

        backfila.runBackfill<EagerProductTranslationsBackfill, EagerProductTranslationsBackfill.Params>(
            params = EagerProductTranslationsBackfill.Params(reTranslateStuckNamesInState = DIRTY.name),
            dryRun = false,
        )

        assertThat(translatorClient.enqueueMachineTranslationRequests).isEmpty()

        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token!!)
            assertThat(dbProduct.getDataForLocale(LocaleKey.POLISH)!!.nameTranslation.state).isEqualTo(PENDING)
        }
    }

    /**
     * Reproduces the production shape: a translation whose request never came back, last touched [hoursAgo] hours ago.
     * Deliberately relies on Hibernate dirty-checking rather than calling `session.update`, because an explicit update
     * fires TranslationUpdatedListener, which re-requests the translation itself and would un-stick the row before the
     * backfill runs.
     */
    private fun stickPolishName(hoursAgo: Int = 24) {
        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token!!)
            dbProduct.getDataForLocale(LocaleKey.POLISH)!!.nameTranslation.apply {
                state = PENDING
                updatedAt = clock.currentDateTime().minusHours(hoursAgo)
                wasBackfilled = true
            }
        }
    }
}
