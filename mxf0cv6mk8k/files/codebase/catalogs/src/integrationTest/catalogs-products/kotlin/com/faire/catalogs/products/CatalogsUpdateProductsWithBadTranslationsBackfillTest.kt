package com.faire.catalogs.products

import app.cash.backfila.embedded.Backfila
import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.backfila.client.runBackfill
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.images.uploadImage
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.backfill.CatalogsUpdateProductsWithBadTranslationsBackfill
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.applyIf
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.TRANSLATIONS
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.localization.LocaleKey
import com.faire.localization.LocaleKey.Companion.ENGLISH
import com.faire.localization.LocaleKey.Companion.FRENCH
import com.faire.localization.LocaleKey.Companion.GERMAN
import com.faire.localization.TranslationSource
import com.faire.localization.getIsoTwoLetter
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationType
import com.faire.proto.languages.Language
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import okio.ByteString
import okio.ByteString.Companion.encode
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test

private const val PRODUCT_TOKENS_PARAMETER = "productTokens"

@MiskTest(startService = true)
@TagProductArea(ProductArea.TRANSLATIONS)
internal class CatalogsUpdateProductsWithBadTranslationsBackfillTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `backfill can fix mixed products`() {
        // Null Brand Catalog Locale, Brand portal language is French.
        // Some products have an original locale key of FRENCH, others have ENGLISH
        // Since brand locale defaults to ENGLISH The FRENCH products' original locale key should be reset to ENGLISH
        val (mixedBrandUser, mixedProducts) = createMixedBrandAndProducts(
            brandUserLocaleKey = FRENCH,
        )
        mixedBrandUser.assertMixedProductTranslationsHaveNotBeenFixed(
            brandUserLocaleKey = FRENCH,
            mixedProducts = mixedProducts,
        )

        runBackfill(
            dryRun = true,
            parameters = mapOf(PRODUCT_TOKENS_PARAMETER to mixedProducts.joinToString(" ") { it.token!! }.encode()),
        )

        mixedBrandUser.assertMixedProductTranslationsHaveNotBeenFixed(
            brandUserLocaleKey = FRENCH,
            mixedProducts = mixedProducts,
        )

        runBackfill(
            dryRun = false,
            parameters = mapOf(PRODUCT_TOKENS_PARAMETER to mixedProducts.joinToString(" ") { it.token!! }.encode()),
        )

        mixedBrandUser.assertMixedProductTranslationsHaveBeenFixed(
            mixedProducts = mixedProducts,
        )
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `backfill updates correct products from correct brands`() {
        // Brand portal language is German, but the products' original locale key is ENGLISH
        // The products' original locale key should be reset to GERMAN
        val (brandUser, products) = createBrandAndProducts(
            brandLocaleKey = GERMAN,
            productLocaleKey = ENGLISH,
            productCount = 1,
            hasCustomization = true,
        )
        brandUser.checkProducts(
            products = products,
            brandLocaleKey = GERMAN,
            expectedOriginalLocaleKey = ENGLISH,
            hasCustomization = true,
        )

        // Brand portal language is French, but the products' original locale key is ENGLISH
        // To test that the backfill only affects the given list of products, we'll exclude this brand's products from
        // PRODUCT_TOKENS_PARAMETER.
        val (excludedBrandUser, excludedProducts) = createBrandAndProducts(
            brandLocaleKey = FRENCH,
            productLocaleKey = ENGLISH,
            productCount = 1,
        )
        excludedBrandUser.checkProducts(
            products = excludedProducts,
            brandLocaleKey = FRENCH,
            expectedOriginalLocaleKey = ENGLISH,
        )

        // Brand portal language is English, but the products' original locale key is GERMAN
        // The products' original locale key should be reset to ENGLISH
        val (englishBrandUser, englishProducts) = createBrandAndProducts(
            brandLocaleKey = ENGLISH,
            productLocaleKey = GERMAN,
            productCount = 6,
            preorderable = true,
        )
        englishBrandUser.checkProducts(
            products = englishProducts,
            brandLocaleKey = ENGLISH,
            expectedOriginalLocaleKey = GERMAN,
        )

        // Added in backend PR #40747 as a regression test
        val (untranslatedBrandUser, untranslatedProducts) = createBrandAndProducts(
            brandLocaleKey = FRENCH,
            productLocaleKey = ENGLISH,
            productCount = 1,
        )
        val untranslatedProduct = untranslatedProducts.single()
        useUntranslatedNameAndDescription(untranslatedProduct)
        checkUntranslatedProduct(untranslatedProduct)

        val productTokens = listOf(
            products,
            englishProducts,
            untranslatedProducts,
        ).flatten()
            .joinToString(" ") { it.token!! }
            .encode()

        runBackfill(
            dryRun = true,
            parameters = mapOf(PRODUCT_TOKENS_PARAMETER to productTokens),
        )

        // Dry run should not have updated any products
        brandUser.checkProducts(
            products = products,
            brandLocaleKey = GERMAN,
            expectedOriginalLocaleKey = ENGLISH,
            hasCustomization = true,
        )
        excludedBrandUser.checkProducts(
            products = excludedProducts,
            brandLocaleKey = FRENCH,
            expectedOriginalLocaleKey = ENGLISH,
        )
        englishBrandUser.checkProducts(
            products = englishProducts,
            brandLocaleKey = ENGLISH,
            expectedOriginalLocaleKey = GERMAN,
        )
        checkUntranslatedProduct(untranslatedProduct)

        runBackfill(
            dryRun = false,
            parameters = mapOf(PRODUCT_TOKENS_PARAMETER to productTokens),
        )

        // Wet run should have updated eligible products
        brandUser.checkProducts(
            products = products,
            brandLocaleKey = GERMAN,
            // translated from ENGLISH to GERMAN
            expectedOriginalLocaleKey = ENGLISH,
            hasCustomization = true,
        )
        excludedBrandUser.checkProducts(
            products = excludedProducts,
            brandLocaleKey = FRENCH,
            // still ENGLISH, since these products were not included in backfill
            expectedOriginalLocaleKey = ENGLISH,
        )
        englishBrandUser.checkProducts(
            products = englishProducts,
            brandLocaleKey = ENGLISH,
            // translated from GERMAN to ENGLISH
            expectedOriginalLocaleKey = ENGLISH,
        )
        untranslatedBrandUser.checkProduct(
            product = untranslatedProducts.single(),
            brandLocaleKey = FRENCH,
            // translated from ENGLISH to FRENCH
            expectedOriginalLocaleKey = ENGLISH,
            checkOverride = false,
            wasOriginallyUntranslated = true,
        )

        // Re-pointing the source locale must never leave a column with two source=USER rows, which dead-letters
        // BatchProcessMachineTranslationResultsJobHandler via getSource().uniqueResult().
        (products + englishProducts + untranslatedProducts).forEach(::assertAtMostOneUserSourcePerColumn)
    }

    private fun assertAtMostOneUserSourcePerColumn(product: Product) {
        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token!!)
            assertThat(dbProduct.localizedData.count { it.nameTranslation.source == TranslationSource.USER })
                .isLessThanOrEqualTo(1)
            assertThat(dbProduct.localizedData.count { it.descriptionTranslation?.source == TranslationSource.USER })
                .isLessThanOrEqualTo(1)
            assertThat(dbProduct.localizedData.count { it.shortDescriptionTranslation?.source == TranslationSource.USER })
                .isLessThanOrEqualTo(1)
        }
    }

    @Test
    @RunJobs
    fun `backfill won't erase existing variation value image`() {
        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get()
            .setName("Shrek T-Shirt")
            .setLifecycleState(PUBLISHED)
            .setUnitMultiplier(12L)
            .setProductOptions(
                listOf(
                    ProductOption(
                        lifecycleState = PUBLISHED,
                        variations = listOf(ProductVariation("Color", "red")),
                        wholesalePriceCents = 10_00L,
                        retailPriceCents = 19_99L,
                    ),
                ),
            )
            .build(brand)

        val brandUser = brandUserTesterFactory.signUp(brand)
        val updatedColorVariationEntry = brandUser.addImageToColorVariationValue(
            productToken = product.token!!,
            colorValue = "red",
            image = brandUser.uploadImage(),
        )

        val productTokens = product.token!!.encode()

        assertThat(updatedColorVariationEntry.entryValues.single { it.value_ == "red" }.image).isNotNull()

        runBackfill(
            dryRun = false,
            parameters = mapOf(PRODUCT_TOKENS_PARAMETER to productTokens),
        )

        val fetchedProduct = brandUser.getProduct(product.token!!)
        assertThat(fetchedProduct.variationMap!!.entries.single { it.type == ProductVariationType.COLOR }.entryValues)
            .isEqualTo(updatedColorVariationEntry.entryValues)
    }

    private fun createBrandAndProducts(
        brandLocaleKey: LocaleKey,
        productLocaleKey: LocaleKey,
        productCount: Long,
        preorderable: Boolean = false,
        hasCustomization: Boolean = false,
    ): Pair<BrandUserTester, List<Product>> {
        val brand = brandBuilderProvider.get().build()
        val brandUser = brandUserTesterFactory.signUp(brand)
        brandUser.setLocale(brandLocaleKey)
        val products = (1..productCount).map { index ->
            createProduct(
                brand,
                productLocaleKey,
                preorderable = preorderable,
                hasCustomization = hasCustomization,
                index = index,
            )
        }

        return brandUser to products
    }

    private fun createProduct(
        brand: BrandEvent,
        localeKey: LocaleKey,
        preorderable: Boolean,
        hasCustomization: Boolean,
        index: Long,
    ): Product {
        return productBuilderProvider.get()
            .setName("Name $index")
            .setDescription("Description $index")
            .setShortDescription("Short description $index")
            .setLocaleKey(localeKey)
            .applyIf(index > 1) {
                for (optionIndex in 1..index) {
                    addProductOptionVariant("Variation name $index", "Variation value $index $optionIndex")
                }
            }
            .applyIf(preorderable) { makePreorderable() }
            .applyIf(hasCustomization) {
                addProductCustomization(
                    ProductCustomization(
                        type = CustomizationType.TEXT,
                        instructions = "Instructions $index",
                        fieldName = "Field name $index",
                        additionalCharges = listOf(
                            ProductCustomizationAdditionalCharge(
                                geoConstraint = USA_GEOCONSTRAINT,
                                additionalCharge = moneyOf(0, USD),
                            ),
                        ),
                    ),
                )
            }
            .build(brand)
    }

    private fun createMixedBrandAndProducts(
        brandUserLocaleKey: LocaleKey,
    ): Pair<BrandUserTester, List<Product>> {
        val mixedBrand = brandBuilderProvider.get().build()
        val mixedBrandUser = brandUserTesterFactory.signUp(mixedBrand)
        mixedBrandUser.setLocale(brandUserLocaleKey)
        val mixedProducts = (0..5L).map { index ->
            createProduct(
                brand = mixedBrand,
                localeKey = if (index % 2L == 0L) ENGLISH else brandUserLocaleKey,
                preorderable = false,
                hasCustomization = false,
                index = index,
            )
        }

        return mixedBrandUser to mixedProducts
    }

    private fun BrandUserTester.checkProducts(
        products: List<Product>,
        brandLocaleKey: LocaleKey,
        expectedOriginalLocaleKey: LocaleKey,
        checkOverride: Boolean = false,
        hasCustomization: Boolean = false,
    ) {
        for (product in products) {
            checkProduct(
                product,
                brandLocaleKey,
                expectedOriginalLocaleKey,
                checkOverride,
                hasCustomization,
            )
        }
    }

    private fun BrandUserTester.checkProduct(
        product: Product,
        brandLocaleKey: LocaleKey,
        expectedOriginalLocaleKey: LocaleKey,
        checkOverride: Boolean,
        hasCustomization: Boolean = false,
        wasOriginallyUntranslated: Boolean = false,
    ) {
        val brandLanguage = brandLocaleKey.language
        val translationPrefix = getTranslationPrefix(
            wasOriginallyUntranslated = wasOriginallyUntranslated,
            brandLanguage = brandLanguage,
            expectedOriginalLanguage = expectedOriginalLocaleKey.language,
        )

        val refetchedProduct = getProduct(product.token!!)
        with(refetchedProduct) {
            assertThat(originalLocaleId).isEqualTo(expectedOriginalLocaleKey.toLocaleId())

            if (checkOverride) {
                assertThat(name).startsWith("${brandLanguage.getIsoTwoLetter()} name override")
                assertThat(description).startsWith("${brandLanguage.getIsoTwoLetter()} description override")
                assertThat(shortDescription).startsWith("${brandLanguage.getIsoTwoLetter()} short description override")
            } else {
                assertThat(name).startsWith("${translationPrefix}Name")
                assertThat(description).startsWith("${translationPrefix}Description")
                // Short description cannot be untranslated for test setup, so always assume that it was translated
                val shortDescriptionTranslationPrefix = getTranslationPrefix(
                    wasOriginallyUntranslated = false,
                    brandLanguage = brandLanguage,
                    expectedOriginalLanguage = expectedOriginalLocaleKey.language,
                )
                assertThat(shortDescription).startsWith("${shortDescriptionTranslationPrefix}Short description")
            }

            if (hasCustomization) {
                assertThat(customizations.single().instructions).startsWith("${translationPrefix}Instructions")
            }
        }

        for (productOption in refetchedProduct.options) {
            for (productVariation in productOption.variations) {
                with(productVariation) {
                    assertThat(name).startsWith("${translationPrefix}Variation name")
                    assertThat(value_).startsWith("${translationPrefix}Variation value")
                }
            }
        }
    }

    private fun getTranslationPrefix(
        wasOriginallyUntranslated: Boolean,
        brandLanguage: Language,
        expectedOriginalLanguage: Language,
    ): String {
        return if (!wasOriginallyUntranslated && expectedOriginalLanguage != brandLanguage) "${brandLanguage.getIsoTwoLetter()}:" else ""
    }

    private fun runBackfill(dryRun: Boolean, parameters: Map<String, ByteString>) {
        backfila.runBackfill<CatalogsUpdateProductsWithBadTranslationsBackfill>(
            dryRun = dryRun,
            parameters = parameters,
        )
    }

    private fun BrandUserTester.assertMixedProductTranslationsHaveNotBeenFixed(
        brandUserLocaleKey: LocaleKey,
        mixedProducts: List<Product>,
    ) {
        for ((index, product) in mixedProducts.withIndex()) {
            val expectedOriginalLocaleKey = if (index % 2 == 0) ENGLISH else brandUserLocaleKey
            checkProduct(
                product = product,
                brandLocaleKey = brandUserLocaleKey,
                expectedOriginalLocaleKey = expectedOriginalLocaleKey,
                checkOverride = false,
            )
        }
    }

    private fun BrandUserTester.assertMixedProductTranslationsHaveBeenFixed(
        mixedProducts: List<Product>,
    ) {
        for (product in mixedProducts) {
            checkProduct(
                product = product,
                brandLocaleKey = FRENCH,
                expectedOriginalLocaleKey = ENGLISH,
                checkOverride = false,
            )
        }
    }

    private fun useUntranslatedNameAndDescription(untranslatedProduct: Product) {
        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, untranslatedProduct.token!!)
            for (localizedData in dbProduct.localizedData) {
                localizedData.nameTranslation.setText(session, dbProduct.getUntranslatedName())
                localizedData.descriptionTranslation!!.setText(session, dbProduct.getUntranslatedDescription()!!)
                session.update(localizedData)
            }
        }
    }

    private fun checkUntranslatedProduct(untranslatedProduct: Product) {
        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, untranslatedProduct.token!!)
            for (localizedData in dbProduct.localizedData) {
                assertThat(localizedData.nameTranslation.text).isEqualTo(dbProduct.getUntranslatedName())
                assertThat(localizedData.descriptionTranslation!!.text).isEqualTo(dbProduct.getUntranslatedDescription())
            }
        }
    }
}
