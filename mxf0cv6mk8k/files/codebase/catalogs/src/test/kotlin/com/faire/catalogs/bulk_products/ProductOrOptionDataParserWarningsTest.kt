package com.faire.catalogs.bulk_products

import com.faire.address.PriceGeoConstraints.USA_PRICE_GEOCONSTRAINT
import com.faire.brand.BrandCatalogLocaleKeyProvider
import com.faire.catalogs.bulk_products.service.ProductOptionSorter
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.service.ProductOrOptionDataParser
import com.faire.catalogs.bulk_products.service.ProductOrOptionStatus
import com.faire.catalogs.bulk_products.service.key
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.product.GeoSpecificPricing
import com.faire.product.ProductVariationOptionNames
import com.faire.product.ProductVariationOptionNamesProvider
import com.faire.proto.data.Product
import com.faire.settings.Settings
import com.faire.taxonomy.BaseTaxonomyLoader
import io.mockk.every
import io.mockk.mockk
import misk.scope.ActionScoped
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.Test
import java.util.Optional

private const val NO_TAXONOMY_TYPE_WARNING_KEY = "xlsx_bulk_uploader.warning.no_taxonomy_type"
private const val INVENTORY_CHANGE_WARNING_KEY = "xlsx_bulk_uploader.warning.inventory_change"
private const val UNKNOWN_PRODUCT_TYPE = "Not A Real Product Type"

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class ProductOrOptionDataParserWarningsTest {
    private val originalProduct = Product(token = Token.generate<PRODUCT>().id, name = "Kids Tee")

    private val parser = ProductOrOptionDataParser(
        originalProduct = originalProduct,
        fileNamesToImages = mapOf(),
        brandTokenProvider = ActionScoped.of(Optional.of(Token.generate<BRAND>())),
        localeKeyProvider = ActionScoped.of(LocaleKey.ENGLISH),
        stringTranslator = mockk<StringTranslator>(relaxed = true),
        geoSpecificPricing = mockk<GeoSpecificPricing> {
            every { getCurrencyForPriceGeoConstraint(USA_PRICE_GEOCONSTRAINT) } returns CurrencyUnit.USD
            every { getSupportedPriceGeoConstraints() } returns setOf(USA_PRICE_GEOCONSTRAINT)
        },
        productVariationHelper = mockk(relaxed = true),
        settings = mockk<Settings>(relaxed = true),
        taxonomyLoader = mockk<BaseTaxonomyLoader>(relaxed = true) {
            every { getFullyQualifiedTaxonomyTypeOrNull(any(), any()) } returns null
        },
        attributeTokenLookupProvider = mockk(relaxed = true),
        productTypeRenameMapper = mockk<ProductTypeLegacyNameMapper> {
            every { getTaxonomyTokenOrNull(any(), any()) } returns null
        },
        productVariationOptionNamesProvider = mockk<ProductVariationOptionNamesProvider> {
            every { get() } returns bulkUploaderOptionNames()
        },
        brandCatalogLocaleKeyProvider = mockk<BrandCatalogLocaleKeyProvider>(relaxed = true) {
            every { getActiveBrandCatalogLocales(any()) } returns setOf(LocaleKey.ENGLISH)
            every { getDefaultLocaleKey(any()) } returns LocaleKey.ENGLISH
        },
        productOptionSorter = ProductOptionSorter(),
        productCustomizationResolver = mockk(relaxed = true),
    )

    @Test
    fun `attaches the unknown product type warning to a prepack row instead of aborting the import`() {
        val result = parser.parse(
            listOf(rowWithUnknownProductType(optionName = "Size|Prepack", optionValue = "1–1;6Y–8Y")),
        )

        assertThat(result.warnings.map { (rowIndex, warning) -> rowIndex to warning.key })
            .containsExactly(0 to NO_TAXONOMY_TYPE_WARNING_KEY)
    }

    @Test
    fun `attaches the unknown product type warning to a multiple values row instead of aborting the import`() {
        val result = parser.parse(
            listOf(rowWithUnknownProductType(optionName = "Size|Multiple", optionValue = "S,M")),
        )

        assertThat(result.warnings.map { (rowIndex, warning) -> rowIndex to warning.key })
            .containsExactly(0 to NO_TAXONOMY_TYPE_WARNING_KEY)
    }

    @Test
    fun `attaches a row warning to the row that raised it`() {
        val result = parser.parse(
            listOf(
                sizeRow(size = "S"),
                sizeRow(size = "M").apply {
                    inventoryOriginal = 5
                    inventory = 10
                },
            ),
        )

        assertThat(result.warnings.map { (rowIndex, warning) -> rowIndex to warning.key })
            .containsExactly(1 to INVENTORY_CHANGE_WARNING_KEY)
    }

    private fun sizeRow(size: String): ProductOrOptionData = ProductOrOptionData(
        token = originalProduct.token,
        status = ProductOrOptionStatus.PUBLISHED,
        name = originalProduct.name,
        option1Name = "Size",
        option1Value = size,
    )

    private fun rowWithUnknownProductType(optionName: String, optionValue: String): ProductOrOptionData =
        ProductOrOptionData(
            token = originalProduct.token,
            status = ProductOrOptionStatus.PUBLISHED,
            name = originalProduct.name,
            productType = UNKNOWN_PRODUCT_TYPE,
            option1Name = optionName,
            option1Value = optionValue,
        )

    private fun bulkUploaderOptionNames(): ProductVariationOptionNames = ProductVariationOptionNames(
        bulkUploaderMultipleOptionSuffix = "|Multiple",
        bulkUploaderSizeOptionName = "size",
        bulkUploaderPrepackOptionName = "Size|Prepack",
        bulkUploaderMultipleSizeOptionName = "Size|Multiple",
        bulkUploaderPrepackMultiple = "Size|Prepack|Multiple",
        bulkUploaderMultiplePrepack = "Size|Multiple|Prepack",
        reservedOptionNames = setOf("Size|Prepack", "Size|Prepack|Multiple", "Size|Multiple|Prepack"),
        sizeOptionNames = setOf("size", "Size|Prepack", "Size|Multiple", "Size|Prepack|Multiple"),
    )
}
