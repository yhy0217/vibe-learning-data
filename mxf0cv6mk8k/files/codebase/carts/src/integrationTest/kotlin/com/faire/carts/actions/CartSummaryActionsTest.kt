package com.faire.carts.actions

import com.faire.api.isIllegalArgumentException
import com.faire.api.isIllegalStateException
import com.faire.api.isNotFound
import com.faire.api.isTooManyRequests
import com.faire.carts.CalculatedOrderStub
import com.faire.carts.DutiesAndTaxesType.Companion.ESTIMATED_BROKERAGE_FEES
import com.faire.carts.DutiesAndTaxesType.Companion.LANDED_COST
import com.faire.carts.DutiesAndTaxesType.Companion.OUTPUT
import com.faire.carts.SeededBrandCart
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.getAllCartItems
import com.faire.carts.issues.auto_resolution.AutoResolutionTask
import com.faire.carts.issues.auto_resolution.TestAutoResolutionTaskConfigWriter
import com.faire.carts.migrating.CartsMigratingSetting.ENABLE_COMBINED_DTFS_UX_260727
import com.faire.carts.proto.GetCartSummaryRequest
import com.faire.carts.retailers.RetailerUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isEqualToUSD
import com.faire.core.money.moneyOf
import com.faire.orders.CalculatedBrandOrderFixture
import com.faire.orders.FakeInternalOrderCalculatorServiceApi
import com.faire.proto.carts.BatchUpdateCartItemSelectedRequest
import com.faire.proto.carts.CartSummaryResponseV2
import com.faire.proto.carts.GetFaireSourceCartSummaryRequest
import com.faire.proto.carts.LoadStrategy
import com.faire.proto.data.Address
import com.faire.proto.data.CartDisclaimerCandidate
import com.faire.proto.data.CartDisclaimerCandidate.Provider.DISCOVERY_TERMS
import com.faire.proto.data.CartDisclaimerContext
import com.faire.proto.data.CartDisclaimerContext.Surface.SIDE_CART_SUMMARY
import com.faire.proto.data.CartDisclaimerResult
import com.faire.proto.data.Disclaimer
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.proto.data.FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US
import com.faire.proto.data.LineItemStyle
import com.faire.proto.data.OrderSummaryLineItem
import com.faire.proto.data.Product
import com.faire.proto.data.TaxDetail
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.settings.SettingsMutator
import com.faire.tasks.TestTaskRunner
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val CART_ITEM_QUANTITY = 10L
private const val DTF_LINE_NAME = "Est. duties, GST & fees"
private const val MISSING_DTF_BLOCK_MESSAGE = "Order-calculator RPC returned no duties, taxes and fees"
private const val RATE_LIMITED_MESSAGE = "Order-calculator RPC was rate limited"
private const val RPC_SERVER_ERROR_MESSAGE_PREFIX = "Order-calculator RPC call failed with code 500: "

private val MONOLITH_SIDE_CART_DISCLAIMER = Disclaimer(
    type = Disclaimer.Type.DISCOVERY_NET_90_BRAND_SIDE_CART_UPSELL,
    backgroundColor = "#E2E7F0",
    message = "<b>90 days to pay</b> for your first order with this brand!",
)

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class CartSummaryActionsTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var internalOrderCalculatorServiceApi: FakeInternalOrderCalculatorServiceApi

    @Inject
    private lateinit var calculatedOrderStub: CalculatedOrderStub

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var autoResolutionTaskConfigWriter: TestAutoResolutionTaskConfigWriter

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun setup() {
        settingsMutator.writeSingleValue(ENABLE_COMBINED_DTFS_UX_260727, true)

        retailerUser = retailerUserTesterFactory.create()
    }

    @Test
    fun `cart summary is computed from the calculated order`() {
        val brandCart = addBrandCart()
        calculatedOrderStub.stubCalculatedOrder(retailerUser.retailerToken, brandCart)

        val summary = retailerUser.getCartSummary(brandTokens = listOf(brandCart.brandToken.id))

        assertSummaryOfBrand(summary, brandCart.brandToken)
        assertThat(summary.dtfLineItems()).isEmpty()
    }

    @Test
    fun `cart summary forwards an owned shipping address token to the calculator`() {
        val brandCart = addBrandCart()
        calculatedOrderStub.stubCalculatedOrder(retailerUser.retailerToken, brandCart)
        val shippingAddressToken = testSetupHelper.createAddress(
            address = Address(country = "USA", postalCode = "94107"),
            retailerToken = retailerUser.retailerToken,
        ).token

        retailerUser.getCartSummary(
            brandTokens = listOf(brandCart.brandToken.id),
            shippingAddressToken = shippingAddressToken.id,
        )

        assertThat(internalOrderCalculatorServiceApi.lastRequest!!.shippingAddressToken)
            .isEqualTo(shippingAddressToken.id)
    }

    @Test
    fun `cart summary with another retailer's shipping address token is rejected`() {
        val brandCart = addBrandCart()
        calculatedOrderStub.stubCalculatedOrder(retailerUser.retailerToken, brandCart)
        val victimRetailer = retailerUserTesterFactory.create()
        val victimAddressToken = testSetupHelper.createAddress(
            address = Address(country = "USA", postalCode = "94107"),
            retailerToken = victimRetailer.retailerToken,
        ).token

        assertThatThrownBy {
            retailerUser.getCartSummary(
                brandTokens = listOf(brandCart.brandToken.id),
                shippingAddressToken = victimAddressToken.id,
            )
        }.isNotFound()
    }

    @Test
    fun `cart summary is computed from the calculated order over the RPC`() {
        val brandCart = addBrandCart()
        calculatedOrderStub.stubCalculatedOrder(retailerUser.retailerToken, brandCart)

        assertSummaryOfBrand(retailerUser.getCartSummaryOverRpc(cartSummaryRequest(brandCart)), brandCart.brandToken)
    }

    @Test
    fun `side-cart summary renders the side-cart disclaimer exactly as the calculator RPC returns it`() {
        val brandCart = addBrandCart()
        calculatedOrderStub.stubCalculatedOrder(
            retailerToken = retailerUser.retailerToken,
            brandCart = brandCart,
            cartDisclaimers = CartDisclaimerResult(
                candidates = listOf(
                    CartDisclaimerCandidate(disclaimer = MONOLITH_SIDE_CART_DISCLAIMER, provider = DISCOVERY_TERMS),
                ),
            ),
        )

        val summary = retailerUser.getCartSummary(brandTokens = listOf(brandCart.brandToken.id), isSideCart = true)

        assertThat(summary.disclaimer).isEqualTo(MONOLITH_SIDE_CART_DISCLAIMER)
        assertThat(internalOrderCalculatorServiceApi.lastRequest!!.options!!.cartDisclaimers).isEqualTo(
            CartDisclaimerContext(surface = SIDE_CART_SUMMARY, brandTokens = listOf(brandCart.brandToken.id)),
        )
    }

    @Test
    fun `side-cart summary renders no disclaimer when the calculator RPC returns none`() {
        val brandCart = addBrandCart()
        calculatedOrderStub.stubCalculatedOrder(retailerUser.retailerToken, brandCart)

        val summary = retailerUser.getCartSummary(brandTokens = listOf(brandCart.brandToken.id), isSideCart = true)

        assertSummaryOfBrand(summary, brandCart.brandToken)
    }

    @Test
    @RunJobs
    fun `cart summary keeps an empty summary for a brand whose items were all auto-removed`() {
        autoResolutionTaskConfigWriter.createSyncConfig()
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        retailerUser.addToCart(product, testSetupHelper.createProductOption(product.token), quantity = CART_ITEM_QUANTITY)
        testSetupHelper.updateProduct(product.token) { it.copy(lifecycleState = Product.LifecycleState.UNPUBLISHED) }
        taskRunner.runTask<AutoResolutionTask>()
        calculatedOrderStub.stubEmptyCalculatedOrder(retailerToken = retailerUser.retailerToken)

        val summary = retailerUser.getCartSummary(brandTokens = listOf(brand.token.id))

        assertThat(internalOrderCalculatorServiceApi.lastRequest!!.mainCartItems).isEmpty()
        assertThat(summary.brandCartSummaries.keys).containsExactly(brand.token.id)
        assertThat(summary.brandCartSummaries.getValue(brand.token.id).total).isEqualToUSD(0L)
    }

    @Test
    fun `cart summary renders the DTF block of the calculated order`() {
        val brandCart = addBrandCart()
        calculatedOrderStub.stubCalculatedOrder(
            retailerToken = retailerUser.retailerToken,
            brandCart = brandCart,
            dutiesTaxesFees = calculatedOrderStub.estimatedDutiesTaxesFees(
                brandToken = brandCart.brandToken,
                taxDetails = listOf(
                    TaxDetail(amount = moneyOf(50_00L, USD), taxType = LANDED_COST),
                    TaxDetail(amount = moneyOf(30_00L, USD), taxType = OUTPUT, name = "GST"),
                    TaxDetail(amount = moneyOf(20_00L, USD), taxType = ESTIMATED_BROKERAGE_FEES),
                ),
            ),
            destinationCountry = ISO3166Alpha3.CAN,
        )

        val summary = retailerUser.getCartSummary(
            brandTokens = listOf(brandCart.brandToken.id),
            loadStrategy = LoadStrategy.FULL,
        )

        assertSummaryOfBrand(summary, brandCart.brandToken)
        assertDtfLineOfBrand(summary, brandCart.brandToken)
    }

    @Test
    fun `cart summary fails when the calculated order has no DTF block`() {
        val brandCart = addBrandCart()
        calculatedOrderStub.stubCalculatedOrder(retailerUser.retailerToken, brandCart, dutiesTaxesFees = null)

        assertThatThrownBy { retailerUser.getCartSummary(brandTokens = listOf(brandCart.brandToken.id)) }
            .isIllegalArgumentException(MISSING_DTF_BLOCK_MESSAGE)
    }

    @Test
    fun `cart summary is rate limited when the calculator RPC is rate limited`() {
        val brandCart = addBrandCart()
        internalOrderCalculatorServiceApi.setErrorResponse(statusCode = 429, cartItemTokens = brandCart.cartItemTokens)

        assertThatThrownBy { retailerUser.getCartSummary(brandTokens = listOf(brandCart.brandToken.id)) }
            .isTooManyRequests(RATE_LIMITED_MESSAGE)
        assertThatThrownBy { retailerUser.getCartSummaryOverRpc(cartSummaryRequest(brandCart)) }
            .isTooManyRequests(RATE_LIMITED_MESSAGE)
    }

    @Test
    fun `cart summary still fails as a server error when the calculator RPC fails`() {
        val brandCart = addBrandCart()
        internalOrderCalculatorServiceApi.setErrorResponse(statusCode = 500, cartItemTokens = brandCart.cartItemTokens)

        assertThatThrownBy { retailerUser.getCartSummary(brandTokens = listOf(brandCart.brandToken.id)) }
            .isIllegalStateException()
            .hasMessageStartingWith(RPC_SERVER_ERROR_MESSAGE_PREFIX)
        assertThatThrownBy { retailerUser.getCartSummaryOverRpc(cartSummaryRequest(brandCart)) }
            .isIllegalStateException()
            .hasMessageStartingWith(RPC_SERVER_ERROR_MESSAGE_PREFIX)
    }

    @Test
    fun `Faire Source cart summary is rate limited when the calculator RPC is rate limited`() {
        val brandCart = addBrandCart(fulfilledByFaireStatus = ENROLLED_WITH_BENEFITS_US)
        internalOrderCalculatorServiceApi.setErrorResponse(statusCode = 429, cartItemTokens = brandCart.cartItemTokens)
        val brandTokens = listOf(brandCart.brandToken.id)

        assertThatThrownBy { retailerUser.getFaireSourceCartSummary(brandTokens = brandTokens) }
            .isTooManyRequests(RATE_LIMITED_MESSAGE)
        assertThatThrownBy {
            retailerUser.getFaireSourceCartSummaryOverRpc(GetFaireSourceCartSummaryRequest(brandTokens = brandTokens))
        }.isTooManyRequests(RATE_LIMITED_MESSAGE)
    }

    @Test
    fun `Faire Source cart summary is computed from the calculated order`() {
        val brandCart = addBrandCart(fulfilledByFaireStatus = ENROLLED_WITH_BENEFITS_US)
        calculatedOrderStub.stubCalculatedOrder(retailerUser.retailerToken, brandCart)

        val summary = retailerUser.getFaireSourceCartSummary(brandTokens = listOf(brandCart.brandToken.id))

        assertSummaryOfBrand(summary, brandCart.brandToken)
        assertThat(summary.dtfLineItems()).isEmpty()
    }

    @Test
    fun `Faire Source cart summary is computed from the calculated order over the RPC`() {
        val brandCart = addBrandCart(fulfilledByFaireStatus = ENROLLED_WITH_BENEFITS_US)
        calculatedOrderStub.stubCalculatedOrder(retailerUser.retailerToken, brandCart)
        val request = GetFaireSourceCartSummaryRequest(brandTokens = listOf(brandCart.brandToken.id))

        assertSummaryOfBrand(retailerUser.getFaireSourceCartSummaryOverRpc(request), brandCart.brandToken)
    }

    @Test
    fun `Faire Source cart summary renders the DTF block of the calculated order`() {
        val brandCart = addBrandCart(fulfilledByFaireStatus = ENROLLED_WITH_BENEFITS_US)
        calculatedOrderStub.stubCalculatedOrder(
            retailerToken = retailerUser.retailerToken,
            brandCart = brandCart,
            dutiesTaxesFees = calculatedOrderStub.estimatedDutiesTaxesFees(
                brandToken = brandCart.brandToken,
                taxDetails = listOf(
                    TaxDetail(amount = moneyOf(50_00L, USD), taxType = LANDED_COST),
                    TaxDetail(amount = moneyOf(30_00L, USD), taxType = OUTPUT, name = "GST"),
                    TaxDetail(amount = moneyOf(20_00L, USD), taxType = ESTIMATED_BROKERAGE_FEES),
                ),
            ),
            destinationCountry = ISO3166Alpha3.CAN,
        )

        val summary = retailerUser.getFaireSourceCartSummary(brandTokens = listOf(brandCart.brandToken.id))

        assertSummaryOfBrand(summary, brandCart.brandToken)
        assertDtfLineOfBrand(summary, brandCart.brandToken)
    }

    @Test
    fun `Faire Source cart summary fails when the calculated order has no DTF block`() {
        val brandCart = addBrandCart(fulfilledByFaireStatus = ENROLLED_WITH_BENEFITS_US)
        calculatedOrderStub.stubCalculatedOrder(retailerUser.retailerToken, brandCart, dutiesTaxesFees = null)

        assertThatThrownBy { retailerUser.getFaireSourceCartSummary(brandTokens = listOf(brandCart.brandToken.id)) }
            .isIllegalArgumentException(MISSING_DTF_BLOCK_MESSAGE)
    }

    @Test
    fun `Faire Source cart summary totals only the selected items when asked`() {
        val brandCart = addBrandCart(fulfilledByFaireStatus = ENROLLED_WITH_BENEFITS_US, productCount = 2)
        val (selectedItemToken, unselectedItemToken) = brandCart.cartItemTokens
        retailerUser.batchUpdateCartItemsSelected(
            BatchUpdateCartItemSelectedRequest(selectedByCartItemToken = mapOf(unselectedItemToken.id to false)),
        )
        calculatedOrderStub.stubCalculatedOrder(
            retailerToken = retailerUser.retailerToken,
            brandCart = brandCart,
            brandOrder = CalculatedBrandOrderFixture(subtotal = moneyOf(100_00L, USD)),
            cartItemTokens = listOf(selectedItemToken),
        )
        calculatedOrderStub.stubCalculatedOrder(retailerUser.retailerToken, brandCart)

        val selectedItemsSummary = retailerUser.getFaireSourceCartSummary(
            brandTokens = listOf(brandCart.brandToken.id),
            includeOnlySelectedItems = true,
        )
        val allItemsSummary = retailerUser.getFaireSourceCartSummary(brandTokens = listOf(brandCart.brandToken.id))

        assertThat(selectedItemsSummary.cartSummary!!.total).isEqualToUSD(100_00L)
        assertThat(allItemsSummary.cartSummary!!.total).isEqualToUSD(250_00L)
    }

    private fun addBrandCart(
        fulfilledByFaireStatus: FulfilledByFaireStatusType = FulfilledByFaireStatusType.NOT_ENROLLED,
        productCount: Int = 1,
    ): SeededBrandCart {
        val brand = testSetupHelper.createBrand(fulfilledByFaireStatus = fulfilledByFaireStatus)
        val cartItemTokens = List(productCount) {
            val (_, product, productOption) = testSetupHelper.createProduct(brand)
            retailerUser.addToCart(product, productOption, quantity = CART_ITEM_QUANTITY)
                .getAllCartItems()
                .single { it.productToken == product.token.id }
                .token!!
                .toToken<CART_ITEM>()
        }
        return SeededBrandCart(brandToken = brand.token, cartItemTokens = cartItemTokens)
    }

    private fun cartSummaryRequest(brandCart: SeededBrandCart): GetCartSummaryRequest {
        return GetCartSummaryRequest(
            brandTokens = listOf(brandCart.brandToken.id),
            isSideCart = false,
            loadStrategy = LoadStrategy.FULL,
        )
    }

    private fun assertSummaryOfBrand(summary: CartSummaryResponseV2, brandToken: Token<BRAND>) {
        with(summary) {
            assertThat(cartToken).isEqualTo(retailerUser.cartToken.id)
            assertThat(cartSummary!!.total).isEqualToUSD(250_00L)
            assertThat(brandCartSummaries.keys).containsExactly(brandToken.id)
            assertThat(brandCartSummaries.getValue(brandToken.id).total).isEqualToUSD(250_00L)
            assertThat(disclaimer).isNull()
        }
    }

    private fun assertDtfLineOfBrand(summary: CartSummaryResponseV2, brandToken: Token<BRAND>) {
        with(summary.dtfLineItems().single()) {
            assertThat(name).isEqualTo(DTF_LINE_NAME)
            assertThat(valueMoney).isEqualToUSD(100_00L)
        }
        val brandDtfLineItems = summary.brandCartSummaries.getValue(brandToken.id).orderSummaryLineItems
            .filter { it.style == LineItemStyle.FEES_EXCLUDED_FROM_TOTAL }
        assertThat(brandDtfLineItems.map { it.name }).containsExactly(DTF_LINE_NAME)
    }

    private fun CartSummaryResponseV2.dtfLineItems(): List<OrderSummaryLineItem> {
        return cartSummary!!.generalLineItems.filter { it.style == LineItemStyle.FEES_EXCLUDED_FROM_TOTAL }
    }
}
