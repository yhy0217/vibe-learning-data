package com.faire.catalogs.localization

import com.faire.brand.upsertBrandCatalogLocaleKey
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.brand.deleteBrandTranslationOverrides
import com.faire.catalogs.localization.jobs.DeleteProductTranslationOverridesForProductAndLocaleJob
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductTable
import com.faire.catalogs.products.getProduct
import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.ServiceEventFixture
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.TRANSLATIONS
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.toBrandProductUpdate
import com.faire.jobqueue.TestJobPublisher
import com.faire.localization.LocaleKey
import com.faire.localization.Translation
import com.faire.localization.TranslationSource
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.ProductBuilder
import com.faire.product.addTranslationOverride
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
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

@MiskTest(startService = true)
@TagProductArea(ProductArea.TRANSLATIONS)
internal class DeleteBrandTranslationOverridesEventConsumerTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester

    @BeforeEach
    fun setUp() {
        val locales = setOf(
            LocaleKey.ENGLISH,
            LocaleKey.FRENCH,
            LocaleKey.GERMAN,
            LocaleKey.SPANISH,
        )
        settingsMutator.writeSingleValue(
            setting = LocalizationSetting.SUPPORTED_LOCALES,
            value = locales,
        )
        brand = brandBuilderProvider.get().build()
        for (localeKey in locales) {
            serviceEventFixture.upsertBrandCatalogLocaleKey(brand.token, localeKey, active = true)
        }

        brandUser = brandUserTesterFactory.signUp(brand)
    }

    @Test
    @RunJobs
    fun `brand catalog locale update requests deactivate omitted locales`() {
        // Build a product for the brand
        productBuilderProvider.get().build(brand)

        deleteBrandLocaleKeys(
            brandToken = brand.token,
            localeKeys = listOf(
                LocaleKey.GERMAN,
                LocaleKey.FRENCH,
            ),
        )

        deleteBrandLocaleKeys(
            brandToken = brand.token,
            localeKeys = listOf(
                LocaleKey.FRENCH,
                LocaleKey.SPANISH,
            ),
        )

        assertThat(jobPublisher.takePublishedJobs<DeleteProductTranslationOverridesForProductAndLocaleJob>())
            .extracting<LocaleKey> { it.localeKey }
            .containsExactlyInAnyOrder(
                LocaleKey.GERMAN,
                LocaleKey.FRENCH,
                LocaleKey.FRENCH,
                LocaleKey.SPANISH,
            )
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `brand catalog locale update requests that remove a locale also remove translation overrides for that locale`() {
        deleteBrandLocaleKeys(
            brandToken = brand.token,
            localeKeys = listOf(LocaleKey.FRENCH),
        )

        val originalName = "name"
        val originalDescription = "description"
        val originalShortDescription = "short description"

        val overrideName = "override name"
        val overrideDescription = "override description"
        val overrideShortDescription = "override short description"

        val product = productBuilderProvider.get()
            .setName(originalName)
            .setDescription(originalDescription)
            .setShortDescription(originalShortDescription)
            .setLocaleKey(LocaleKey.ENGLISH)
            .build(brand)
        val productUpdate = product
            .addTranslationOverride(
                fieldName = Product.TranslatableField.NAME,
                fieldValue = overrideName,
                localeKey = LocaleKey.FRENCH,
            )
            .addTranslationOverride(
                fieldName = Product.TranslatableField.DESCRIPTION,
                fieldValue = overrideDescription,
                localeKey = LocaleKey.FRENCH,
            )
            .addTranslationOverride(
                fieldName = Product.TranslatableField.SHORT_DESCRIPTION,
                fieldValue = overrideShortDescription,
                localeKey = LocaleKey.FRENCH,
            )
        brandUser.updateProduct(productUpdate.toBrandProductUpdate())

        deleteBrandLocaleKeys(
            brandToken = brand.token,
            localeKeys = listOf(LocaleKey.FRENCH),
        )

        assertThat(jobPublisher.publishedJobsCount<DeleteProductTranslationOverridesForProductAndLocaleJob>())
            .isEqualTo(1)

        transactor.callPrimaryReadOnly { session ->
            val dbProducts = findAllProductsForBrand(session, brand.token)

            val dbTranslations = dbProducts.single().getDataForLocale(LocaleKey.FRENCH)!!.getTranslations()
            assertThat(dbTranslations.map { it.text }).containsExactlyInAnyOrder(
                "fr:$originalName",
                "fr:$originalDescription",
                "fr:$originalShortDescription",
            )
            assertThat(dbTranslations).allMatch { it.source == TranslationSource.AMAZON }
            assertThat(dbTranslations).allMatch { it.state == Translation.State.TRANSLATED }
        }
    }

    private fun findAllProductsForBrand(session: ReadSession, brandToken: Token<BRAND>): List<DbCatalogProduct> {
        return session.createYawnCriteria(DbCatalogProductTable) { product ->
            addEq(product.brandToken, brandToken)
        }
            .maxResults(50)
            .list()
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `brand catalog locale update requests that remove a locale also remove translation overrides for that locale when product is unpublished`() {
        val originalName = "name"
        val originalDescription = "description"
        val originalShortDescription = "short description"

        val overrideName = "override name"
        val overrideDescription = "override description"
        val overrideShortDescription = "override short description"

        val product = productBuilderProvider.get()
            .setName(originalName)
            .setDescription(originalDescription)
            .setShortDescription(originalShortDescription)
            .setLocaleKey(LocaleKey.ENGLISH)
            .setLifecycleState(PUBLISHED)
            .build(brand)

        val productUpdate = product
            .addTranslationOverride(
                fieldName = Product.TranslatableField.NAME,
                fieldValue = overrideName,
                localeKey = LocaleKey.FRENCH,
            )
            .addTranslationOverride(
                fieldName = Product.TranslatableField.DESCRIPTION,
                fieldValue = overrideDescription,
                localeKey = LocaleKey.FRENCH,
            )
            .addTranslationOverride(
                fieldName = Product.TranslatableField.SHORT_DESCRIPTION,
                fieldValue = overrideShortDescription,
                localeKey = LocaleKey.FRENCH,
            )
        brandUser.updateProduct(productUpdate)

        var fetchedProduct = brandUser.getProduct(
            productToken = product.token!!,
            includeTranslationOverrides = true,
        )
        val translationOverrides = fetchedProduct.translationOverrides
        assertThat(translationOverrides).hasSize(3)
        with(translationOverrides.single { it.fieldName == Product.TranslatableField.NAME.name }) {
            assertThat(fieldValue).isEqualTo(overrideName)
            assertThat(locale).isEqualTo(LocaleKey.FRENCH.toProto())
        }
        with(translationOverrides.single { it.fieldName == Product.TranslatableField.DESCRIPTION.name }) {
            assertThat(fieldValue).isEqualTo(overrideDescription)
            assertThat(locale).isEqualTo(LocaleKey.FRENCH.toProto())
        }
        with(translationOverrides.single { it.fieldName == Product.TranslatableField.SHORT_DESCRIPTION.name }) {
            assertThat(fieldValue).isEqualTo(overrideShortDescription)
            assertThat(locale).isEqualTo(LocaleKey.FRENCH.toProto())
        }

        // unpublish product
        brandUser.updateProduct(
            product.toBrandProductUpdate().copy(
                lifecycleState = Product.LifecycleState.UNPUBLISHED,
            ),
        )

        deleteBrandLocaleKeys(
            brandToken = brand.token,
            localeKeys = listOf(LocaleKey.FRENCH),
        )
        assertThat(jobPublisher.publishedJobsCount<DeleteProductTranslationOverridesForProductAndLocaleJob>())
            .isEqualTo(1)

        transactor.callPrimaryReadOnly { session ->
            val dbProducts = findAllProductsForBrand(session, brand.token)

            val dbTranslations = dbProducts.single().getDataForLocale(LocaleKey.FRENCH)!!.getTranslations()
            assertThat(dbTranslations.map { it.text }).containsExactlyInAnyOrder(
                "fr:$originalName",
                "fr:$originalDescription",
                "fr:$originalShortDescription",
            )
            assertThat(dbTranslations).allMatch { it.source == TranslationSource.AMAZON }
            assertThat(dbTranslations).allMatch { it.state == Translation.State.TRANSLATED }
        }

        fetchedProduct = brandUser.getProduct(
            productToken = product.token!!,
            includeTranslationOverrides = true,
        )
        assertThat(fetchedProduct.translationOverrides).isEmpty()
    }

    private fun deleteBrandLocaleKeys(
        brandToken: Token<BRAND>,
        localeKeys: List<LocaleKey>,
    ) {
        for (localeKey in localeKeys) {
            serviceEventFixture.deleteBrandTranslationOverrides(brandToken, localeKey)
        }
    }
}
