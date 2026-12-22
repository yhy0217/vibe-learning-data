package com.faire.catalogs.bulk_products

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.service.BulkUploaderLocalizedStrings
import com.faire.core.inject.ActionScoper
import com.faire.core.internationalization.InternationalConfigurationTestHelper
import com.faire.core.internationalization.MaxProductRetailPrice
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.seedMap
import com.faire.localization.LocaleKey
import com.faire.product.ProductPriceSettings
import com.faire.product.ProductVariationHelper
import com.faire.settings.LocalizationSetting
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.AUD
import org.joda.money.CurrencyUnit.CAD
import org.joda.money.CurrencyUnit.EUR
import org.joda.money.CurrencyUnit.GBP
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BulkUploaderLocalizedStringsTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var bulkProductsTestBrandUsers: BulkProductsTestBrandUsers

    @Inject
    private lateinit var testBulkProductSheetCreator: TestBulkProductSheetCreator

    @Inject
    private lateinit var actionScoper: ActionScoper

    @Inject
    private lateinit var bulkUploaderLocalizedStrings: BulkUploaderLocalizedStrings

    @Inject
    private lateinit var productVariationHelper: ProductVariationHelper

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var internationalConfigurationTestHelper: InternationalConfigurationTestHelper

    private val allLocaleKeys = listOf(
        LocaleKey.ENGLISH,
        LocaleKey.FRENCH,
        LocaleKey.GERMAN,
        LocaleKey.ITALIAN,
        LocaleKey.SPANISH,
    )

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(LocalizationSetting.SUPPORTED_LOCALES, allLocaleKeys.toSet())
    }

    @Test
    fun `currency is formatted the same for every supported locale`() {
        internationalConfigurationTestHelper.writeConfiguration(
            key = MaxProductRetailPrice,
            values = mapOf(
                USD.code to 500_00L,
                CAD.code to 650_00L,
                GBP.code to 350_00L,
                EUR.code to 400_00L,
                AUD.code to 650_00L,
            ),
            defaultValue = 500_00L,
        )

        for (localeKey in allLocaleKeys) {
            actionScoper.with(localeKey.seedMap()) {
                assertThat(
                    listOf(USD, CAD, GBP, EUR, AUD).map { bulkUploaderLocalizedStrings.getMaxRetailPrice(it) },
                ).`as`(localeKey.toString()).containsExactly("$500", "$650", "£350", "€400", "$650")
                assertThat(
                    listOf(USD, CAD, GBP, EUR).map { bulkUploaderLocalizedStrings.getWholeSalePriceGreaterThan(it) },
                ).`as`(localeKey.toString()).containsExactly("$0", "$0", "£0", "€0")
            }
        }
    }

    @Test
    fun `non-currency numbers use the decimal separator of the locale`() {
        settingsMutator.writeSingleValue(ProductPriceSettings.MIN_RETAIL_TO_WHOLESALE_PRICE_RATIO, 1.25)
        settingsMutator.writeSingleValue(ProductPriceSettings.MAX_RETAIL_TO_WHOLESALE_PRICE_RATIO, 8.0)
        val brandToken = bulkProductsTestBrandUsers.signUpActivatedBrandUser().getBrandToken()

        for (localeKey in allLocaleKeys) {
            val expectedDecimalSeparator = if (localeKey == LocaleKey.ENGLISH) "." else ","
            actionScoper.with(localeKey.seedMap()) {
                assertThat(bulkUploaderLocalizedStrings.getSampleWeightOrDimensionsNumber())
                    .`as`(localeKey.toString())
                    .isEqualTo("4${expectedDecimalSeparator}25")
                assertThat(bulkUploaderLocalizedStrings.getRetailPriceMinMultipleOfWholesale(brandToken))
                    .`as`(localeKey.toString())
                    .isEqualTo("1${expectedDecimalSeparator}25")
                assertThat(bulkUploaderLocalizedStrings.getRetailPriceMaxMultipleOfWholesale(brandToken))
                    .`as`(localeKey.toString())
                    .isEqualTo("8")
            }
        }
    }

    @Test
    fun `default product variations are in the expected order and include the product language values`() {
        val brandToken = bulkProductsTestBrandUsers.signUpActivatedBrandUser().getBrandToken()

        val defaultVariations = testBulkProductSheetCreator.withBrandScope(brandToken) {
            productVariationHelper.getDefaultProductVariations().entries
        }

        assertThat(defaultVariations.map { it.name })
            .containsExactly("Size", "Color", "Material", "Style", "Scent", "Product Language")
        assertThat(defaultVariations.single { it.name == "Product Language" }.entryValues.map { it.value_ })
            .containsExactly(
                "Danish",
                "Dutch",
                "English",
                "Finnish",
                "French",
                "German",
                "Greek",
                "Italian",
                "Norwegian",
                "Portuguese",
                "Spanish",
                "Swedish",
            )
    }
}
