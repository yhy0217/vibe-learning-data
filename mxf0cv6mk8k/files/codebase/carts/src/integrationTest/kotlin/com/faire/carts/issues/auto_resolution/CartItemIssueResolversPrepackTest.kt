package com.faire.carts.issues.auto_resolution

import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.brands.BrandEvent
import com.faire.carts.PrePackTestUtils
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.getAllCartItemIssues
import com.faire.carts.getAllCartItems
import com.faire.carts.getSingleCartItem
import com.faire.carts.persistence.CartItemQueries
import com.faire.carts.persistence.CartQueries
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.PriceBuilder
import com.faire.carts.test.ProductBuilder
import com.faire.carts.test.TestSetupProduct
import com.faire.catalogs.prepack.ProductCollectionEvent
import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.PREPACK_ITEM
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isEqualToUSD
import com.faire.core.money.moneyOf
import com.faire.persistence.Transactor
import com.faire.proto.currency.CurrencyUnit.USD
import com.faire.proto.data.ProductCollection.State.DRAFT
import com.faire.proto.data.ProductOption
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.containsExactly
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class CartItemIssueResolversPrepackTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var prePackTestUtils: PrePackTestUtils

    @Inject
    private lateinit var autoResolutionEngine: AutoResolutionEngine

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var brand: BrandEvent
    private lateinit var product: TestSetupProduct
    private lateinit var prepack: ProductCollectionEvent

    @BeforeEach
    fun setup() {
        retailerUser = retailerUserTesterFactory.create()
        brand = testSetupHelper.createBrand()

        val priceSetup: PriceBuilder.() -> Unit = {
            wholesalePriceCents(10_00L)
            retailPriceCents(20_00L)
        }
        product = productBuilderProvider.get()
            .addProductOptionVariant("size", "S", priceSetup = priceSetup)
            .addProductOptionVariant("size", "M", priceSetup = priceSetup)
            .build(brand)

        prepack = prePackTestUtils.makePrePackFrom2OptionProduct(
            product = product.productEvent,
            productOption1 = product.options[0],
            productOption2 = product.options[1],
        )

        retailerUser.addPrePackToCart(prepack.token, quantity = 6L)
    }

    @Test
    @RunJobs
    fun `remove resolver will remove prepack from cart`() {
        testSetupHelper.updateProductCollection(prepack.token) { event -> event.copy(state = DRAFT) }

        autoResolutionEngine.autoResolveCartItemIssues(retailerUser.cartToken, brand.token, skipReasonsForNonPrepackItems = setOf())
        with(retailerUser.getCart()) {
            assertThat(getAllCartItems()).isEmpty()
            assertThat(getAllCartItemIssues()).isEmpty()
        }
    }

    @Test
    @RunJobs
    fun `change quantity resolver can handle changing prepack compositions`() {
        val newOption1 = testSetupHelper.createProductOption(product.token)
        val newOption2 = testSetupHelper.createProductOption(product.token)
        testSetupHelper.updateProductCollection(prepack.token) { event ->
            event.copy(
                description = "2-2-3-2; S-L",
                prepackItems = listOf(
                    prepack.prepackItems.first(),
                    prepack.prepackItems.last(),
                    ProductCollectionEvent.Item(
                        token = Token.generate(),
                        productOptionToken = newOption1.token,
                        productToken = product.token,
                        quantity = 2L,
                    ),
                    ProductCollectionEvent.Item(
                        token = Token.generate(),
                        productOptionToken = newOption2.token,
                        productToken = product.token,
                        quantity = 3L,
                    ),
                ),
            )
        }

        val cart = retailerUser.getCart()
        assertThat(cart.getSingleCartItem().quantity).isGreaterThan(0L) // quantity is non-deterministic until we resolve the issues, but > 0

        val cartToken = cart.token!!.toToken<CART>()
        autoResolutionEngine.autoResolveCartItemIssues(cartToken, brand.token, skipReasonsForNonPrepackItems = setOf())

        assertThat(retailerUser.getCart().getSingleCartItem().quantity).isEqualTo(6)

        val expectedProductOptionTokens = prepack.prepackItems.map { it.productOptionToken } + listOf(
            newOption1.token,
            newOption2.token,
        )
        transactor.callPrimaryReadOnly { session ->
            val quantityByProductOptionToken = CartItemQueries.getItemsByProductCollectionToken(
                session = session,
                cartToken = cartToken,
                productCollectionTokens = listOf(prepack.token),
            ).associate { it.productOptionToken to it.quantity }

            assertThat(quantityByProductOptionToken.keys).containsExactlyInAnyOrderElementsOf(expectedProductOptionTokens)

            assertThat(quantityByProductOptionToken).containsExactly(
                prepack.prepackItems[0].productOptionToken to 12L,
                prepack.prepackItems[1].productOptionToken to 12L,
                newOption1.token to 12L,
                newOption2.token to 18L,
            )
        }
    }

    @Test
    @RunJobs
    fun `will skip updating the prepack if we cannot validate the prepack data`() {
        val newPrepackItemToken = Token.generate<PREPACK_ITEM>()
        val newOption = testSetupHelper.createProductOption(product.token)
        testSetupHelper.updateProductCollection(prepack.token) { event ->
            event.copy(
                description = "8-2-8; S-L",
                prepackItems = listOf(
                    prepack.prepackItems.first().copy(quantity = 8L),
                    prepack.prepackItems.last(),
                    ProductCollectionEvent.Item(
                        token = newPrepackItemToken,
                        productOptionToken = newOption.token,
                        productToken = product.token,
                        quantity = 8L,
                    ),
                ),
            )
        }

        transactor.callPrimary { session ->
            val dbCart = CartQueries.findByToken(session, retailerUser.cartToken)

            dbCart.retailerToken = null

            session.update(dbCart)
        }

        autoResolutionEngine.autoResolveCartItemIssues(retailerUser.cartToken, brand.token, skipReasonsForNonPrepackItems = setOf())

        assertThat(TestErrorAppender.takeLastMessageContaining("Could not get retailer for cart ${retailerUser.cartToken}"))
            .isNotNull()
        assertThat(
            TestErrorAppender.takeLastMessageContaining(
                "Unable to fetch prices for all product options in prepack ${prepack.token}",
            ),
        ).isNotNull()
        assertThat(
            TestErrorAppender.takeLastMessageContaining(
                "Failed to resolve some issues for cart items in prepack ${prepack.token}",
            ),
        ).isNotNull()

        transactor.callPrimaryReadOnly { session ->
            val quantityByProductOptionToken = CartItemQueries.getAllCartItemsForCart(
                session = session,
                cartToken = retailerUser.cartToken,
            ).associate { it.productOptionToken to it.quantity }

            assertThat(quantityByProductOptionToken).hasSize(2)
            assertThat(quantityByProductOptionToken).doesNotContainKey(newOption.token)
            assertThat(quantityByProductOptionToken).containsExactly(
                prepack.prepackItems[0].productOptionToken to 12L,
                prepack.prepackItems[1].productOptionToken to 12L,
            )
        }
    }

    @Test
    @RunJobs
    fun `price resolver can handle changing prepack prices`() {
        for ((idx, prepackOptionToken) in prepack.prepackItems.map { it.productOptionToken }.withIndex()) {
            testSetupHelper.updateProductOption(prepackOptionToken) { event ->
                val wholesalePrice = 10_00L + (5_00L * (idx + 1)) // $15, $20
                val retailPrice = wholesalePrice * 2 // $30, $40

                event.copy(
                    prices = listOf(
                        ProductOption.Price(
                            geoConstraint = USA_GEOCONSTRAINT,
                            wholesalePrice = moneyOf(wholesalePrice, USD),
                            retailPrice = moneyOf(retailPrice, USD),
                        ),
                    ),
                )
            }
        }

        autoResolutionEngine.autoResolveCartItemIssues(retailerUser.cartToken, brand.token, skipReasonsForNonPrepackItems = setOf())
        with(retailerUser.getCart().getSingleCartItem()) {
            assertThat(price).isEqualToUSD(70_00L) // 2 items * $15 + 2 items * $20
            assertThat(retailPrice).isEqualToUSD(140_00L) // 2 items * $30 + 2 items * $40
            assertThat(totalPrice).isEqualToUSD(420_00L) // 6 prepacks * $70
            assertThat(issues).isEmpty()
        }
    }
}
