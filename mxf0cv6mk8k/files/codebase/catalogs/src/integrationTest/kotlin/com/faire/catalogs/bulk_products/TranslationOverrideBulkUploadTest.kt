package com.faire.catalogs.bulk_products

import com.faire.brand.upsertBrandCatalogLocaleKey
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_QUANTITY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MINIMUM_ORDER_QUANTITY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION_ENGLISH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION_FRENCH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION_GERMAN
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_IMAGES
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME_ENGLISH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME_FRENCH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME_GERMAN
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME_SWEDISH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_TOKEN
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_TYPE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.STATUS_V2
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.USD_PRICE_RETAIL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.USD_PRICE_WHOLESALE
import com.faire.catalogs.products.getProduct
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.localization.LocaleKey.Companion.FRENCH
import com.faire.localization.LocaleKey.Companion.GERMAN
import com.faire.product.ProductBuilder
import com.faire.proto.data.BulkProductImportRunLog.EntityAction.ENTITY_CREATED_DRAFT
import com.faire.proto.data.BulkProductImportRunLog.EntityAction.ENTITY_UPDATED
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus.ROW_WARNING
import com.faire.proto.data.Product
import com.faire.proto.data.Product.TranslatableField.DESCRIPTION
import com.faire.proto.data.Product.TranslatableField.NAME
import com.faire.proto.data.TranslationOverride
import com.faire.taxonomy.DefaultTaxonomyTypeTestUtil
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val JOGGERS = "Joggers - Men's"
private const val IMAGE_NAME = "product.jpg"
private const val PRODUCT_NAME_VALUE = "product name"
private const val CATALOG_LOCALE_UPDATE_WARNING = "You've uploaded translations for your default catalog language " +
    "but did not update translations for your other catalog languages. If this was intended, please ignore this message."

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class TranslationOverrideBulkUploadTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var bulkProductsTestBrandUsers: BulkProductsTestBrandUsers

    @Inject
    private lateinit var bulkImportRunResults: BulkImportRunResults

    @Inject
    private lateinit var testBulkProductSheetCreator: TestBulkProductSheetCreator

    @Inject
    private lateinit var defaultTaxonomyTypeTestUtil: DefaultTaxonomyTypeTestUtil

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    private lateinit var brandUser: BrandUserTester

    private val draftProductFields = mapOf(
        STATUS_V2 to "Draft",
        PRODUCT_TYPE to JOGGERS,
        CASE_QUANTITY to 8,
        USD_PRICE_WHOLESALE to 88,
        USD_PRICE_RETAIL to 160,
        MINIMUM_ORDER_QUANTITY to 18,
        PRODUCT_IMAGES to IMAGE_NAME,
    )

    @BeforeEach
    fun setUp() {
        defaultTaxonomyTypeTestUtil.getOrCreateTaxonomyTypeByEnglishName(JOGGERS)
        brandUser = bulkProductsTestBrandUsers.signUpActivatedBrandUser()
    }

    @Test
    @RunJobs
    fun `overrides for several locales that are not catalog locales give a warning and are not saved`() {
        val result = submit(
            draftProductFields + mapOf(
                PRODUCT_NAME_ENGLISH to "english name 2",
                PRODUCT_NAME_GERMAN to "german name 2",
                PRODUCT_NAME_SWEDISH to "swedish name 2",
            ),
        )

        assertThat(result.englishMessagesByProductName(ROW_WARNING).getValue("english name 2")).contains(
            "You’ve uploaded translations for languages that aren’t supported by this version of your " +
                "spreadsheet. Please add the languages in Shop Settings, download the new Bulk Upload spreadsheet, " +
                "and upload your translations again.",
        )
        assertThat(result.successActions("english name 2")).contains(ENTITY_CREATED_DRAFT)
        assertThat(overridesOf(result.product("english name 2"))).isEmpty()
    }

    @Test
    @RunJobs
    fun `updating the English description without the French override gives a warning`() {
        setCatalogLocales(FRENCH)
        val product = seedProductWithFrenchOverrides()

        val result = submit(
            draftProductFields + mapOf(
                PRODUCT_TOKEN to product.token!!,
                PRODUCT_NAME_ENGLISH to PRODUCT_NAME_VALUE,
                PRODUCT_DESCRIPTION_ENGLISH to "product description updated",
                PRODUCT_NAME_FRENCH to "french override",
                PRODUCT_DESCRIPTION_FRENCH to "french override description",
            ),
        )

        assertThat(result.englishMessagesByProductName(ROW_WARNING).getValue(PRODUCT_NAME_VALUE))
            .contains(CATALOG_LOCALE_UPDATE_WARNING)
        assertThat(result.successActions(PRODUCT_NAME_VALUE)).contains(ENTITY_UPDATED)
    }

    @Test
    @RunJobs
    fun `updating the English name without the French override gives a warning`() {
        setCatalogLocales(FRENCH)
        val product = seedProductWithFrenchOverrides()

        val result = submit(
            draftProductFields + mapOf(
                PRODUCT_TOKEN to product.token!!,
                PRODUCT_NAME_ENGLISH to "product name updated",
                PRODUCT_DESCRIPTION_ENGLISH to "product description",
                PRODUCT_NAME_FRENCH to "french override",
                PRODUCT_DESCRIPTION_FRENCH to "french override description",
            ),
        )

        assertThat(result.englishMessagesByProductName(ROW_WARNING).getValue("product name updated"))
            .contains(CATALOG_LOCALE_UPDATE_WARNING)
        assertThat(result.successActions("product name updated")).contains(ENTITY_UPDATED)
    }

    @Test
    @RunJobs
    fun `an override for a locale that is not a catalog locale gives a warning and is not saved`() {
        val result = submit(
            draftProductFields + mapOf(PRODUCT_NAME_ENGLISH to "english name", PRODUCT_NAME_GERMAN to "german name"),
        )

        assertThat(result.englishMessagesByProductName(ROW_WARNING).getValue("english name")).contains(
            "You’ve uploaded translations for a language that isn’t supported by this version of your " +
                "spreadsheet. Please add the language in Shop Settings, download the new Bulk Upload spreadsheet, " +
                "and upload your translations again.",
        )
        assertThat(result.successActions("english name")).contains(ENTITY_CREATED_DRAFT)
        assertThat(overridesOf(result.product("english name"))).isEmpty()
    }

    @Test
    @RunJobs
    fun `a product need not have a description for a description override`() {
        setCatalogLocales(GERMAN, FRENCH)

        val result = submit(
            draftProductFields + mapOf(
                PRODUCT_NAME_ENGLISH to "english name",
                PRODUCT_NAME_FRENCH to "french override name",
                PRODUCT_DESCRIPTION_FRENCH to "french override desc",
            ),
        )

        assertThat(result.successActions("english name")).contains(ENTITY_CREATED_DRAFT)
        assertThat(overridesOf(result.product("english name"))).containsExactlyInAnyOrder(
            OverrideValue(FRENCH, NAME, "french override name"),
            OverrideValue(FRENCH, DESCRIPTION, "french override desc"),
        )
    }

    @Test
    @RunJobs
    fun `a run created with the PRODUCT_NAME column still works after catalog locales are added`() {
        val sheet = testBulkProductSheetCreator.withBrandScope(brandUser.getBrandToken(), brandUser.localeKey) {
            testBulkProductSheetCreator.getProductSheetBytes(
                listOf(draftProductFields + (PRODUCT_NAME to "Test Name")),
            )
        }
        setCatalogLocales(GERMAN, FRENCH)

        val result = bulkImportRunResults.submitSpreadsheet(brandUser, sheet)

        assertThat(result.successActions("Test Name")).contains(ENTITY_CREATED_DRAFT)
    }

    @Test
    @RunJobs
    fun `a brand with default catalog locales sees name and description columns with the language specified`() {
        val product = productBuilderProvider.get().setName(PRODUCT_NAME_VALUE).build(brandUser.brand)

        val exportedRow = testBulkProductSheetCreator.exportProductRows(brandUser, listOf(product.token!!)).single()

        assertThat(exportedRow.keys).contains(PRODUCT_NAME_ENGLISH, PRODUCT_DESCRIPTION_ENGLISH)
    }

    @Test
    @RunJobs
    fun `imported overrides are set for a product`() {
        setCatalogLocales(GERMAN, FRENCH)

        val result = submit(
            draftProductFields + mapOf(
                PRODUCT_NAME_ENGLISH to "english name",
                PRODUCT_NAME_FRENCH to "french name",
                PRODUCT_NAME_GERMAN to "german name",
            ),
        )

        result.assertOverview(productsDraftCreatedCount = 1L)
        assertThat(result.successActions("english name")).contains(ENTITY_CREATED_DRAFT)
        assertThat(overridesOf(result.product("english name"))).containsExactlyInAnyOrder(
            OverrideValue(FRENCH, NAME, "french name"),
            OverrideValue(GERMAN, NAME, "german name"),
        )
    }

    @Test
    @RunJobs
    fun `only overrides filled in on the sheet are modified`() {
        setCatalogLocales(GERMAN, FRENCH)
        val product = seedProduct(
            OverrideValue(FRENCH, NAME, "french override"),
            OverrideValue(GERMAN, NAME, "german override"),
        )

        val overridesBeforeImport = overridesOf(product)

        submit(
            draftProductFields + mapOf(
                PRODUCT_TOKEN to product.token!!,
                PRODUCT_NAME_ENGLISH to "english name",
                PRODUCT_NAME_FRENCH to "french name",
            ),
        )

        val updated = brandUser.getProduct(product.token!!, includeTranslationOverrides = true)
        assertThat(updated.name).isEqualTo("english name")
        assertThat(updated.description).isEqualTo("product description")
        assertThat(overridesOf(updated)).containsExactlyInAnyOrderElementsOf(
            overridesBeforeImport - OverrideValue(FRENCH, NAME, "french override") +
                OverrideValue(FRENCH, NAME, "french name"),
        )
    }

    @Test
    @RunJobs
    fun `bulk upload does not affect existing overrides`() {
        setCatalogLocales(GERMAN, FRENCH)
        val product = seedProductWithFrenchOverrides()

        submit(
            draftProductFields + mapOf(PRODUCT_TOKEN to product.token!!, PRODUCT_NAME_ENGLISH to PRODUCT_NAME_VALUE),
        )

        val updated = brandUser.getProduct(product.token!!, includeTranslationOverrides = true)
        assertThat(updated.name).isEqualTo(PRODUCT_NAME_VALUE)
        assertThat(updated.description).isEqualTo("product description")
        assertThat(overridesOf(updated)).containsExactlyInAnyOrder(
            OverrideValue(FRENCH, NAME, "french override"),
            OverrideValue(FRENCH, DESCRIPTION, "french override description"),
        )
    }

    @Test
    @RunJobs
    fun `name and description overrides can be updated through bulk upload`() {
        setCatalogLocales(GERMAN, FRENCH)
        val product = seedProductWithFrenchOverrides()

        submit(
            draftProductFields + mapOf(
                PRODUCT_TOKEN to product.token!!,
                PRODUCT_NAME_ENGLISH to PRODUCT_NAME_VALUE,
                PRODUCT_NAME_FRENCH to "edit to french override",
                PRODUCT_NAME_GERMAN to "german override",
                PRODUCT_DESCRIPTION_FRENCH to "edit to french override description",
                PRODUCT_DESCRIPTION_GERMAN to "german override description",
            ),
        )

        assertThat(overridesOf(product))
            .containsExactlyInAnyOrder(
                OverrideValue(FRENCH, NAME, "edit to french override"),
                OverrideValue(GERMAN, NAME, "german override"),
                OverrideValue(FRENCH, DESCRIPTION, "edit to french override description"),
                OverrideValue(GERMAN, DESCRIPTION, "german override description"),
            )
    }

    @Test
    @RunJobs
    fun `existing overrides are deleted when entered blank`() {
        setCatalogLocales(GERMAN, FRENCH)
        val product = seedProduct(
            OverrideValue(FRENCH, NAME, "french name override"),
            OverrideValue(FRENCH, DESCRIPTION, "french description override"),
            OverrideValue(GERMAN, NAME, "german name override"),
            OverrideValue(GERMAN, DESCRIPTION, "german description override"),
        )

        submit(
            draftProductFields + mapOf(
                PRODUCT_TOKEN to product.token!!,
                PRODUCT_NAME_ENGLISH to PRODUCT_NAME_VALUE,
                PRODUCT_NAME_FRENCH to "",
                PRODUCT_DESCRIPTION_FRENCH to "",
            ),
        )

        assertThat(overridesOf(product))
            .containsExactlyInAnyOrder(
                OverrideValue(GERMAN, NAME, "german name override"),
                OverrideValue(GERMAN, DESCRIPTION, "german description override"),
            )
    }

    @Test
    @RunJobs
    fun `a blank override for a product without an existing override does not error`() {
        setCatalogLocales(GERMAN, FRENCH)
        val product = seedProduct()

        val result = submit(
            draftProductFields + mapOf(
                PRODUCT_TOKEN to product.token!!,
                PRODUCT_NAME_ENGLISH to "english name rename",
                PRODUCT_DESCRIPTION_ENGLISH to "english description",
                PRODUCT_NAME_FRENCH to "",
                PRODUCT_DESCRIPTION_FRENCH to "",
            ),
        )

        assertThat(result.englishMessagesByProductName()).isEmpty()
        assertThat(result.successActions("english name rename")).containsOnly(ENTITY_UPDATED)
        with(brandUser.getProduct(product.token!!, includeTranslationOverrides = true)) {
            assertThat(name).isEqualTo("english name rename")
            assertThat(description).isEqualTo("english description")
        }
        assertThat(overridesOf(product)).isEmpty()
    }

    @Test
    @RunJobs
    fun `a blank description override for a product with no description does not error`() {
        setCatalogLocales(GERMAN, FRENCH)
        val product = productBuilderProvider.get()
            .setName(PRODUCT_NAME_VALUE)
            .setDescription(null)
            .build(brandUser.brand)

        val result = submit(
            draftProductFields + mapOf(
                PRODUCT_TOKEN to product.token!!,
                PRODUCT_NAME_ENGLISH to PRODUCT_NAME_VALUE,
                PRODUCT_DESCRIPTION_FRENCH to "",
            ),
        )

        assertThat(result.englishMessagesByProductName()).isEmpty()
        assertThat(result.successActions(PRODUCT_NAME_VALUE)).containsOnly(ENTITY_UPDATED)
        assertThat(overridesOf(product)).isEmpty()
    }

    @Test
    @RunJobs
    fun `the exported spreadsheet shows existing overrides`() {
        setCatalogLocales(GERMAN, FRENCH)
        val product = seedProduct(
            OverrideValue(FRENCH, NAME, "french name override"),
            OverrideValue(FRENCH, DESCRIPTION, "french description override"),
            OverrideValue(GERMAN, NAME, "german name override"),
            OverrideValue(GERMAN, DESCRIPTION, "german description override"),
        )

        val exportedRow = testBulkProductSheetCreator.exportProductRows(brandUser, listOf(product.token!!)).single()

        assertThat(exportedRow).containsAllEntriesOf(
            mapOf(
                PRODUCT_NAME_ENGLISH to PRODUCT_NAME_VALUE,
                PRODUCT_NAME_FRENCH to "french name override",
                PRODUCT_NAME_GERMAN to "german name override",
                PRODUCT_DESCRIPTION_ENGLISH to "product description",
                PRODUCT_DESCRIPTION_FRENCH to "french description override",
                PRODUCT_DESCRIPTION_GERMAN to "german description override",
            ),
        )
    }

    private fun seedProductWithFrenchOverrides(): Product {
        return seedProduct(
            OverrideValue(FRENCH, NAME, "french override"),
            OverrideValue(FRENCH, DESCRIPTION, "french override description"),
        )
    }

    private fun seedProduct(vararg overrides: OverrideValue): Product {
        return productBuilderProvider.get()
            .setName(PRODUCT_NAME_VALUE)
            .setDescription("product description")
            .setTranslationOverrides(
                overrides.map { override ->
                    TranslationOverride(
                        fieldName = override.field.name,
                        fieldValue = override.value,
                        locale = override.localeKey.toProto(),
                    )
                },
            )
            .build(brandUser.brand)
    }

    private fun setCatalogLocales(vararg localeKeys: LocaleKey) {
        for (localeKey in localeKeys) {
            serviceEventFixture.upsertBrandCatalogLocaleKey(brandUser.getBrandToken(), localeKey, active = true)
        }
    }

    private fun submit(row: Map<ProductColumnIdentifier, Any>): ImportRunResult {
        return bulkImportRunResults.submit(brandUser, listOf(row), listOf(IMAGE_NAME))
    }

    private fun overridesOf(product: Product): List<OverrideValue> {
        val storedProduct = brandUser.getProduct(product.token!!, includeTranslationOverrides = true)
        return storedProduct.translationOverrides.map { override ->
            OverrideValue(
                localeKey = LocaleKey.fromProto(override.locale!!),
                field = Product.TranslatableField.valueOf(override.fieldName!!),
                value = override.fieldValue,
            )
        }
    }

    private data class OverrideValue(
        val localeKey: LocaleKey,
        val field: Product.TranslatableField,
        val value: String?,
    )
}
