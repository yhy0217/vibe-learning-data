package com.faire.catalogs.bulk_products

import com.faire.brand.BrandCatalogLocaleKeyProvider
import com.faire.brand.InternalBrandTaxRatesClient
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MXN_PRICE_RETAIL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MXN_PRICE_WHOLESALE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MXN_TESTER_PRICE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.USD_PRICE_RETAIL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.USD_PRICE_WHOLESALE
import com.faire.catalogs.bulk_products.export_column_templates.service.ValidationOnlyColumnExportTemplate
import com.faire.catalogs.bulk_products.service.BulkProductBrandCurrencyCalculator
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import misk.scope.ActionScoped
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.Test
import java.util.Optional

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class ValidationOnlyColumnExportTemplateMexicanColumnsTest {
    private val bulkProductBrandCurrencyCalculator = mockk<BulkProductBrandCurrencyCalculator> {
        every { get(useCountryCurrency = true) } returns CurrencyUnit.USD
    }
    private val internalBrandTaxRatesClient = mockk<InternalBrandTaxRatesClient>(relaxed = true)

    private val template = ValidationOnlyColumnExportTemplate(
        settings = mockk<Settings>(relaxed = true),
        localeKeyProvider = mockk<ActionScoped<LocaleKey>>(),
        brandTokenProvider = ActionScoped.of(Optional.empty()),
        brandCatalogLocaleKeyProvider = mockk<BrandCatalogLocaleKeyProvider>(),
        bulkProductBrandCurrencyCalculator = bulkProductBrandCurrencyCalculator,
        internalBrandTaxRatesClient = internalBrandTaxRatesClient,
    )

    @Test
    fun `includes the MXN columns`() {
        val columns = template.getColumns(Token.generate<BRAND>(), columnFilters = null)

        assertThat(columns).contains(
            USD_PRICE_WHOLESALE,
            USD_PRICE_RETAIL,
            MXN_PRICE_WHOLESALE,
            MXN_PRICE_RETAIL,
            MXN_TESTER_PRICE,
        )
    }
}
