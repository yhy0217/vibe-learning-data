package com.faire.catalogs.bulk_products

import com.faire.address.PriceGeoConstraints.MEX_PRICE_GEOCONSTRAINT
import com.faire.address.PriceGeoConstraints.USA_PRICE_GEOCONSTRAINT
import com.faire.brand.BrandCatalogLocaleKeyProvider
import com.faire.catalogs.bulk_products.service.ImportException
import com.faire.catalogs.bulk_products.service.ProductOptionSorter
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.service.ProductOrOptionDataParser
import com.faire.catalogs.bulk_products.service.ProductOrOptionStatus
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.CurrencyUnitConstants
import com.faire.core.money.moneyOf
import com.faire.core.protos.findPrice
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.product.GeoSpecificPricing
import com.faire.product.ProductVariationOptionNamesProvider
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.TaxonomyType
import com.faire.proto.iso3166.ISO3166Alpha3.MEX
import com.faire.settings.Settings
import com.faire.taxonomy.BaseTaxonomyLoader
import io.mockk.every
import io.mockk.mockk
import misk.scope.ActionScoped
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.Test
import java.util.Optional

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class ProductOrOptionDataParserMexicanPricingTest {
    private val geoSpecificPricing = mockk<GeoSpecificPricing> {
        every { getCurrencyForPriceGeoConstraint(USA_PRICE_GEOCONSTRAINT) } returns CurrencyUnit.USD
        every { getCurrencyForPriceGeoConstraint(MEX_PRICE_GEOCONSTRAINT) } returns CurrencyUnitConstants.MXN
    }
    private val stringTranslator = mockk<StringTranslator>(relaxed = true)
    private val brandToken = Token.generate<BRAND>()

    private val originalProduct = Product(
        token = Token.generate<PRODUCT>().id,
        name = "Test Product",
        taxonomyType = TaxonomyType(name = "Test Category"),
    )

    private val parser = ProductOrOptionDataParser(
        originalProduct = originalProduct,
        fileNamesToImages = mapOf(),
        brandTokenProvider = ActionScoped.of(Optional.of(brandToken)),
        localeKeyProvider = ActionScoped.of(LocaleKey.ENGLISH),
        stringTranslator = stringTranslator,
        geoSpecificPricing = geoSpecificPricing,
        productVariationHelper = mockk(relaxed = true),
        settings = mockk<Settings>(relaxed = true),
        taxonomyLoader = mockk<BaseTaxonomyLoader>(relaxed = true),
        attributeTokenLookupProvider = mockk(relaxed = true),
        productTypeRenameMapper = mockk(relaxed = true),
        productVariationOptionNamesProvider = mockk<ProductVariationOptionNamesProvider>(relaxed = true),
        brandCatalogLocaleKeyProvider = mockk<BrandCatalogLocaleKeyProvider>(relaxed = true) {
            every { getActiveBrandCatalogLocales(any()) } returns setOf(LocaleKey.ENGLISH)
            every { getDefaultLocaleKey(any()) } returns LocaleKey.ENGLISH
        },
        productOptionSorter = ProductOptionSorter(),
        productCustomizationResolver = mockk(relaxed = true),
    )

    @Test
    fun `keeps the MXN prices`() {
        val option = parseSingleOption(mexicanData(wholesaleCents = 10_00L, retailCents = 25_00L))

        assertThat(option.findPrice(MEX)?.wholesalePrice?.amountCents).isEqualTo(10_00L)
        assertThat(option.findPrice(MEX)?.retailPrice?.amountCents).isEqualTo(25_00L)
    }

    @Test
    fun `reports a one-sided MXN price as an import error instead of crashing`() {
        assertThatThrownBy { parseSingleOption(mexicanData(wholesaleCents = 10_00L, retailCents = null)) }
            .isInstanceOf(ImportException::class.java)
    }

    private fun mexicanData(wholesaleCents: Long?, retailCents: Long?): ProductOrOptionData = ProductOrOptionData(
        token = originalProduct.token,
        status = ProductOrOptionStatus.PUBLISHED,
        name = "Test Product",
        mexicanWholesalePrice = wholesaleCents?.let { moneyOf(it, CurrencyUnitConstants.MXN) },
        mexicanRetailPrice = retailCents?.let { moneyOf(it, CurrencyUnitConstants.MXN) },
    )

    private fun parseSingleOption(data: ProductOrOptionData): ProductOption =
        parser.parse(listOf(data)).product.options.single()
}
