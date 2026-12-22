package com.faire.catalogs.localization

import app.cash.backfila.embedded.Backfila
import com.faire.backfila.client.runBackfill
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.localization.backfill.EnglishOverrideMachineTranslatedFieldBackfill
import com.faire.catalogs.localization.jobs.MachineTranslatedFieldJob
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.TRANSLATIONS
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.localization.LocaleKey
import com.faire.localization.TranslationSource
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.settings.LocalizationSetting
import com.faire.settings.SettingsMutator
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val ENGLISH_NAME_OVERRIDE = "English name"
private const val ENGLISH_DESCRIPTION_OVERRIDE = "English description"

@MiskTest(startService = true)
@TagProductArea(ProductArea.TRANSLATIONS)
internal class EnglishOverrideMachineTranslatedFieldBackfillTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var backfila: Backfila

    private lateinit var brand: BrandEvent

    private lateinit var brandUser: BrandUserTester

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(
            LocalizationSetting.PENDING_LOCALES,
            setOf(LocaleKey.ENGLISH, LocaleKey.FRENCH, LocaleKey.GERMAN),
        )
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand)
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `backfill recomputes machine translated english fields only for products with an english override`() {
        buildProduct(LocaleKey.ENGLISH)
        buildProduct(LocaleKey.FRENCH)
        val nameOverrideProductToken = buildProduct(LocaleKey.FRENCH)
        val descriptionOverrideProductToken = buildProduct(LocaleKey.FRENCH)
        overrideEnglishTranslations(nameOverrideProductToken, nameText = ENGLISH_NAME_OVERRIDE)
        overrideEnglishTranslations(descriptionOverrideProductToken, descriptionText = ENGLISH_DESCRIPTION_OVERRIDE)
        jobPublisher.clearJobs(MachineTranslatedFieldJob::class.java)
        jobPublisher.runJobs(false)

        backfila.runBackfill<EnglishOverrideMachineTranslatedFieldBackfill>(dryRun = false)

        assertThat(jobPublisher.publishedJobs<MachineTranslatedFieldJob>().map { it.productToken })
            .containsExactlyInAnyOrder(nameOverrideProductToken, descriptionOverrideProductToken)

        runPendingTranslationJobs()

        transactor.callPrimaryReadOnly { session ->
            with(ProductQueries.findByToken(session, nameOverrideProductToken)) {
                assertThat(machineTranslatedEnglishName).isEqualTo(ENGLISH_NAME_OVERRIDE)
                assertThat(machineTranslatedEnglishDescription).isEqualTo("en:Product Description")
            }
            with(ProductQueries.findByToken(session, descriptionOverrideProductToken)) {
                assertThat(machineTranslatedEnglishName).isEqualTo("en:Product")
                assertThat(machineTranslatedEnglishDescription).isEqualTo(ENGLISH_DESCRIPTION_OVERRIDE)
            }
        }
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `dry run does not publish jobs`() {
        val productToken = buildProduct(LocaleKey.FRENCH)
        overrideEnglishTranslations(productToken, nameText = ENGLISH_NAME_OVERRIDE)
        jobPublisher.clearJobs(MachineTranslatedFieldJob::class.java)
        jobPublisher.runJobs(false)

        backfila.runBackfill<EnglishOverrideMachineTranslatedFieldBackfill>(dryRun = true)

        assertThat(jobPublisher.publishedJobsCount<MachineTranslatedFieldJob>()).isEqualTo(0)
    }

    private fun buildProduct(localeKey: LocaleKey): Token<PRODUCT> {
        brandUser.setLocale(localeKey)
        val product = productBuilderProvider.get()
            .setName("Product")
            .setDescription("Product Description")
            .setLocaleKey(localeKey)
            .build(brand)
        return product.token!!.toToken()
    }

    private fun overrideEnglishTranslations(
        productToken: Token<PRODUCT>,
        nameText: String? = null,
        descriptionText: String? = null,
    ) {
        transactor.callPrimary { session ->
            val englishLocalizedData = ProductQueries.findByToken(session, productToken)
                .getLocalizedDataForLocale(LocaleKey.ENGLISH)!!
            listOfNotNull(
                nameText?.let { englishLocalizedData.nameTranslation to it },
                descriptionText?.let { englishLocalizedData.descriptionTranslation!! to it },
            ).forEach { (dbTranslation, text) ->
                dbTranslation.setText(session, text)
                dbTranslation.source = TranslationSource.OVERRIDE
                session.update(dbTranslation)
            }
        }
    }

    private fun runPendingTranslationJobs() {
        val currentState = jobPublisher.willRunJobs()
        jobPublisher.runJobs(true, listOf(TRANSLATIONS))
        jobPublisher.processJobs()
        jobPublisher.runJobs(currentState)
    }
}
