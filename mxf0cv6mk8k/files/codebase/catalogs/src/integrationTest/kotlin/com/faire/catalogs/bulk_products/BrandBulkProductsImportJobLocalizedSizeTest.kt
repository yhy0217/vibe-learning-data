package com.faire.catalogs.bulk_products

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_QUANTITY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MINIMUM_ORDER_QUANTITY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MIN_ORDER_QUANTITY_TYPE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_1_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_1_VALUE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_IMAGE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_TYPE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.STATUS_V2
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.USD_PRICE_RETAIL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.USD_PRICE_WHOLESALE
import com.faire.catalogs.persistence.entities.DbCatalogProduct.Companion.getProductsByTokens
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.cache.WireCache
import com.faire.core.localization.RealExplicitLocaleStringTranslatorOverrideModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.isSize
import com.faire.localization.LocaleKey
import com.faire.localization.LocaleKey.Companion.ITALIAN
import com.faire.localization.LocaleKey.Companion.SPANISH
import com.faire.localization.StringTranslator
import com.faire.proto.data.Product
import com.faire.settings.LocalizationSetting.BRAND_AVAILABLE_LOCALES_V2
import com.faire.settings.LocalizationSetting.PENDING_LOCALES
import com.faire.settings.LocalizationSetting.SUPPORTED_LOCALES
import com.faire.settings.SettingsMutator
import com.faire.taxonomy.DefaultTaxonomyTypeTestUtil
import com.faire.test.RunJobs
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.inject.ReusableTestModule
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private object LocalizedSizeTestModule : ReusableTestModule() {
    override fun configure() {
        install(Modules.override(TestCatalogsAppModule).with(RealExplicitLocaleStringTranslatorOverrideModule))
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BrandBulkProductsImportJobLocalizedSizeTest {
    @MiskTestModule
    private val module = LocalizedSizeTestModule

    @Inject
    private lateinit var bulkProductsTestBrandUsers: BulkProductsTestBrandUsers

    @Inject
    private lateinit var testBulkProductSheetCreator: TestBulkProductSheetCreator

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var stringTranslatorFactory: StringTranslator.Factory

    @Inject
    private lateinit var defaultTaxonomyTypeTestUtil: DefaultTaxonomyTypeTestUtil

    @Inject
    private lateinit var wireCache: WireCache

    @BeforeEach
    fun setup() {
        val locales = setOf(ITALIAN, SPANISH)
        settingsMutator.writeSingleValue(PENDING_LOCALES, locales)
        settingsMutator.writeSingleValue(SUPPORTED_LOCALES, locales)
        settingsMutator.writeSingleValue(BRAND_AVAILABLE_LOCALES_V2, locales)
        defaultTaxonomyTypeTestUtil.getOrCreateDefaultTaxonomyType()
    }

    @Test
    @RunJobs
    fun `can set size variation value of product with using legacy and current translations for size`() {
        val localesAndOptionNames = listOf(
            SPANISH to "Tamaño",
            SPANISH to "Talla",
            ITALIAN to "Misura",
            ITALIAN to "Misura o taglia",
        )

        for ((localeKey, optionName) in localesAndOptionNames) {
            val product = createProductWithSizeOption(localeKey = localeKey, optionName = optionName)
            assertThat(product.name).isEqualTo("Thor Cape")
            assertThat(product.options.single().variations.singleOrNull { it.isSize() }?.value_).isEqualTo("S")
        }
    }

    @Test
    @RunJobs
    fun `size variation value is null when using invalid option name for size`() {
        val product = createProductWithSizeOption(localeKey = SPANISH, optionName = "Hello there")

        assertThat(product.options.single().variations).noneMatch { it.isSize() }
    }

    private fun createProductWithSizeOption(localeKey: LocaleKey, optionName: String): Product {
        val brandUser = bulkProductsTestBrandUsers.signUpActivatedBrandUser(localeKey)
        val stringTranslator = stringTranslatorFactory.create(localeKey)

        val productValues = mapOf(
            PRODUCT_NAME to "Thor Cape",
            STATUS_V2 to stringTranslator.get("xlsx_bulk_uploader.product_or_option_status.published"),
            PRODUCT_TYPE to DefaultTaxonomyTypeTestUtil.DEFAULT_TAXONOMY_TYPE_NAME,
            PRODUCT_DESCRIPTION to "Some Description",
            OPTION_IMAGE to "cape.jpg",
            USD_PRICE_WHOLESALE to 10,
            USD_PRICE_RETAIL to 19.99,
            OPTION_1_NAME to optionName,
            OPTION_1_VALUE to "S",
            CASE_QUANTITY to 6,
            MINIMUM_ORDER_QUANTITY to 18,
            MIN_ORDER_QUANTITY_TYPE to stringTranslator.get("xlsx_bulk_uploader.case_pack_moq_type"),
        )

        val runToken = testBulkProductSheetCreator.submitSheetWithProducts(
            brandUser = brandUser,
            productSheetValues = listOf(productValues),
            imageNames = listOf("cape.jpg"),
        )

        val productToken = testBulkProductSheetCreator.loadEntityLevelLogs(brandUser.getBrandToken(), runToken)
            .mapNotNull { it.productToken }
            .distinct()
            .single()
            .toToken<PRODUCT>()
        return checkNotNull(wireCache.getProductsByTokens(listOf(productToken))[productToken])
    }
}
