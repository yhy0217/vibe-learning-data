package com.faire.catalogs.products

import com.faire.address.Country
import com.faire.brands.BrandEvent
import com.faire.catalogs.CatalogsCRUDApiHelper
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionVariationTable
import com.faire.catalogs.persistence.entities.DbCatalogProductVariationMapEntryTable
import com.faire.catalogs.persistence.entities.DbCatalogProductVariationMapEntryValue_DbLocalizedDataTable
import com.faire.catalogs.persistence.entities.DbCatalogProductVariationMapEntry_DbLocalizedDataTable
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.service.InternalProductManager
import com.faire.catalogs.products.service.ProductValidator
import com.faire.catalogs.products.service.ProductVariationManager
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.updateProduct
import com.faire.core.cache.LocaleSpecificWireAdapter
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.TRANSLATIONS
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.fieldmask.FieldMaskTree
import com.faire.core.protos.toBrandProductOptionUpdate
import com.faire.core.protos.toBrandProductUpdate
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.ProductBuilder
import com.faire.product.ProductCreationSource
import com.faire.product.ProductUpdate
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.languages.Language
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsProductVariationLocalizationTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var productValidator: ProductValidator

    @Inject
    private lateinit var internalProductManager: InternalProductManager

    @Inject
    private lateinit var catalogsCRUDApiHelper: CatalogsCRUDApiHelper

    @Inject
    private lateinit var productVariationManager: ProductVariationManager

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var localeSpecificWireAdapterFactory: LocaleSpecificWireAdapter.Factory

    private lateinit var brandUserTester: BrandUserTester
    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        brandUserTester = brandUserTesterFactory.signUp(brand)
    }

    // Fix for FD-118133: Duplicate key entry due to product variation map entry localized casing
    @Test
    @RunJobs([TRANSLATIONS])
    fun `updating variation map will not fail on localized name duplicate entry error`() {
        val germanBrand = brandBuilderProvider.get().build()
        brandUserTesterFactory.signUp(
            brand = germanBrand,
            localeKey = LocaleKey.GERMAN,
        )

        val productToken = productBuilderProvider.get()
            .setLocaleKey(LocaleKey.GERMAN)
            .withVariations(
                listOf(
                    ProductVariation("color", "red"),
                    ProductVariation("size", "L"),
                ),
            )
            .build(germanBrand).token!!

        transactor.callPrimary { session ->
            // Set English translated text to differ slightly from original locale text
            val dbLocalizedVariationMapEntries = session.withoutIndexChecking {
                session.createYawnCriteria(DbCatalogProductVariationMapEntry_DbLocalizedDataTable).list()
            }
            val dbEnglishTranslation =
                dbLocalizedVariationMapEntries.firstOrNull { it.language == Language.ENG }!!.nameTranslation
            dbEnglishTranslation.setText(session, "Color")

            // Use locale key different from the locale the product was created in
            val localeKey = LocaleKey(Country.USA, Language.ENG)

            val localeSpecificWireAdapter = localeSpecificWireAdapterFactory.create(localeKey)
            val dbProduct = ProductQueries.findByToken(session, productToken)
            val product = localeSpecificWireAdapter.toWire(dbProduct)

            val validatedProduct = productValidator.validateInputProductForUpdate(
                product = product.toBrandProductUpdate(),
                productCreationSource = null,
            )

            productVariationManager.validateAndUpdateProductVariationMap(
                session = session,
                dbProduct = dbProduct,
                product = validatedProduct.data,
                localeKey = localeKey,
                updateMask = FieldMaskTree.allFields(),
            )
        }
    }

    // Fix for FD-115834: Product variation validation error on internal price update, details below
    // https://www.notion.so/faire/FD-115834-Product-Variation-Localization-Casing-Madness-caf0bdadb0264c93bc9205efd4628408
    @Test
    fun `updating variation map will not fail on localized name case sensitive post validation`() {
        val germanBrand = brandBuilderProvider.get().build()
        brandUserTesterFactory.signUp(
            brand = germanBrand,
            localeKey = LocaleKey.GERMAN,
        )

        val productToken = productBuilderProvider.get()
            .setLocaleKey(LocaleKey.GERMAN)
            .withVariations(
                listOf(
                    ProductVariation("color", "red"),
                ),
            )
            .build(germanBrand).token!!

        transactor.callPrimary { session ->
            // Set English translated text to differ slightly from original locale text
            val dbLocalizedVariationMapEntries = session.withoutIndexChecking {
                session.createYawnCriteria(DbCatalogProductVariationMapEntry_DbLocalizedDataTable).list()
            }
            val dbEnglishVariationMapEntry =
                dbLocalizedVariationMapEntries.firstOrNull { it.language == Language.ENG }!!.nameTranslation
            dbEnglishVariationMapEntry.setText(session, "Color")

            val dbLocalizedVariationMapValues = session.withoutIndexChecking {
                session.createYawnCriteria(DbCatalogProductVariationMapEntryValue_DbLocalizedDataTable).list()
            }
            val dbEnglishVariationMapEntryValue =
                dbLocalizedVariationMapValues.firstOrNull { it.language == Language.ENG }!!.valueTranslation
            dbEnglishVariationMapEntryValue.setText(session, "Red")
        }

        val product = transactor.callPrimary { session ->
            // Use locale key different from the locale the product was created in
            val localeKey = LocaleKey(Country.USA, Language.ENG)

            val localeSpecificWireAdapter = localeSpecificWireAdapterFactory.create(localeKey)
            val dbProduct = ProductQueries.findByToken(session, productToken)
            localeSpecificWireAdapter.toWire(dbProduct).toBrandProductUpdate()
        }

        catalogsCRUDApiHelper.updateProduct(product)

        transactor.callPrimary { session ->
            val dbProductVariationMapEntry = session.withoutIndexChecking {
                session.createYawnCriteria(DbCatalogProductVariationMapEntryTable).uniqueResult()
            }!!

            assertThat(dbProductVariationMapEntry.name.isRawNameEqual("color")).isTrue()
            assertThat(dbProductVariationMapEntry.values.single()).isEqualTo("Red")

            val dbProductVariation = session.withoutIndexChecking {
                session.createYawnCriteria(DbCatalogProductOptionVariationTable).uniqueResult()
            }!!

            assertThat(dbProductVariation.name).isEqualTo("color")
            assertThat(dbProductVariation.value).isEqualTo("red")
        }
    }

    @Test
    fun `internal update product with duplicate ENG locale variation value`() {
        val germanBrand = brandBuilderProvider.get().build(catalogLocaleKey = LocaleKey.GERMAN)
        brandUserTesterFactory.signUp(
            brand = germanBrand,
            localeKey = LocaleKey.GERMAN,
        )

        val productToken = productBuilderProvider.get()
            .setLocaleKey(LocaleKey.GERMAN)
            .withVariations(
                listOf(
                    ProductVariation("color", "Soprano C"),
                    ProductVariation("color", "Soprano D"),
                ),
            )
            .build(germanBrand).token!!

        transactor.callPrimary { session ->
            // Set English translated text for both variation values to be the same
            val dbLocalizedVariationMapValues = session.withoutIndexChecking {
                session.createYawnCriteria(DbCatalogProductVariationMapEntryValue_DbLocalizedDataTable).list()
            }
            val dbTranslations = dbLocalizedVariationMapValues.filter { it.language == Language.ENG }
                .map { it.valueTranslation }
            for (dbTranslation in dbTranslations) {
                dbTranslation.setText(session, "Soprano")
            }

            val localeSpecificWireAdapter = localeSpecificWireAdapterFactory.create(LocaleKey.GERMAN)
            val dbProduct = ProductQueries.findByToken(session, productToken)
            val product = localeSpecificWireAdapter.toWire(dbProduct)

            // does not throw
            internalProductManager.updateProductInSessionInternal(
                session,
                ProductUpdate(
                    product = product.toBrandProductUpdate(),
                    optionsToUpdate = product.options.map { it.toBrandProductOptionUpdate() },
                ),
                source = ProductCreationSource.UNKNOWN,
            )
        }
    }

    @Test
    fun `updating variation map to entry with different capitalization replaces that entry`() {
        val product = productBuilderProvider.get()
            .withVariations(
                listOf(
                    ProductVariation("color", "red"),
                ),
            )
            .build(brand)

        brandUserTester.updateProduct(
            product.toBrandProductUpdate().copy(
                variationMap = product.variationMap!!.copy(
                    entries = listOf(
                        ProductVariationMap.Entry("color", listOf("Red")),
                    ),
                ),
            ),
        )

        val updatedProduct = brandUserTester.getProduct(product.token!!)
        assertThat(updatedProduct.variationMap!!.entries.single().entryValues.single().value_).isEqualTo("Red")
    }

    @Test
    fun `can't update variation map to contain entries with names that differ only by capitalization`() {
        val product = productBuilderProvider.get()
            .withVariations(
                listOf(
                    ProductVariation("color", "red"),
                ),
            )
            .build(brand)

        assertThatThrownBy {
            brandUserTester.updateProduct(
                product.toBrandProductUpdate().copy(
                    variationMap = product.variationMap!!.copy(
                        entries = listOf(
                            ProductVariationMap.Entry("color", listOf("Red")),
                            ProductVariationMap.Entry("color", listOf("red")),
                        ),
                    ),
                ),
            )
        }.hasMessageContaining("Product cannot have duplicate case-insensitive variations")
    }
}
