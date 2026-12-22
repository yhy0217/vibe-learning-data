package com.faire.carts.issues.shadow

import com.faire.address.Country
import com.faire.brand.catalog.BrandCatalogCurrencyProvider
import com.faire.brand.catalog.FakeBrandCatalogCurrencyProvider
import com.faire.carts.issues.CartItemIssueInventoryChange
import com.faire.carts.issues.CartItemIssuePriceChange
import com.faire.carts.issues.CartItemIssuePriceRow
import com.faire.carts.issues.CartItemIssueShadowCounterfactuals
import com.faire.carts.validators.CartsCurrencyLocaleKeyLoader
import com.faire.carts.validators.CurrencyLocaleKeyLoader
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.localization.BrandPreviewLocales
import com.faire.core.localization.RealBrandPreviewLocales
import com.faire.core.localization.TestActionScopedCurrencyLocaleKeyModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.ActionScopedHttpServletRequestModule
import com.faire.core.session.ActionScopedRequestInformationModule
import com.faire.core.session.TestSessionDataProviderModule
import com.faire.core.session.TestUserSessionLocationModule
import com.faire.localization.NoopStringTranslator
import com.faire.localization.StringTranslator
import com.faire.money.FakeMoneyChanger
import com.faire.money.MoneyChanger
import com.faire.proto.product.PriceRegion
import com.faire.settings.DefaultSettingsModule
import com.faire.test.DefaultFaireTestModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.CART)
internal class CartItemIssueShadowCounterfactualsTest {
    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(DefaultFaireTestModule())
            install(DefaultSettingsModule())
            install(TestSessionDataProviderModule())
            install(TestUserSessionLocationModule)
            install(ActionScopedRequestInformationModule)
            install(ActionScopedHttpServletRequestModule)
            install(TestActionScopedCurrencyLocaleKeyModule())
            bind<MoneyChanger>().toInstance(FakeMoneyChanger())
            bind<BrandCatalogCurrencyProvider>().to<FakeBrandCatalogCurrencyProvider>()
            bind<BrandPreviewLocales>().to<RealBrandPreviewLocales>()
            bind<StringTranslator>().to<NoopStringTranslator>()
            bind<CurrencyLocaleKeyLoader>().to<CartsCurrencyLocaleKeyLoader>()
        }
    }

    @Inject
    private lateinit var counterfactuals: CartItemIssueShadowCounterfactuals

    private val subject = CartItemIssueShadowCounterfactuals.InventorySubject(
        brandToken = Token.generate<BRAND>(),
        productToken = Token.generate<PRODUCT>(),
        productOptionToken = Token.generate<PRODUCT_OPTION>(),
        productSalesPaused = false,
        optionSalesPaused = false,
        allowSalesWhenOutOfStock = false,
    )
    private val cartItemToken = Token.generate<CART_ITEM>()
    private val cartToken = Token.generate<CART>()
    private val usd = CartItemIssuePriceRow(1200, 2400, "USD")
    private val cad = CartItemIssuePriceRow(1500, 3000, "CAD")

    @Test
    fun `only retailers who use the changed price see a price transition`() {
        val oldRow = cad.copy(wholesaleCents = 1700)
        val unchanged = unchangedCountries(
            CartItemIssuePriceChange(PriceRegion.CAN, oldRow, cad),
            mapOf(PriceRegion.USA to usd, PriceRegion.CAN to cad),
        )

        assertThat(unchanged).containsExactly(Country.USA)
    }

    @Test
    fun `uses a country group price for a retailer in that group`() {
        val euroRow = cad.copy(currencyCode = "EUR")
        val unchanged = unchangedCountries(
            CartItemIssuePriceChange(PriceRegion.EUROPEAN_UNION, euroRow.copy(wholesaleCents = 1700), euroRow),
            mapOf(PriceRegion.USA to usd, PriceRegion.EUROPEAN_UNION to euroRow),
            listOf(Country.USA, Country.FRA),
        )

        assertThat(unchanged).containsExactly(Country.USA)
    }

    @Test
    fun `an otherwise unrelated region can change the retailer fallback price`() {
        val unchanged = unchangedCountries(
            CartItemIssuePriceChange(PriceRegion.USA, usd.copy(wholesaleCents = 1100), usd),
            mapOf(PriceRegion.USA to usd),
        )

        assertThat(unchanged).isEmpty()
    }

    @Test
    fun `a retailer without domestic pricing uses the unchanged shop currency price`() {
        val unchanged = unchangedCountries(
            CartItemIssuePriceChange(PriceRegion.USA, usd.copy(retailCents = 2200), usd),
            mapOf(PriceRegion.USA to usd),
        )

        assertThat(unchanged).containsExactlyInAnyOrder(Country.USA, Country.CAN)
    }

    @Test
    fun `retail only edits leave the effective wholesale price unchanged`() {
        val oldRow = cad.copy(retailCents = 4000)
        val unchanged = unchangedCountries(
            CartItemIssuePriceChange(PriceRegion.CAN, oldRow, cad),
            mapOf(PriceRegion.USA to usd, PriceRegion.CAN to cad),
        )

        assertThat(unchanged).containsExactlyInAnyOrder(Country.USA, Country.CAN)
    }

    @Test
    fun `a currency change with the same cents is not unchanged`() {
        val oldRow = cad.copy(currencyCode = "USD")
        val unchanged = unchangedCountries(
            CartItemIssuePriceChange(PriceRegion.CAN, oldRow, cad),
            mapOf(PriceRegion.USA to usd, PriceRegion.CAN to cad),
        )

        assertThat(unchanged).containsExactly(Country.USA)
    }

    @Test
    fun `regional row insertion and deletion leave an unrelated effective price unchanged`() {
        val countries = listOf(Country.USA)
        val usaRows = mapOf(PriceRegion.USA to usd)
        val inserted = unchangedCountries(
            CartItemIssuePriceChange(PriceRegion.CAN, null, cad),
            usaRows + (PriceRegion.CAN to cad),
            countries,
        )
        val deleted = unchangedCountries(
            CartItemIssuePriceChange(PriceRegion.CAN, cad, null),
            usaRows,
            countries,
        )

        assertThat(inserted).containsExactly(Country.USA)
        assertThat(deleted).containsExactly(Country.USA)
    }

    @Test
    fun `a mutation superseded by a newer write is unknown`() {
        val unchanged = unchangedCountries(
            CartItemIssuePriceChange(PriceRegion.CAN, null, cad),
            mapOf(PriceRegion.USA to usd, PriceRegion.CAN to cad.copy(wholesaleCents = 2500)),
        )

        assertThat(unchanged).isEmpty()
    }

    @Test
    fun `missing prices are not unchanged`() {
        val malformedPrice = cad.copy(wholesaleCents = null)
        val unchanged = unchangedCountries(
            CartItemIssuePriceChange(PriceRegion.CAN, cad, malformedPrice),
            mapOf(PriceRegion.USA to usd, PriceRegion.CAN to malformedPrice),
        )

        assertThat(unchanged).isEmpty()
    }

    @Test
    fun `counts unchanged stock states within each range`() {
        assertThat(hasUnchangedInventoryState(8, 6, quantity = 6)).isTrue()
        assertThat(hasUnchangedInventoryState(3, 5, quantity = 6)).isTrue()
        assertThat(hasUnchangedInventoryState(-1, 0, quantity = 6)).isTrue()
    }

    @Test
    fun `does not count transitions into or out of insufficient or zero stock`() {
        assertThat(hasUnchangedInventoryState(6, 5, quantity = 6)).isFalse()
        assertThat(hasUnchangedInventoryState(5, 6, quantity = 6)).isFalse()
        assertThat(hasUnchangedInventoryState(1, 0, quantity = 6)).isFalse()
        assertThat(hasUnchangedInventoryState(0, 1, quantity = 6)).isFalse()
    }

    @Test
    fun `row absence and untracked inventory are unrestricted in the stock validators`() {
        assertThat(hasUnchangedInventoryState(null, 6, quantity = 6)).isTrue()
        assertThat(hasUnchangedInventoryState(6, null, quantity = 6)).isTrue()
        assertThat(hasUnchangedInventoryState(null, 5, quantity = 6)).isFalse()
        assertThat(hasUnchangedInventoryState(0, null, quantity = 6)).isFalse()
    }

    @Test
    fun `uses the validators for backorders and paused sales`() {
        assertThat(
            hasUnchangedInventoryState(0, 6, quantity = 6, subject = subject.copy(allowSalesWhenOutOfStock = true)),
        ).isTrue()
        assertThat(
            hasUnchangedInventoryState(0, 6, quantity = 6, subject = subject.copy(optionSalesPaused = true)),
        ).isTrue()
    }

    @Test
    fun `fails open when a candidate is a prepack or collection type is unknown`() {
        assertThat(hasUnchangedInventoryState(10, 11, quantity = 6, isPrePack = true)).isFalse()
        assertThat(hasUnchangedInventoryState(10, 11, quantity = 6, isPrePack = null)).isFalse()
    }

    @Test
    fun `fails open when stock affects open sizing eligibility`() {
        assertThat(
            hasUnchangedInventoryState(10, 11, quantity = 6, subject = subject.copy(isOpenSizing = true)),
        ).isFalse()
    }

    private fun unchangedCountries(
        change: CartItemIssuePriceChange,
        rows: Map<PriceRegion, CartItemIssuePriceRow>,
        countries: List<Country> = listOf(Country.USA, Country.CAN),
    ): Set<Country> = counterfactuals.findUnchangedPriceCountries(
        productOptionToken = subject.productOptionToken,
        brandToken = subject.brandToken,
        change = change,
        retailerCountries = countries,
        persistedRows = rows,
    )

    private fun hasUnchangedInventoryState(
        oldUnits: Long?,
        newUnits: Long?,
        quantity: Long,
        isPrePack: Boolean? = false,
        subject: CartItemIssueShadowCounterfactuals.InventorySubject = this.subject,
    ): Boolean = counterfactuals.hasUnchangedInventoryState(
        change = CartItemIssueInventoryChange(oldUnits, newUnits),
        subject = subject,
        cartItemToken = cartItemToken,
        cartToken = cartToken,
        quantity = quantity,
        isPrePack = isPrePack,
    )
}
