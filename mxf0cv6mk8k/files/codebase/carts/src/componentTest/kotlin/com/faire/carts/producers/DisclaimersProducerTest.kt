package com.faire.carts.producers

import com.faire.address.Country
import com.faire.carts.AllCartDisclaimers
import com.faire.carts.BrandCartFixture
import com.faire.carts.CartBrandFixture
import com.faire.carts.CartItemFixture
import com.faire.carts.CartProductForCartRetrievalFixture
import com.faire.carts.CartRetailerFixture
import com.faire.carts.TaxonomyRestrictionValueV3Fixture
import com.faire.carts.v2.CartBrand
import com.faire.carts.v2.CartProductForCartRetrieval
import com.faire.carts.v2.CartRetailer
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.Clock
import com.faire.core.time.TestClockModule
import com.faire.proto.data.Disclaimer
import com.faire.restricted_products.AlcoholProductRetailer
import com.faire.restricted_products.AlcoholProductUtils.AlcoholProductUtilsProduct
import com.faire.restricted_products.AlcoholSalesDisclaimerGenerator
import com.faire.restricted_products.TaxonomyRestrictionValueV3
import com.faire.retailers.restrictions.CartRetailerRestrictionsDisclaimerGenerator
import com.faire.taxes.CartTaxDisclaimerGenerator
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.containsExactly
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.CART)
internal class DisclaimersProducerTest {
    private val cartTaxDisclaimerGeneratorStub = mockk<CartTaxDisclaimerGenerator>()
    private val cartRetailerRestrictionsDisclaimerGeneratorStub = mockk<CartRetailerRestrictionsDisclaimerGenerator>()
    private val alcoholSalesDisclaimerGeneratorStub = mockk<AlcoholSalesDisclaimerGenerator>()

    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            bind<CartTaxDisclaimerGenerator>().toInstance(cartTaxDisclaimerGeneratorStub)
            bind<CartRetailerRestrictionsDisclaimerGenerator>().toInstance(
                cartRetailerRestrictionsDisclaimerGeneratorStub,
            )
            bind<AlcoholSalesDisclaimerGenerator>().toInstance(alcoholSalesDisclaimerGeneratorStub)
            install(TestClockModule())
        }
    }

    @Inject
    private lateinit var disclaimersProducer: DisclaimersProducer

    @Inject
    private lateinit var clock: Clock

    private lateinit var cartRetailer: CartRetailer
    private lateinit var cartBrand: CartBrand
    private lateinit var product: CartProductForCartRetrieval
    private lateinit var taxDisclaimer: Disclaimer
    private lateinit var retailerRestrictionsDisclaimer: Disclaimer
    private lateinit var alcoholSalesDisclaimer: Disclaimer
    private lateinit var taxonomyRestrictions: List<TaxonomyRestrictionValueV3>
    private lateinit var productToken: Token<PRODUCT>
    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setup() {
        brandToken = Token.generate<BRAND>()
        productToken = Token.generate<PRODUCT>()
        cartRetailer = CartRetailerFixture.create()
        cartBrand = CartBrandFixture.create(token = brandToken, name = "Test Brand")
        product = CartProductForCartRetrievalFixture.create(token = productToken, brandToken = brandToken)
        taxonomyRestrictions = listOf(TaxonomyRestrictionValueV3Fixture.create())
        taxDisclaimer = Disclaimer(title = "Tax Disclaimer", message = "Taxes may apply")
        retailerRestrictionsDisclaimer = Disclaimer(message = "Some restrictions apply")
        alcoholSalesDisclaimer = Disclaimer(message = "Alcohol products may have restrictions")

        val currentTime = clock.currentDateTime()
        every {
            cartTaxDisclaimerGeneratorStub.getDisclaimer(cartRetailer.toRetailerTaxInformation(), any(), currentTime)
        } returns taxDisclaimer

        every {
            cartRetailerRestrictionsDisclaimerGeneratorStub.getDisclaimer(
                destinationCountry = Country.USA,
                currency = CurrencyUnit.USD,
                taxonomyRestrictions = taxonomyRestrictions,
            )
        } returns retailerRestrictionsDisclaimer

        every {
            alcoholSalesDisclaimerGeneratorStub.getDisclaimerForProducts(
                retailer = AlcoholProductRetailer(
                    retailerToken = cartRetailer.token,
                    retailerCountry = cartRetailer.country,
                ),
                products = listOf(AlcoholProductUtilsProduct(product.token, product.taxonomyTypeToken)).toTypedArray(),
            )
        } returns alcoholSalesDisclaimer
    }

    @Test
    fun `produces returns empty map when no brand carts exist`() {
        val result = disclaimersProducer.produces(
            cartRetailer = cartRetailer,
            brandCarts = listOf(),
            cartBrands = mapOf(),
            cartProducts = mapOf(),
            taxonomyRestrictionsByBrandToken = mapOf(),
            currencyUnit = CurrencyUnit.USD,
            checkoutDisclaimerByBrandCartToken = mapOf(),
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `producer generates disclaimers for brand carts`() {
        val cartItems = listOf(CartItemFixture.create(brandToken = brandToken, productToken = productToken))
        val brandCart = BrandCartFixture.create(brandToken = brandToken, items = cartItems)
        val retailer = CartRetailerFixture.create(country = Country.USA)

        val result = disclaimersProducer.produces(
            cartRetailer = retailer,
            brandCarts = listOf(brandCart),
            cartBrands = mapOf(brandToken to cartBrand),
            cartProducts = mapOf(productToken to product),
            taxonomyRestrictionsByBrandToken = mapOf(brandToken to taxonomyRestrictions),
            currencyUnit = CurrencyUnit.USD,
            checkoutDisclaimerByBrandCartToken = mapOf(),
        )

        assertThat(result).containsExactly(
            brandToken to AllCartDisclaimers(
                fullCartDisclaimers = listOf(
                    taxDisclaimer,
                    retailerRestrictionsDisclaimer,
                    alcoholSalesDisclaimer,
                ),
                checkoutDisclaimers = listOf(
                    taxDisclaimer,
                    retailerRestrictionsDisclaimer,
                ),
            ),
        )
    }

    @Test
    fun `producer adds alcohol disclaimer only to full cart disclaimers`() {
        val cartItems = listOf(CartItemFixture.create(brandToken = brandToken, productToken = productToken))
        val brandCart = BrandCartFixture.create(brandToken = brandToken, items = cartItems)

        val result = disclaimersProducer.produces(
            cartRetailer = cartRetailer,
            brandCarts = listOf(brandCart),
            cartBrands = mapOf(brandToken to cartBrand),
            cartProducts = mapOf(productToken to product),
            taxonomyRestrictionsByBrandToken = mapOf(brandToken to taxonomyRestrictions),
            currencyUnit = CurrencyUnit.USD,
            checkoutDisclaimerByBrandCartToken = mapOf(),
        )

        val disclaimers = result.getValue(brandToken)
        assertThat(disclaimers.fullCartDisclaimers).contains(alcoholSalesDisclaimer)
        assertThat(disclaimers.checkoutDisclaimers).doesNotContain(alcoholSalesDisclaimer)
    }

    @Test
    fun `producer adds exclusivity disclaimer to full cart disclaimers if present`() {
        val cartItems = listOf(CartItemFixture.create(brandToken = brandToken, productToken = productToken))
        val brandCart = BrandCartFixture.create(brandToken = brandToken, items = cartItems)

        val result = disclaimersProducer.produces(
            cartRetailer = cartRetailer,
            brandCarts = listOf(brandCart),
            cartBrands = mapOf(brandToken to cartBrand),
            cartProducts = mapOf(productToken to product),
            taxonomyRestrictionsByBrandToken = mapOf(brandToken to taxonomyRestrictions),
            currencyUnit = CurrencyUnit.USD,
            checkoutDisclaimerByBrandCartToken = mapOf(
                brandCart.token!!.toToken<BRAND_CART>() to Disclaimer(message = "Exclusivity"),
            ),
        )

        val disclaimers = result.getValue(brandToken)
        // Check that exclusivity disclaimer is present and comes first
        assertThat(disclaimers.fullCartDisclaimers).isNotEmpty()
        assertThat(disclaimers.fullCartDisclaimers.first().message).isEqualTo("Exclusivity")
        // Check that exclusivity disclaimer is only added to fullCartDisclaimers (not checkout)
        assertThat(disclaimers.checkoutDisclaimers).doesNotContain(disclaimers.fullCartDisclaimers.first())
    }
}
