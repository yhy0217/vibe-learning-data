package com.faire.catalogs.localization

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.localization.jobs.MachineTranslatedFieldJob
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.getProduct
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
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

private val PENDING_LOCALES = setOf(
    LocaleKey.ENGLISH,
    LocaleKey.FRENCH,
    LocaleKey.GERMAN,
    LocaleKey.ITALIAN,
    LocaleKey.SPANISH,
)

private const val ENGLISH_NAME_TRANSLATION = "English name"
private const val ENGLISH_DESCRIPTION_TRANSLATION = "English description"

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsMachineTranslatedFieldUpdateTest {
    @MiskTestModule
    val module = TestCatalogsAppModule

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

    private lateinit var brand: BrandEvent

    private lateinit var brandUser: BrandUserTester

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(LocalizationSetting.PENDING_LOCALES, PENDING_LOCALES)
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand)
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `machine translated english name and description are set for an english product`() {
        val product = productBuilderProvider.get()
            .setName("Product")
            .setDescription("Product Description")
            .setLocaleKey(LocaleKey.ENGLISH)
            .build(brand)

        assertThat(jobPublisher.publishedJobsCount<MachineTranslatedFieldJob>()).isGreaterThanOrEqualTo(1)

        val retrievedProduct = brandUser.getProduct(product.token!!.toToken())
        with(retrievedProduct) {
            assertThat(machineTranslatedEnglishName).isEqualTo("Product")
            assertThat(machineTranslatedEnglishDescription).isEqualTo("Product Description")
        }
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `machine translated english name and description are set for a french product`() {
        brandUser.setLocale(LocaleKey.FRENCH)

        val product = productBuilderProvider.get()
            .setName("Product")
            .setDescription("Product Description")
            .setLocaleKey(LocaleKey.FRENCH)
            .build(brand)

        assertThat(jobPublisher.publishedJobsCount<MachineTranslatedFieldJob>()).isGreaterThanOrEqualTo(1)

        val retrievedProduct = brandUser.getProduct(product.token!!.toToken())
        with(retrievedProduct) {
            assertThat(machineTranslatedEnglishName).isEqualTo("en:Product")
            assertThat(machineTranslatedEnglishDescription).isEqualTo("en:Product Description")
        }
    }

    // TODO(FD-269709) Refactor this when we can set a limit on the request
    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `machine translated english name should be truncated to 255 characters`() {
        brandUser.setLocale(LocaleKey.FRENCH)
        val longString = "a".repeat(255)
        val truncatedTranslatedString = "en:$longString".take(255)

        val product = productBuilderProvider.get()
            // 255 characters is the length of the product name column, meaning the
            // "en:aaaaaa..." should be truncated to 255 by the job handler
            .setName(longString)
            .setDescription("Product Description")
            .setLocaleKey(LocaleKey.FRENCH)
            .build(brand)

        assertThat(jobPublisher.publishedJobsCount<MachineTranslatedFieldJob>()).isGreaterThanOrEqualTo(1)

        val retrievedProduct = brandUser.getProduct(product.token!!.toToken())
        with(retrievedProduct) {
            assertThat(machineTranslatedEnglishName).isEqualTo(truncatedTranslatedString)
            assertThat(machineTranslatedEnglishDescription).isEqualTo("en:Product Description")
        }
    }

    @Test
    @RunJobs
    fun `should publish one MachineTranslatedFieldJob per product`() {
        brandUser.setLocale(LocaleKey.FRENCH)

        val firstProduct = productBuilderProvider.get()
            .setName("First product")
            .setDescription("First product description")
            .setLocaleKey(LocaleKey.FRENCH)
            .build(brand)
        val secondProduct = productBuilderProvider.get()
            .setName("Second product")
            .setDescription("Second product description")
            .setLocaleKey(LocaleKey.FRENCH)
            .build(brand)
        val productTokens: List<Token<PRODUCT>> =
            listOf(firstProduct.token!!.toToken(), secondProduct.token!!.toToken())

        transactor.callPrimary { session ->
            val dbProducts = ProductQueries.findAllByTokens(session, productTokens)

            // ensure fields are null, so below we can assert that they are set
            assertThat(dbProducts).allSatisfy { dbProduct ->
                with(dbProduct) {
                    assertThat(machineTranslatedEnglishName).isNull()
                    assertThat(machineTranslatedEnglishDescription).isNull()
                }
            }
        }

        runPendingTranslationJobs()

        assertThat(jobPublisher.publishedJobsCount<MachineTranslatedFieldJob>()).isGreaterThanOrEqualTo(2)

        val firstRetrievedProduct = brandUser.getProduct(firstProduct.token!!.toToken())
        with(firstRetrievedProduct) {
            assertThat(machineTranslatedEnglishName).isEqualTo("en:First product")
            assertThat(machineTranslatedEnglishDescription).isEqualTo("en:First product description")
        }

        val secondRetrievedProduct = brandUser.getProduct(secondProduct.token!!.toToken())
        with(secondRetrievedProduct) {
            assertThat(machineTranslatedEnglishName).isEqualTo("en:Second product")
            assertThat(machineTranslatedEnglishDescription).isEqualTo("en:Second product description")
        }
    }

    @ParameterizedTest
    @EnumSource(value = TranslationSource::class, names = ["OVERRIDE", "TRANSLATOR"])
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `machine translated english fields copy the english translation`(source: TranslationSource) {
        brandUser.setLocale(LocaleKey.FRENCH)
        val product = productBuilderProvider.get()
            .setName("Product")
            .setDescription("Product Description")
            .setLocaleKey(LocaleKey.FRENCH)
            .build(brand)
        val productToken = product.token!!.toToken<PRODUCT>()

        setEnglishTranslations(
            productToken = productToken,
            nameText = ENGLISH_NAME_TRANSLATION,
            descriptionText = ENGLISH_DESCRIPTION_TRANSLATION,
            source = source,
        )

        jobPublisher.publish(MachineTranslatedFieldJob(productToken))
        runPendingTranslationJobs()

        transactor.callPrimaryReadOnly { session ->
            with(ProductQueries.findByToken(session, productToken)) {
                assertThat(machineTranslatedEnglishName).isEqualTo(ENGLISH_NAME_TRANSLATION)
                assertThat(machineTranslatedEnglishDescription).isEqualTo(ENGLISH_DESCRIPTION_TRANSLATION)
            }
        }
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `machine translated english fields re-translate an english override that clones the source text`() {
        brandUser.setLocale(LocaleKey.FRENCH)
        val product = productBuilderProvider.get()
            .setName("Product")
            .setDescription("Product Description")
            .setLocaleKey(LocaleKey.FRENCH)
            .build(brand)
        val productToken = product.token!!.toToken<PRODUCT>()

        setEnglishTranslations(
            productToken = productToken,
            nameText = "Product",
            descriptionText = "Product Description",
            source = TranslationSource.OVERRIDE,
        )
        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            dbProduct.machineTranslatedEnglishName = null
            dbProduct.machineTranslatedEnglishDescription = null
            session.update(dbProduct)
        }

        jobPublisher.publish(MachineTranslatedFieldJob(productToken))
        runPendingTranslationJobs()

        transactor.callPrimaryReadOnly { session ->
            with(ProductQueries.findByToken(session, productToken)) {
                assertThat(machineTranslatedEnglishName).isEqualTo("en:Product")
                assertThat(machineTranslatedEnglishDescription).isEqualTo("en:Product Description")
            }
        }
    }

    private fun setEnglishTranslations(
        productToken: Token<PRODUCT>,
        nameText: String,
        descriptionText: String,
        source: TranslationSource,
    ) {
        transactor.callPrimary { session ->
            val englishLocalizedData = ProductQueries.findByToken(session, productToken)
                .getLocalizedDataForLocale(LocaleKey.ENGLISH)!!
            listOf(
                englishLocalizedData.nameTranslation to nameText,
                englishLocalizedData.descriptionTranslation!! to descriptionText,
            ).forEach { (dbTranslation, text) ->
                dbTranslation.setText(session, text)
                dbTranslation.source = source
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
