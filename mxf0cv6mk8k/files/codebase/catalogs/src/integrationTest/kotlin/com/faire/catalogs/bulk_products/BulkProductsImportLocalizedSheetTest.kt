package com.faire.catalogs.bulk_products

import com.faire.address.Country
import com.faire.brand.upsertBrandCatalogLocaleKey
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_QUANTITY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MADE_IN_COUNTRY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MINIMUM_ORDER_QUANTITY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MIN_ORDER_QUANTITY_TYPE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_1_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_1_VALUE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_2_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_2_VALUE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION_FRENCH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_IMAGES
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME_ENGLISH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME_FRENCH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_TYPE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SELLING_METHOD
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.STATUS_V2
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.USD_PRICE_RETAIL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.USD_PRICE_WHOLESALE
import com.faire.catalogs.bulk_products.endpoint.BrandBulkProductTemplatesAction
import com.faire.catalogs.bulk_products.errors.service.getError
import com.faire.catalogs.bulk_products.service.BulkUploaderLocalizedStrings
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008
import com.faire.catalogs.products.getProduct
import com.faire.common.mapToSet
import com.faire.core.event.ServiceEventFixture
import com.faire.core.localization.RealExplicitLocaleStringTranslatorOverrideModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.localization.LocaleKey.Companion.ENGLISH_AU
import com.faire.localization.LocaleKey.Companion.ENGLISH_CA
import com.faire.localization.LocaleKey.Companion.ENGLISH_GB
import com.faire.localization.LocaleKey.Companion.ENGLISH_NZ
import com.faire.localization.LocaleKey.Companion.FRENCH
import com.faire.localization.LocaleKey.Companion.GERMAN
import com.faire.localization.StringTranslator
import com.faire.localization.prefixWithLocale
import com.faire.product.ProductBuilder
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.data.BulkProductImportRunLog.EntityAction.ENTITY_CREATED
import com.faire.proto.data.BulkProductImportRunLog.EntityAction.ENTITY_CREATED_DRAFT
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus.ERROR_INVALID_ROW
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.settings.LocalizationSetting.BRAND_AVAILABLE_LOCALES_V2
import com.faire.settings.LocalizationSetting.PENDING_LOCALES
import com.faire.settings.LocalizationSetting.SUPPORTED_LOCALES
import com.faire.settings.Settings
import com.faire.settings.SettingsMutator
import com.faire.taxonomy.DefaultTaxonomyTypeTestUtil
import com.faire.test.RunJobs
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.inject.ReusableTestModule
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import okio.Buffer
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val VALID_DATA_OPTION_KEY = "xlsx_bulk_uploader.error.valid_data_option"

private object BulkProductsImportLocalizedSheetTestModule : ReusableTestModule() {
    override fun configure() {
        install(Modules.override(TestCatalogsAppModule).with(RealExplicitLocaleStringTranslatorOverrideModule))
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BulkProductsImportLocalizedSheetTest {
    @MiskTestModule
    private val module = BulkProductsImportLocalizedSheetTestModule

    @Inject
    private lateinit var bulkProductsTestBrandUsers: BulkProductsTestBrandUsers

    @Inject
    private lateinit var bulkImportRunResults: BulkImportRunResults

    @Inject
    private lateinit var testBulkProductSheetCreator: TestBulkProductSheetCreator

    @Inject
    private lateinit var bulkUploaderLocalizedStrings: BulkUploaderLocalizedStrings

    @Inject
    private lateinit var stringTranslator: StringTranslator

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var settings: Settings

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var stringTranslatorFactory: StringTranslator.Factory

    @Inject
    private lateinit var defaultTaxonomyTypeTestUtil: DefaultTaxonomyTypeTestUtil

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @BeforeEach
    fun setUp() {
        val locales = setOf(FRENCH, GERMAN)
        settingsMutator.writeSingleValue(PENDING_LOCALES, locales)
        settingsMutator.writeSingleValue(SUPPORTED_LOCALES, locales)
        settingsMutator.writeSingleValue(BRAND_AVAILABLE_LOCALES_V2, locales)
    }

    @Test
    @RunJobs
    fun `unknown product type logs an error that points to the data options tab`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, false)
        val frenchBrandUser = bulkProductsTestBrandUsers.signUpActivatedBrandUser(FRENCH)
        val french = stringTranslatorFactory.create(FRENCH)

        val result = bulkImportRunResults.submit(
            frenchBrandUser,
            listOf(
                mapOf(
                    STATUS_V2 to french.get("xlsx_bulk_uploader.product_or_option_status.draft_v2"),
                    PRODUCT_NAME to "Baby Yoda Robe",
                    PRODUCT_TYPE to "INVALID_TYPE",
                ),
            ),
        )

        result.assertOverview(productsWithErrorsCount = 1L)
        val errorArgs = mapOf(
            "value" to "INVALID_TYPE",
            "column" to french.get("xlsx_bulk_uploader.product_type_header"),
            "tab" to french.get("xlsx_bulk_uploader.sheets.data_options"),
        )
        with(result.entityLogs.single { it.status == ERROR_INVALID_ROW }) {
            assertThat(productName).isEqualTo("Baby Yoda Robe")
            assertThat(englishStatusMessage)
                .isEqualTo(stringTranslatorFactory.create(LocaleKey.ENGLISH).get(VALID_DATA_OPTION_KEY, errorArgs))
            assertThat(statusMessage).isEqualTo(french.get(VALID_DATA_OPTION_KEY, errorArgs))
        }
    }

    @Test
    @RunJobs
    fun `non standard option name works with non-English Multiple syntax`() {
        defaultTaxonomyTypeTestUtil.getOrCreateDefaultTaxonomyType()
        val germanBrandUser = bulkProductsTestBrandUsers.signUpActivatedBrandUser(GERMAN)
        val german = stringTranslatorFactory.create(GERMAN)
        val multiple = german.get("xlsx_bulk_uploader.data_options.multiple").uppercase()

        val result = bulkImportRunResults.submit(
            germanBrandUser,
            listOf(
                mapOf(
                    PRODUCT_NAME to "Candy",
                    STATUS_V2 to german.get("xlsx_bulk_uploader.product_or_option_status.draft_v2"),
                    PRODUCT_TYPE to DefaultTaxonomyTypeTestUtil.DEFAULT_TAXONOMY_TYPE_NAME,
                    PRODUCT_DESCRIPTION to "Some Description",
                    USD_PRICE_WHOLESALE to 10,
                    USD_PRICE_RETAIL to 19.99,
                    OPTION_1_NAME to "Falvour|$multiple",
                    OPTION_1_VALUE to "Sweet,Sour",
                    CASE_QUANTITY to 6,
                    MINIMUM_ORDER_QUANTITY to 18,
                    MIN_ORDER_QUANTITY_TYPE to german.get("xlsx_bulk_uploader.case_pack_moq_type"),
                ),
            ),
        )

        result.assertOverview(productsDraftCreatedCount = 1L, productsWithWarningsCount = 1L)
        assertThat(result.product("Candy").options.map { it.variationMap() })
            .containsExactlyInAnyOrder(mapOf("Falvour" to "Sweet"), mapOf("Falvour" to "Sour"))
    }

    @Test
    @RunJobs
    fun `error is received when a sheet with a different locale is imported`() {
        val englishBrandToken = bulkProductsTestBrandUsers.signUpActivatedBrandUser().getBrandToken()
        val englishSheet = testBulkProductSheetCreator.withBrandScope(englishBrandToken, LocaleKey.ENGLISH) {
            testBulkProductSheetCreator.getProductSheetBytes(
                listOf(mapOf(PRODUCT_NAME to "Cat Blanket", STATUS_V2 to "Draft")),
            )
        }
        val frenchBrandUser = bulkProductsTestBrandUsers.signUpActivatedBrandUser(FRENCH)

        val result = bulkImportRunResults.submitSpreadsheet(frenchBrandUser, englishSheet)

        val expectedError = testBulkProductSheetCreator.withBrandScope(frenchBrandUser.getBrandToken(), FRENCH) {
            stringTranslator.getError(
                "xlsx_bulk_uploader.error.missing_product_sheet",
                bulkUploaderLocalizedStrings.getProducts(localeKey = FRENCH),
                stringTranslator.getLanguageName(language = FRENCH.language).replaceFirstChar { it.uppercase() },
            )
        }
        result.assertOverview(fileIsInvalid = true)
        with(result.runLogs.single()) {
            assertThat(englishStatusMessage).isEqualTo(expectedError.englishMessage)
            assertThat(statusMessage).isEqualTo(expectedError.localizedMessage).isNotEqualTo(englishStatusMessage)
        }
    }

    @Test
    @RunJobs
    fun `default English size option can be used for a non-English brand`() {
        defaultTaxonomyTypeTestUtil.getOrCreateDefaultTaxonomyType()
        val frenchBrandUser = bulkProductsTestBrandUsers.signUpActivatedBrandUser(FRENCH)
        val french = stringTranslatorFactory.create(FRENCH)

        val result = bulkImportRunResults.submit(
            frenchBrandUser,
            listOf(
                mapOf(
                    PRODUCT_NAME_FRENCH to "Test product",
                    STATUS_V2 to french.get("xlsx_bulk_uploader.product_or_option_status.published"),
                    PRODUCT_TYPE to DefaultTaxonomyTypeTestUtil.DEFAULT_TAXONOMY_TYPE_NAME.prefixWithLocale(FRENCH),
                    SELLING_METHOD to french.get("xlsx_bulk_uploader.open_sizing_selling_method"),
                    MINIMUM_ORDER_QUANTITY to "1",
                    CASE_QUANTITY to "1",
                    USD_PRICE_WHOLESALE to "50",
                    USD_PRICE_RETAIL to "75",
                    PRODUCT_IMAGES to "jeans.jpg",
                    OPTION_1_NAME to "Size",
                    OPTION_1_VALUE to "Grande",
                ),
            ),
            listOf("jeans.jpg"),
        )

        assertThat(result.successActions("Test product")).isNotEmpty().containsOnly(ENTITY_CREATED)
    }

    @Test
    @RunJobs
    fun `prepack can be created for a non-English brand`() {
        defaultTaxonomyTypeTestUtil.getOrCreateDefaultTaxonomyType()
        val frenchBrandUser = bulkProductsTestBrandUsers.signUpActivatedBrandUser(FRENCH)
        val french = stringTranslatorFactory.create(FRENCH)

        val result = bulkImportRunResults.submit(
            frenchBrandUser,
            listOf(
                mapOf(
                    STATUS_V2 to french.get("xlsx_bulk_uploader.product_or_option_status.draft_v2"),
                    PRODUCT_NAME to "Leggings",
                    PRODUCT_TYPE to DefaultTaxonomyTypeTestUtil.DEFAULT_TAXONOMY_TYPE_NAME.prefixWithLocale(FRENCH),
                    OPTION_1_NAME to "TaIlLe   |   LoT",
                    OPTION_1_VALUE to "1-2-2-1; XS-S-M-L",
                    CASE_QUANTITY to "1",
                    MINIMUM_ORDER_QUANTITY to "1",
                    MIN_ORDER_QUANTITY_TYPE to french.get("xlsx_bulk_uploader.case_pack_moq_type"),
                    OPTION_2_NAME to "Couleur   |  MuLtIple",
                    OPTION_2_VALUE to "Rouge , Bleue",
                ),
            ),
            listOf("legging_1.jpg"),
        )

        result.assertOverview(productsDraftCreatedCount = 1L, productsWithWarningsCount = 1L)
        val sizes = listOf("XS", "S", "M", "L")
        with(result.product("Leggings")) {
            assertThat(lifecycleState).isEqualTo(DRAFT)
            assertThat(options.map { it.name }).containsExactlyInAnyOrderElementsOf(
                listOf("Rouge", "Bleue").flatMap { color -> sizes.map { "$color / $it" } },
            )
            val optionNamesByToken = options.associate { it.token to it.name }
            val prepackOptionNames = result.prepacksByProductName.getValue("Leggings").map { prepack ->
                prepack.items.mapToSet { optionNamesByToken[it.productOptionToken] }
            }
            assertThat(prepackOptionNames).containsExactlyInAnyOrder(
                sizes.mapToSet { "Rouge / $it" },
                sizes.mapToSet { "Bleue / $it" },
            )
        }
    }

    @Test
    @RunJobs
    fun `country names are localized in the exported catalog for a non-English brand`() {
        val frenchBrandUser = bulkProductsTestBrandUsers.signUpActivatedBrandUser(FRENCH)
        val product = productBuilderProvider.get()
            .setName("French Jeans")
            .setMadeInCountry(Country.USA)
            .build(frenchBrandUser.brand)

        val row = testBulkProductSheetCreator.exportProductRows(frenchBrandUser, listOf(product.token!!)).single()

        assertThat(row[MADE_IN_COUNTRY]).isEqualTo("États-Unis")
    }

    @Test
    @RunJobs
    fun `a French catalog can be exported and re-imported without changes`() {
        defaultTaxonomyTypeTestUtil.getOrCreateDefaultTaxonomyType()
        val frenchBrandUser = bulkProductsTestBrandUsers.signUpActivatedBrandUser(FRENCH)
        val french = stringTranslatorFactory.create(FRENCH)
        val productToken = bulkImportRunResults.submit(
            frenchBrandUser,
            listOf(
                mapOf(
                    PRODUCT_NAME_FRENCH to "Test product",
                    PRODUCT_DESCRIPTION_FRENCH to "Description du produit",
                    STATUS_V2 to french.get("xlsx_bulk_uploader.product_or_option_status.published"),
                    PRODUCT_TYPE to DefaultTaxonomyTypeTestUtil.DEFAULT_TAXONOMY_TYPE_NAME.prefixWithLocale(FRENCH),
                    SELLING_METHOD to french.get("xlsx_bulk_uploader.by_the_case_selling_method"),
                    MINIMUM_ORDER_QUANTITY to "2",
                    CASE_QUANTITY to "2",
                    USD_PRICE_WHOLESALE to "50",
                    USD_PRICE_RETAIL to "75",
                    PRODUCT_IMAGES to "jeans.jpg",
                ),
            ),
            listOf("jeans.jpg"),
        ).product("Test product").token!!
        val productBeforeReimport = frenchBrandUser.getProduct(productToken)

        bulkImportRunResults.submitSpreadsheet(
            frenchBrandUser,
            testBulkProductSheetCreator.exportProductSheetBytes(frenchBrandUser, listOf(productToken)),
        ).assertOverview(productsUnchangedCount = 1L)

        assertThat(frenchBrandUser.getProduct(productToken)).isEqualTo(productBeforeReimport)
    }

    @Test
    fun `the import template has a localized product sheet for every supported locale`() {
        defaultTaxonomyTypeTestUtil.getOrCreateDefaultTaxonomyType()
        for (locale in listOf(LocaleKey.ENGLISH) + settings.get(SUPPORTED_LOCALES)) {
            val brandUser = bulkProductsTestBrandUsers.signUpActivatedBrandUser(locale)
            val template = Buffer()
            brandUser.action<BrandBulkProductTemplatesAction>().importTemplate(brandUser.brandToken).body!!
                .writeTo(template)

            val sheetNames = XSSFWorkbook(template.inputStream()).use { workbook ->
                workbook.map { it.sheetName }
            }

            assertThat(sheetNames).`as`(locale.toString()).contains(bulkUploaderLocalizedStrings.getProducts(locale))
        }
    }

    @Test
    @RunJobs
    fun `a GBR brand with an ENGLISH_GB owner gets the product name from the PRODUCT_NAME_ENGLISH column`() {
        assertCountryQualifiedLocaleReadsEnglishName(Country.GBR, CurrencyUnit.GBP, ENGLISH_GB)
    }

    @Test
    @RunJobs
    fun `an AUS brand with an ENGLISH_AU owner gets the product name from the PRODUCT_NAME_ENGLISH column`() {
        assertCountryQualifiedLocaleReadsEnglishName(Country.AUS, CurrencyUnit.AUD, ENGLISH_AU)
    }

    @Test
    @RunJobs
    fun `an NZL brand with an ENGLISH_NZ owner gets the product name from the PRODUCT_NAME_ENGLISH column`() {
        assertCountryQualifiedLocaleReadsEnglishName(Country.NZL, CurrencyUnit.NZD, ENGLISH_NZ)
    }

    @Test
    @RunJobs
    fun `a CAN brand with an ENGLISH_CA owner gets the product name from the PRODUCT_NAME_ENGLISH column`() {
        assertCountryQualifiedLocaleReadsEnglishName(Country.CAN, CurrencyUnit.CAD, ENGLISH_CA)
    }

    private fun assertCountryQualifiedLocaleReadsEnglishName(
        country: Country,
        shopCurrency: CurrencyUnit,
        localeKey: LocaleKey,
    ) {
        settingsMutator.writeSingleValue(
            SUPPORTED_LOCALES,
            setOf(LocaleKey.ENGLISH, ENGLISH_GB, ENGLISH_AU, ENGLISH_NZ, ENGLISH_CA, FRENCH),
        )
        defaultTaxonomyTypeTestUtil.getOrCreateDefaultTaxonomyType()
        val countryBrandUser = bulkProductsTestBrandUsers.signUpActivatedBrandUser(localeKey) {
            setBasedIn(country).setShopCurrency(shopCurrency)
        }
        serviceEventFixture.upsertBrandCatalogLocaleKey(countryBrandUser.getBrandToken(), localeKey, active = true)

        val result = bulkImportRunResults.submit(
            countryBrandUser,
            listOf(
                mapOf(
                    STATUS_V2 to "Draft",
                    PRODUCT_NAME_ENGLISH to "Country Product",
                    PRODUCT_TYPE to DefaultTaxonomyTypeTestUtil.DEFAULT_TAXONOMY_TYPE_NAME,
                ),
            ),
        )

        val messages = result.entityLogs.mapNotNull { it.englishStatusMessage } +
            result.runLogs.mapNotNull { it.englishStatusMessage }
        assertThat(messages).noneMatch { it.contains("Required fields are missing") }
        assertThat(result.successActions("Country Product")).contains(ENTITY_CREATED_DRAFT)
    }
}
