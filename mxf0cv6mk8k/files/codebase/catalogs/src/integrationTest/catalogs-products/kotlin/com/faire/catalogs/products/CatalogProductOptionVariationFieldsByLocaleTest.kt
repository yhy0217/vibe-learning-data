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
import com.faire.localization.LocaleKey.Companion.ENGLISH
import com.faire.localization.LocaleKey.Companion.FRENCH
import com.faire.localization.LocaleKey.Companion.GERMAN
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.test.RunJobs
import com.faire.test.asserts.containsExactly
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogProductOptionVariationFieldsByLocaleTest {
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
    fun `single variation without size`() {
        val product = productBuilderProvider.get()
            .withVariations(
                listOf(
                    ProductVariation("color", "red"),
                    ProductVariation("color", "blue"),
                ),
            )
            .build(brand)

        val redOption = product.options.single { it.getStyleName() == "red" }
        assertThat(getVariationFieldsByLocale(redOption.token!!.toToken()))
            .containsExactly(
                ENGLISH to VariationFields(styleName = "red", styleGroupName = ""),
                FRENCH to VariationFields(styleName = "fr:red", styleGroupName = ""),
                GERMAN to VariationFields(styleName = "de:red", styleGroupName = ""),
            )

        assertThat(getSizeIndex(product.options, styleName = "red")).isNull()
        assertThat(getSizeIndex(product.options, styleName = "blue")).isNull()
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `single variation that is size`() {
        val product = productBuilderProvider.get()
            .withVariations(
                listOf(
                    ProductVariation("size", "small"),
                    ProductVariation("size", "medium"),
                    ProductVariation("size", "large"),
                ),
            )
            .build(brand)

        val smallOption = product.options.single { it.getStyleGroupName() == "small" }
        assertThat(getVariationFieldsByLocale(smallOption.token!!.toToken()))
            .containsExactly(
                ENGLISH to VariationFields(styleName = "", styleGroupName = "small"),
                FRENCH to VariationFields(styleName = "", styleGroupName = "fr:small"),
                GERMAN to VariationFields(styleName = "", styleGroupName = "de:small"),
            )
        assertThat(getSizeIndex(product.options, styleGroupName = "small")).isEqualTo(0)
        assertThat(getSizeIndex(product.options, styleGroupName = "medium")).isEqualTo(1)
        assertThat(getSizeIndex(product.options, styleGroupName = "large")).isEqualTo(2)
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `double variation without size`() {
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

        val redOption = product.options.single { it.getStyleName() == "taupe, linen" }
        assertThat(getVariationFieldsByLocale(redOption.token!!.toToken()))
            .containsExactly(
                ENGLISH to VariationFields(styleName = "taupe, linen", styleGroupName = ""),
                FRENCH to VariationFields(styleName = "fr:taupe, fr:linen", styleGroupName = ""),
                GERMAN to VariationFields(styleName = "de:taupe, de:linen", styleGroupName = ""),
            )
        assertThat(getSizeIndex(product.options, styleName = "taupe, linen")).isNull()
        assertThat(getSizeIndex(product.options, styleName = "beige, linen")).isNull()
        assertThat(getSizeIndex(product.options, styleName = "taupe, cotton")).isNull()
        assertThat(getSizeIndex(product.options, styleName = "beige, cotton")).isNull()
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `double variation including size`() {
        val product = productBuilderProvider.get()
            .withVariations(
                listOf(
                    ProductVariation("size", "0"),
                    ProductVariation("size", "2"),
                    ProductVariation("material", "linen"),
                    ProductVariation("material", "cotton"),
                ),
            )
            .build(brand)

        val redOption = product.options.single { it.getStyleName() == "linen" && it.getStyleGroupName() == "0" }
        assertThat(getVariationFieldsByLocale(redOption.token!!.toToken()))
            .containsExactly(
                ENGLISH to VariationFields(styleName = "linen", styleGroupName = "0"),
                FRENCH to VariationFields(styleName = "fr:linen", styleGroupName = "fr:0"),
                GERMAN to VariationFields(styleName = "de:linen", styleGroupName = "de:0"),
            )
        assertThat(getSizeIndex(product.options, styleName = "linen", styleGroupName = "0")).isEqualTo(0)
        assertThat(getSizeIndex(product.options, styleName = "linen", styleGroupName = "2")).isEqualTo(1)
        assertThat(getSizeIndex(product.options, styleName = "cotton", styleGroupName = "0")).isEqualTo(0)
        assertThat(getSizeIndex(product.options, styleName = "cotton", styleGroupName = "2")).isEqualTo(1)
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `triple variation without size`() {
        val product = productBuilderProvider.get()
            .withVariations(
                listOf(
                    ProductVariation("color", "firefly"),
                    ProductVariation("color", "periwinkle"),
                    ProductVariation("fabric", "wool"),
                    ProductVariation("fabric", "silk"),
                    ProductVariation("graphic", "whale"),
                    ProductVariation("graphic", "sea otter"),
                ),
            )
            .build(brand)

        val redOption = product.options.single { it.getStyleName() == "periwinkle, wool, sea otter" }
        assertThat(getVariationFieldsByLocale(redOption.token!!.toToken()))
            .containsExactly(
                ENGLISH to VariationFields(styleName = "periwinkle, wool, sea otter", styleGroupName = ""),
                FRENCH to VariationFields(styleName = "fr:periwinkle, fr:wool, fr:sea otter", styleGroupName = ""),
                GERMAN to VariationFields(styleName = "de:periwinkle, de:wool, de:sea otter", styleGroupName = ""),
            )

        assertThat(getSizeIndex(product.options, styleName = "periwinkle, wool, sea otter")).isNull()
        assertThat(getSizeIndex(product.options, styleName = "periwinkle, silk, sea otter")).isNull()
        assertThat(getSizeIndex(product.options, styleName = "periwinkle, wool, whale")).isNull()
        assertThat(getSizeIndex(product.options, styleName = "periwinkle, silk, whale")).isNull()
        assertThat(getSizeIndex(product.options, styleName = "firefly, wool, sea otter")).isNull()
        assertThat(getSizeIndex(product.options, styleName = "firefly, silk, sea otter")).isNull()
        assertThat(getSizeIndex(product.options, styleName = "firefly, wool, whale")).isNull()
        assertThat(getSizeIndex(product.options, styleName = "firefly, silk, whale")).isNull()
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `triple variation including size`() {
        val product = productBuilderProvider.get()
            .withVariations(
                listOf(
                    ProductVariation("fabric", "wool"),
                    ProductVariation("fabric", "silk"),
                    ProductVariation("color", "firefly"),
                    ProductVariation("color", "periwinkle"),
                    ProductVariation("size", "xs"),
                    ProductVariation("size", "xl"),
                ),
            )
            .build(brand)

        val option = product.options.single { it.getStyleName() == "firefly, wool" && it.getStyleGroupName() == "xs" }
        assertThat(getVariationFieldsByLocale(option.token!!.toToken()))
            .containsExactly(
                ENGLISH to VariationFields(styleName = "firefly, wool", styleGroupName = "xs"),
                FRENCH to VariationFields(styleName = "fr:firefly, fr:wool", styleGroupName = "fr:xs"),
                GERMAN to VariationFields(styleName = "de:firefly, de:wool", styleGroupName = "de:xs"),
            )

        assertThat(getSizeIndex(product.options, styleName = "periwinkle, wool", styleGroupName = "xs")).isEqualTo(0)
        assertThat(getSizeIndex(product.options, styleName = "periwinkle, silk", styleGroupName = "xs")).isEqualTo(0)
        assertThat(getSizeIndex(product.options, styleName = "periwinkle, wool", styleGroupName = "xl")).isEqualTo(1)
        assertThat(getSizeIndex(product.options, styleName = "periwinkle, silk", styleGroupName = "xl")).isEqualTo(1)
        assertThat(getSizeIndex(product.options, styleName = "firefly, wool", styleGroupName = "xs")).isEqualTo(0)
        assertThat(getSizeIndex(product.options, styleName = "firefly, silk", styleGroupName = "xs")).isEqualTo(0)
        assertThat(getSizeIndex(product.options, styleName = "firefly, wool", styleGroupName = "xl")).isEqualTo(1)
        assertThat(getSizeIndex(product.options, styleName = "firefly, silk", styleGroupName = "xl")).isEqualTo(1)
    }

    private fun getVariationFieldsByLocale(productOptionToken: Token<PRODUCT_OPTION>): Map<LocaleKey, VariationFields> {
        return transactor.callPrimaryReadOnly { session ->
            ProductOptionQueries.findByToken(session, productOptionToken)
                .getVariationFieldsByLocale()
        }
    }

    private fun getSizeIndex(
        productOptions: List<ProductOption>,
        styleName: String? = null,
        styleGroupName: String? = null,
    ): Int? {
        val option =
            productOptions.single { it.getStyleName() == styleName && it.getStyleGroupName() == styleGroupName }
        return transactor.callPrimaryReadOnly { session ->
            ProductOptionQueries.findByToken(session, option.token!!.toToken()).getSizeIndex()
        }
    }
}
