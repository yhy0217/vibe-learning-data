package com.faire.catalogs.localization

import app.cash.backfila.embedded.Backfila
import com.faire.backfila.client.runBackfill
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.localization.backfill.CatalogsReRequestStuckTranslationsBackfill
import com.faire.catalogs.localization.backfill.EagerProductTranslationsBackfill
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.persistence.translations.entities.DbCatalogTranslation
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.core.env.FakeEnv
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.TRANSLATIONS
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.vendor.amazon.s3.FakeAmazonS3
import com.faire.core.vendor.amazon.s3.S3Buckets
import com.faire.localization.LocaleKey
import com.faire.localization.LocaleKey.Companion.ENGLISH
import com.faire.localization.Translation.State.DIRTY
import com.faire.localization.Translation.State.PENDING
import com.faire.localization.Translation.State.TRANSLATED
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.settings.LocalizationSetting
import com.faire.settings.SettingsMutator
import com.faire.test.RunJobs
import com.faire.translator.client.FakeTranslatorClient
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import okio.ByteString.Companion.encodeUtf8
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val TEST_FILE_NAME = "stuck_translations.csv"

@MiskTest(startService = true)
@TagProductArea(ProductArea.TRANSLATIONS)
internal class CatalogsReRequestStuckTranslationsBackfillTest {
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
    private lateinit var translatorClient: FakeTranslatorClient

    @Inject
    private lateinit var amazonS3: FakeAmazonS3

    @Inject
    private lateinit var env: FakeEnv

    private lateinit var product: Product

    private val pendingLocales = setOf(ENGLISH, LocaleKey.POLISH)

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(LocalizationSetting.PENDING_LOCALES, setOf(ENGLISH))
        val brand = brandBuilderProvider.get().build()
        product = productBuilderProvider.get()
            .setName("Handmade Candle")
            .build(brand)

        settingsMutator.writeSingleValue(LocalizationSetting.ENABLE_LOCALIZATION_BACKFILL, true)
        settingsMutator.writeSingleValue(LocalizationSetting.PENDING_LOCALES, pendingLocales)
        settingsMutator.writeSingleValue(LocalizationSetting.SUPPORTED_LOCALES, pendingLocales)

        translatorClient.clear()
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `a stuck translation in the file is re-requested`() {
        uploadTranslationIds(givenAStuckPolishName())

        runBackfill()

        assertThat(translatorClient.enqueueMachineTranslationRequests).isNotEmpty()
        assertThat(polishNameState()).isEqualTo(TRANSLATED)
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `a dry run reports without re-requesting anything`() {
        uploadTranslationIds(givenAStuckPolishName())

        runBackfill(dryRun = true)

        assertThat(translatorClient.enqueueMachineTranslationRequests).isEmpty()
        assertThat(polishNameState()).isEqualTo(PENDING)
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `a translation in a different state is left alone`() {
        uploadTranslationIds(givenAStuckPolishName())

        runBackfill(stuckState = DIRTY.name)

        assertThat(translatorClient.enqueueMachineTranslationRequests).isEmpty()
        assertThat(polishNameState()).isEqualTo(PENDING)
    }

    /**
     * Creates the Polish locale row via the eager backfill, then puts its name back into [PENDING] as though the
     * machine translation had never come back, and returns that translation's ID. Relies on Hibernate dirty-checking
     * rather than `session.update`, because an explicit update fires TranslationUpdatedListener, which would re-request
     * the translation itself and un-stick the row before the backfill runs.
     */
    private fun givenAStuckPolishName(): Id<DbCatalogTranslation> {
        backfila.runBackfill<EagerProductTranslationsBackfill>(dryRun = false)

        val translationId = transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token!!)
            val nameTranslation = dbProduct.getDataForLocale(LocaleKey.POLISH)!!.nameTranslation
            nameTranslation.state = PENDING
            nameTranslation.id
        }

        translatorClient.clear()

        return translationId
    }

    private fun polishNameState() = transactor.callPrimaryReadOnly { session ->
        ProductQueries.findByToken(session, product.token!!)
            .getDataForLocale(LocaleKey.POLISH)!!
            .nameTranslation
            .state
    }

    private fun uploadTranslationIds(vararg translationIds: Id<DbCatalogTranslation>) {
        amazonS3.putObject(
            bucketName = S3Buckets.getBucket(env, S3Buckets.TEMP_ENGINEER_BUCKET_SUFFIX),
            key = TEST_FILE_NAME,
            content = translationIds.joinToString(separator = "\n"),
        )
    }

    private fun runBackfill(dryRun: Boolean = false, stuckState: String = PENDING.name) {
        backfila.runBackfill<CatalogsReRequestStuckTranslationsBackfill>(
            parameters = mapOf(
                "s3FileName" to TEST_FILE_NAME.encodeUtf8(),
                "stuckState" to stuckState.encodeUtf8(),
            ),
            dryRun = dryRun,
        )
    }
}
