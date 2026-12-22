package com.faire.catalogs.products

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.TRANSLATIONS
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.getStyleGroupName
import com.faire.core.protos.getStyleName
import com.faire.localization.LocaleKey
import com.faire.localization.LocaleKey.Companion.FRENCH
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product.ProductOptionVariationComposer
import com.faire.proto.data.ProductVariation
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * Asserts that [ProductOptionVariationComposer] reproduces
 * `DbCatalogProductOption.getVariationFieldsByLocale()` exactly, for the same option and the same locale,
 * against a real entity fixture.
 *
 * The composer has no production caller yet — carts is the first, in a later PR — so this is the evidence
 * that the rule was ported faithfully out of catalogs.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class ProductOptionVariationComposerEquivalenceTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setup() {
        brand = brandBuilderProvider.get().build()
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `matches getVariationFieldsByLocale when every value is translated`() {
        val product = productBuilderProvider.get()
            .withVariations(
                listOf(
                    ProductVariation("color", "beige"),
                    ProductVariation("color", "taupe"),
                    ProductVariation("material", "linen"),
                    ProductVariation("material", "cotton"),
                    ProductVariation("size", "0"),
                    ProductVariation("size", "2"),
                ),
            )
            .build(brand)

        val option = product.options.single {
            it.getStyleName() == "taupe, linen" && it.getStyleGroupName() == "0"
        }
        val expectedByLocale = assertComposerMatchesEntityForEveryLocale(option.token!!.toToken())

        // Sanity check on the fixture: the entity really is producing translated, joined output.
        assertThat(expectedByLocale.getValue(FRENCH))
            .isEqualTo(VariationFields(styleName = "fr:taupe, fr:linen", styleGroupName = "fr:0"))
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `matches getVariationFieldsByLocale when one value is untranslated`() {
        val product = productBuilderProvider.get()
            .withVariations(
                listOf(
                    ProductVariation("color", "beige"),
                    ProductVariation("color", "taupe"),
                    ProductVariation("material", "linen"),
                    ProductVariation("material", "cotton"),
                    ProductVariation("size", "0"),
                    ProductVariation("size", "2"),
                ),
            )
            .build(brand)

        val option = product.options.single {
            it.getStyleName() == "taupe, linen" && it.getStyleGroupName() == "0"
        }
        val productOptionToken: Token<PRODUCT_OPTION> = option.token!!.toToken()
        val frenchWhileFullyTranslated = getVariationFieldsByLocale(productOptionToken).getValue(FRENCH)

        // Drop the French translation of one value. It is the last ordered variation rather than the first,
        // because getVariationFieldsByLocale() reads its locale keys off the first variation.
        val untranslatedValue = transactor.callPrimary { session ->
            val dbOption = ProductOptionQueries.findByToken(session, productOptionToken)
            val dbVariation = dbOption.getOrderedVariations().last()
            val dbEntryValue = dbVariation.productVariationMapEntryValue!!
            dbEntryValue.localizedData.removeIf { it.localeKey == FRENCH }
            session.flush()
            dbVariation.value
        }

        val expectedByLocale = assertComposerMatchesEntityForEveryLocale(productOptionToken)

        // Only the dropped value falls back to its untranslated source text; every other value stays
        // translated.
        assertThat(expectedByLocale.getValue(FRENCH)).isEqualTo(
            VariationFields(
                styleName = frenchWhileFullyTranslated.styleName
                    .replace("fr:$untranslatedValue", untranslatedValue),
                styleGroupName = frenchWhileFullyTranslated.styleGroupName
                    .replace("fr:$untranslatedValue", untranslatedValue),
            ),
        )
        assertThat(expectedByLocale.getValue(FRENCH)).isNotEqualTo(frenchWhileFullyTranslated)
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `matches getVariationFieldsByLocale when there is no size entry`() {
        val product = productBuilderProvider.get()
            .withVariations(
                listOf(
                    ProductVariation("color", "beige"),
                    ProductVariation("color", "taupe"),
                    ProductVariation("material", "linen"),
                    ProductVariation("material", "cotton"),
                ),
            )
            .build(brand)

        val option = product.options.single { it.getStyleName() == "taupe, linen" }
        val expectedByLocale = assertComposerMatchesEntityForEveryLocale(option.token!!.toToken())

        assertThat(expectedByLocale.getValue(FRENCH))
            .isEqualTo(VariationFields(styleName = "fr:taupe, fr:linen", styleGroupName = ""))
    }

    private fun getVariationFieldsByLocale(
        productOptionToken: Token<PRODUCT_OPTION>,
    ): Map<LocaleKey, VariationFields> {
        return transactor.callPrimaryReadOnly { session ->
            ProductOptionQueries.findByToken(session, productOptionToken)
                .getVariationFieldsByLocale()
        }
    }

    /**
     * Asserts the composer's output equals `getVariationFieldsByLocale()` for every locale that method
     * returns, resolving translations out of the same CRDB localized data rows the entity reads.
     */
    private fun assertComposerMatchesEntityForEveryLocale(
        productOptionToken: Token<PRODUCT_OPTION>,
    ): Map<LocaleKey, VariationFields> {
        return transactor.callPrimaryReadOnly { session ->
            val dbOption = ProductOptionQueries.findByToken(session, productOptionToken)
            val dbVariations = dbOption.getOrderedVariations()
            val expectedByLocale = dbOption.getVariationFieldsByLocale()
            assertThat(expectedByLocale).isNotEmpty()

            for ((localeKey, expected) in expectedByLocale) {
                val translationsByStringId = dbVariations.mapNotNull { dbVariation ->
                    val stringId = dbVariation.valueLocalizableStringId ?: return@mapNotNull null
                    val text = dbVariation.productVariationMapEntryValue
                        ?.getDataForLocale(localeKey)
                        ?.valueTranslation
                        ?.text
                        ?: return@mapNotNull null
                    stringId to text
                }.toMap()

                val composed = ProductOptionVariationComposer.compose(
                    variations = dbVariations,
                    resolveTranslation = { translationsByStringId[it] },
                )

                assertThat(composed.styleName).isEqualTo(expected.styleName)
                assertThat(composed.styleGroupName).isEqualTo(expected.styleGroupName)
            }

            expectedByLocale
        }
    }
}
