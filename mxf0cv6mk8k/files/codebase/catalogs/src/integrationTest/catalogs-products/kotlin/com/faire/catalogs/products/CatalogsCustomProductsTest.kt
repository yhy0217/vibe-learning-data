package com.faire.catalogs.products

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.core.internationalization.InternationalConfigurationTestHelper
import com.faire.core.internationalization.MaxProductRetailPrice
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.TRANSLATIONS
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.Product.MerchandisingType.CUSTOM
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariationMap
import com.faire.settings.ProductSetting
import com.faire.settings.SettingsMutator
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsCustomProductsTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var internationalConfigurationTestHelper: InternationalConfigurationTestHelper

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var brandUserTester: BrandUserTester
    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        brandUserTester = brandUserTesterFactory.signUp(brand)
    }

    @ParameterizedTest(name = "useLegacyCustom = {0}")
    @ValueSource(booleans = [true, false])
    fun `create custom product without image gets default image`(useLegacyCustom: Boolean) {
        val defaultImageUrl = "https://example.com/i.jpg"
        settingsMutator.writeSingleValue(ProductSetting.CUSTOM_PRODUCT_IMAGE_URL, defaultImageUrl)
        val product = brandUserTester.createProduct(
            buildSampleProduct(
                name = "Test Product",
                images = null,
                retailPrice = null,
                wholesalePrice = null,
                useLegacyCustom = useLegacyCustom,
            ),
        ).product!!

        with(product.images.single()) {
            assertThat(type).isEqualTo(Image.Type.HERO)
            assertThat(url).isEqualTo(defaultImageUrl)
        }
    }

    @ParameterizedTest(name = "useLegacyCustom = {0}")
    @ValueSource(booleans = [true, false])
    fun `merchandisingType for custom products is set`(useLegacyCustom: Boolean) {
        val product = brandUserTester.createProduct(
            buildSampleProduct(
                name = "Test Product",
                images = null,
                retailPrice = null,
                wholesalePrice = null,
                useLegacyCustom = useLegacyCustom,
            ),
        ).product!!

        assertThat(product.custom).isTrue()
        assertThat(product.merchandisingType).isEqualTo(CUSTOM)
    }

    @ParameterizedTest(name = "useLegacyCustom = {0}")
    @ValueSource(booleans = [true, false])
    fun `create custom product with image`(useLegacyCustom: Boolean) {
        val url = "https://example.com/i2.jpg"
        val product = brandUserTester.createProduct(
            buildSampleProduct(
                name = "Test Product",
                images = listOf(
                    Image(
                        url = url,
                        type = Image.Type.DESKTOP,
                        height = 200L,
                        width = 200L,
                    ),
                ),
                retailPrice = null,
                wholesalePrice = null,
                useLegacyCustom = useLegacyCustom,
            ),
        ).product!!

        with(product.images.single()) {
            assertThat(type).isEqualTo(Image.Type.DESKTOP)
            assertThat(url).isEqualTo(url)
        }
    }

    @ParameterizedTest(name = "useLegacyCustom = {0}")
    @ValueSource(booleans = [true, false])
    fun `skip validate product price for custom product`(useLegacyCustom: Boolean) {
        internationalConfigurationTestHelper.writeConfiguration(
            key = MaxProductRetailPrice,
            values = mapOf(USD.code to 500_00L),
            defaultValue = 500_00L,
        )

        // Custom product can exceed our max retail price setting
        val productA = brandUserTester.createProduct(
            buildSampleProduct(
                name = "Test Product",
                images = null,
                retailPrice = 501_00L,
                wholesalePrice = null,
                useLegacyCustom = useLegacyCustom,
            ),
        ).product!!

        assertThat(productA.retailPriceCents).isEqualTo(501_00L)

        // Custom product can have a wholesale price below 20% of its retail price
        val productB = brandUserTester.createProduct(
            buildSampleProduct(
                name = "Test Product",
                images = null,
                retailPrice = 100_00L,
                wholesalePrice = 19_00L,
                useLegacyCustom = useLegacyCustom,
            ),
        ).product!!

        with(productB) {
            assertThat(retailPriceCents).isEqualTo(100_00L)
            assertThat(wholesalePriceCents).isEqualTo(19_00L)
        }

        // Custom product can have a wholesale price above 80% of its retail price
        val productC = brandUserTester.createProduct(
            buildSampleProduct(
                name = "Test Product",
                images = null,
                retailPrice = 100_00L,
                wholesalePrice = 81_00L,
                useLegacyCustom = useLegacyCustom,
            ),
        ).product!!

        with(productC) {
            assertThat(retailPriceCents).isEqualTo(100_00L)
            assertThat(wholesalePriceCents).isEqualTo(81_00L)
        }
    }

    @ParameterizedTest(name = "useLegacyCustom = {0}")
    @ValueSource(booleans = [true, false])
    fun `can create custom product with zero wholesale and retail price`(useLegacyCustom: Boolean) {
        val freeSample = brandUserTester.createProduct(
            buildSampleProduct(
                name = "Candle",
                images = null,
                retailPrice = 0L,
                wholesalePrice = 0L,
                useLegacyCustom = useLegacyCustom,
            ),
        ).product!!

        // It used to throw an exception by this point without the fix
        with(freeSample) {
            assertThat(wholesalePriceCents).isEqualTo(0)
            assertThat(options).allMatch { it.wholesalePrice!!.amountCents == 0L }
        }
    }

    @ParameterizedTest(name = "useLegacyCustom = {0}")
    @ValueSource(booleans = [true, false])
    fun `can add custom products over five hundred`(useLegacyCustom: Boolean) {
        val product = brandUserTester.createProduct(
            buildSampleProduct(
                name = "Test Product",
                images = null,
                retailPrice = null,
                wholesalePrice = 1000_00L,
                useLegacyCustom = useLegacyCustom,
            ),
        ).product!!

        assertThat(product.wholesalePriceCents).isEqualTo(1000_00L)
    }

    @ParameterizedTest(name = "useLegacyCustom = {0}")
    @ValueSource(booleans = [true, false])
    @RunJobs([TRANSLATIONS])
    fun `custom products is getting localized data`(useLegacyCustom: Boolean) {
        val productToken = brandUserTester.createProduct(
            buildSampleProduct(
                name = "Test Product",
                images = null,
                retailPrice = null,
                wholesalePrice = 1000_00L,
                useLegacyCustom = useLegacyCustom,
            ),
        ).product!!.token!!

        transactor.callPrimaryReadOnly { session ->
            assertThat(
                ProductQueries.findByToken(
                    session,
                    productToken,
                ).localizedData.single { it.localeKey == LocaleKey.FRENCH }
                    .nameTranslation.text,
            ).isEqualTo("fr:Test Product")
        }
    }

    private fun buildSampleProduct(
        name: String,
        images: List<Image>?,
        retailPrice: Long?,
        wholesalePrice: Long?,
        useLegacyCustom: Boolean,
    ): Product {
        return Product(
            custom = if (useLegacyCustom) true else null,
            merchandisingType = if (!useLegacyCustom) CUSTOM else null,
            brandToken = brand.token.id,
            name = name,
            variationMap = ProductVariationMap(listOf()),
            options = listOf(ProductOption(wholesalePriceCents = wholesalePrice, retailPriceCents = retailPrice)),
            images = images ?: listOf(),
            unitMultiplier = 1,
        )
    }
}
