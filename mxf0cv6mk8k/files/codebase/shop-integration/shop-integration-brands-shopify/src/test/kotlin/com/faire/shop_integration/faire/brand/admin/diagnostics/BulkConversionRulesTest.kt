package com.faire.shop_integration.faire.brand.admin.diagnostics

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.currency.CurrencyUnit
import com.faire.shop_integration.AdminShopifyProductDiagnosticsResponse.DiagnosticCheckStatus
import com.faire.shop_integration.faire.brand.admin.diagnostics.rules.PricesInSupportedCurrenciesRule
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.VariantPrice
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_SHOPIFY_ADMIN)
internal class BulkConversionRulesTest {
    @Test
    fun `prices in supported currencies fails for a currency missing from the supported shop currencies`() {
        val context = contextWithMxnVariant(supportedShopCurrencies = setOf(CurrencyUnit.USD))

        val check = PricesInSupportedCurrenciesRule.check(context)

        assertThat(check.status).isEqualTo(DiagnosticCheckStatus.FAIL)
    }

    @Test
    fun `prices in supported currencies passes for a currency added to the supported shop currencies`() {
        val context = contextWithMxnVariant(supportedShopCurrencies = setOf(CurrencyUnit.USD, CurrencyUnit.MXN))

        val check = PricesInSupportedCurrenciesRule.check(context)

        assertThat(check.status).isEqualTo(DiagnosticCheckStatus.PASS)
    }

    private fun contextWithMxnVariant(supportedShopCurrencies: Set<CurrencyUnit>) = DiagnosticFixtures.context(
        product = DiagnosticFixtures.product(
            variants = listOf(
                DiagnosticFixtures.variant(
                    id = 1,
                    prices = listOf(VariantPrice(priceMinor = 20_000, currencyCode = "MXN", deleted = false)),
                ),
            ),
            supportedShopCurrencies = supportedShopCurrencies,
        ),
    )
}
