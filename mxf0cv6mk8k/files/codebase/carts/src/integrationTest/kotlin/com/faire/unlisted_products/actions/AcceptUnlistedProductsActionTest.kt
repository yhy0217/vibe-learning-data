package com.faire.unlisted_products.actions

import com.faire.address.GeoConstraints
import com.faire.api.isBadRequest
import com.faire.api.isInternalServerError
import com.faire.api.isUnauthorized
import com.faire.carts.CartSetting.UNLISTED_PRODUCTS_REQUESTS_MAX_REQUESTED_PRICE_CENTS
import com.faire.carts.TestCartsAppModule
import com.faire.carts.proto.AcceptUnlistedProductsResponse
import com.faire.carts.proto.UnlistedProduct
import com.faire.catalogs.products.getProductCreationSource
import com.faire.catalogs.products.getProductOptionsByProduct
import com.faire.catalogs.products.singleProductOrNull
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.times
import com.faire.core.time.TestClock
import com.faire.orders.FakeInternalCustomProductBrandOrderServiceApi
import com.faire.orders.brand_orders.InternalBrandOrdersForBrandApiConstants.MAX_ORDER_ITEM_QUANTITY_IN_REQUEST
import com.faire.orders.singleBrandOrderOrNull
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.OrderItem
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption.OrderabilityType
import com.faire.settings.SettingsMutator
import com.faire.test.RunJobs
import com.faire.unlisted_products.UnlistedProductsService.Companion.DEFAULT_RETAILER_PRICE_MULTIPLIER
import com.faire.unlisted_products.UnlistedProductsTestHelper
import com.faire.unlisted_products.UnlistedProductsUserTester
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.UNLISTED_PRODUCTS)
internal class AcceptUnlistedProductsActionTest {
    @MiskTestModule
    private val module = TestCartsAppModule()

    @Inject
    private lateinit var unlistedProductsUserTesterFactory: UnlistedProductsUserTester.Factory

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var testHelper: UnlistedProductsTestHelper

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var internalCustomProductBrandOrderServiceApi: FakeInternalCustomProductBrandOrderServiceApi

    private lateinit var brandUser: UnlistedProductsUserTester
    private lateinit var retailerUser: UnlistedProductsUserTester
    private lateinit var retailerToken: Token<RETAILER>
    private lateinit var brandToken: Token<BRAND>
    private lateinit var brandOrderToken: Token<BRAND_ORDER>
    private lateinit var cartToken: Token<CART>
    private lateinit var unlistedProductsToAccept: List<UnlistedProduct>

    @BeforeEach
    fun setup() {
        brandUser = unlistedProductsUserTesterFactory.createBrand()
        retailerUser = unlistedProductsUserTesterFactory.createRetailer()
        retailerToken = retailerUser.getRetailerToken()
        brandToken = brandUser.getBrandToken()
        brandOrderToken = testHelper.brandOrderToken
        cartToken = testHelper.cartToken
        testHelper.createCart(retailerUser.getRetailerToken(), cartToken)

        val unlistedProducts = testHelper.createUnlistedProducts(
            count = 1,
            cartToken = cartToken,
            brandToken = brandToken,
            retailerToken = retailerToken,
        )

        val createResponse = retailerUser.createOrUpdateUnlistedProducts(
            cartToken = cartToken,
            brandToken = brandToken,
            unlistedProducts = unlistedProducts,
        )

        // order the products
        val brandOrder = retailerUser.orderUnlistedProducts(unlistedProducts)

        unlistedProductsToAccept = createResponse.unlistedProducts.map { unlistedProduct ->
            unlistedProduct.copy(
                brandOrderToken = brandOrder.token.id,
            )
        }

        internalCustomProductBrandOrderServiceApi.clearThrowables()
    }

    @Test
    @RunJobs
    fun `creates products and add to brandOrder and accepts unlisted products with the product tokens`() {
        // creates 2 unlisted products
        val unlistedProducts = testHelper.createUnlistedProducts(
            count = 2,
            cartToken = cartToken,
            brandToken = brandToken,
            retailerToken = retailerToken,
        )

        val createResponse = retailerUser.createOrUpdateUnlistedProducts(
            cartToken = cartToken,
            brandToken = brandToken,
            unlistedProducts = unlistedProducts,
        )

        // order the products
        val brandOrder = retailerUser.orderUnlistedProducts(unlistedProducts)

        // accept one of the products
        val unlistedProductsToAccept = createResponse.unlistedProducts.take(1).map { unlistedProduct ->
            unlistedProduct.copy(
                brandOrderToken = brandOrder.token.id,
            )
        }

        val acceptResponse = brandUser.acceptUnlistedProducts(unlistedProductsToAccept)

        verifyProductCreation(acceptResponse, unlistedProductsToAccept)

        verifyProductsInBrandOrder(acceptResponse)

        testHelper.verifyDbUnlistedProductsExists(
            cartToken = cartToken,
            brandToken = brandToken,
            unlistedProducts = unlistedProductsToAccept,
            state = UnlistedProduct.State.ACCEPTED,
            stateToQuery = UnlistedProduct.State.ACCEPTED,
        )

        verifyAcceptResponse(acceptResponse, unlistedProductsToAccept)

        internalCustomProductBrandOrderServiceApi.clearThrowables()
    }

    @Test
    fun `should not accept unlisted products from another cart`() {
        // creates unlisted products for brandToken
        val unlistedProducts = testHelper.createUnlistedProducts(
            count = 2,
            cartToken = cartToken,
            brandToken = brandToken,
            retailerToken = retailerToken,
        )
        val createResponse = retailerUser.createOrUpdateUnlistedProducts(
            cartToken = cartToken,
            brandToken = brandToken,
            unlistedProducts = unlistedProducts,
        )

        // creates unlisted products for another brandToken in another cart
        val anotherCartToken = testHelper.createCart(retailerToken)
        val anotherUnlistedProducts = testHelper.createUnlistedProducts(
            count = 2,
            cartToken = anotherCartToken,
            brandToken = brandToken,
            retailerToken = retailerToken,
        )
        retailerUser.createOrUpdateUnlistedProducts(
            cartToken = anotherCartToken,
            brandToken = brandToken,
            unlistedProducts = anotherUnlistedProducts,
        )

        // order the products
        val brandOrder = retailerUser.orderUnlistedProducts(unlistedProducts)
        retailerUser.orderUnlistedProducts(anotherUnlistedProducts)

        // accept products from first order
        val unlistedProductsToAccept = createResponse.unlistedProducts.map { unlistedProduct ->
            unlistedProduct.copy(
                brandOrderToken = brandOrder.token.id,
            )
        }
        brandUser.acceptUnlistedProducts(unlistedProductsToAccept)

        // first order is accepted
        testHelper.verifyDbUnlistedProductsExists(
            cartToken = cartToken,
            brandToken = brandToken,
            unlistedProducts = unlistedProductsToAccept,
            state = UnlistedProduct.State.ACCEPTED,
            stateToQuery = UnlistedProduct.State.ACCEPTED,
        )

        // second order is untouched in ORDERED state
        testHelper.verifyDbUnlistedProductsExists(
            cartToken = anotherCartToken,
            brandToken = brandToken,
            unlistedProducts = anotherUnlistedProducts,
            state = UnlistedProduct.State.ORDERED,
            stateToQuery = UnlistedProduct.State.ORDERED,
        )
    }

    @Test
    fun `unlisted products to accept should have same brand token as in session`() {
        assertThatThrownBy {
            brandUser.acceptUnlistedProducts(
                testHelper.createUnlistedProducts(
                    count = 2,
                    brandToken = "b_some_token".toToken(),
                ),
            )
        }.isUnauthorized()
    }

    @Test
    fun `unlisted products to accept should all have a token`() {
        assertThatThrownBy {
            brandUser.acceptUnlistedProducts(
                testHelper.createUnlistedProducts(
                    count = 2,
                    brandToken = brandToken,
                    retailerToken = retailerToken,
                    cartToken = cartToken,
                ),
            )
        }.isBadRequest("All unlisted products must have a token")
    }

    @Test
    fun `can only be used by brands`() {
        val retailerUser = unlistedProductsUserTesterFactory.createRetailer()
        val basicUser = unlistedProductsUserTesterFactory.createBasicUser()

        assertThatThrownBy { retailerUser.acceptUnlistedProducts(testHelper.createUnlistedProducts(1)) }
            .isUnauthorized()

        assertThatThrownBy { basicUser.acceptUnlistedProducts(testHelper.createUnlistedProducts(1)) }
            .isUnauthorized()
    }

    @Test
    fun `creates custom preorder product when brand order is preorder`() {
        val unlistedProducts = testHelper.createUnlistedProducts(
            count = 1,
            cartToken = cartToken,
            brandToken = brandToken,
            retailerToken = retailerToken,
        )

        val createResponse = retailerUser.createOrUpdateUnlistedProducts(
            cartToken = cartToken,
            brandToken = brandToken,
            unlistedProducts = unlistedProducts,
        )

        val brandOrder = retailerUser.orderUnlistedProducts(
            unlistedProducts = unlistedProducts,
            originalPreorderShipDate = clock.currentDateTime().plusDays(7),
        )

        // accepts the product
        val unlistedProductsToAccept = createResponse.unlistedProducts.map { unlistedProduct ->
            unlistedProduct.copy(
                brandOrderToken = brandOrder.token.id,
            )
        }

        val acceptResponse = brandUser.acceptUnlistedProducts(unlistedProductsToAccept)

        verifyProductCreation(
            acceptResponse = acceptResponse,
            unlistedProductsToAccept = unlistedProductsToAccept,
            isPreorder = true,
        )

        verifyProductsInBrandOrder(acceptResponse)

        testHelper.verifyDbUnlistedProductsExists(
            cartToken = cartToken,
            brandToken = brandToken,
            unlistedProducts = unlistedProductsToAccept,
            state = UnlistedProduct.State.ACCEPTED,
            stateToQuery = UnlistedProduct.State.ACCEPTED,
        )

        verifyAcceptResponse(acceptResponse, unlistedProductsToAccept)
    }

    @Test
    fun `wholesalePrice needs to be equal or under the amount set in settings`() {
        val maxAmountCentsLimit = 100_00L
        settingsMutator.writeSingleValue(UNLISTED_PRODUCTS_REQUESTS_MAX_REQUESTED_PRICE_CENTS, maxAmountCentsLimit)

        assertThatThrownBy {
            brandUser.acceptUnlistedProducts(
                testHelper.createUnlistedProducts(
                    count = 1,
                    brandToken = brandToken,
                    wholesalePrice = FaireMoney(
                        amountCents = maxAmountCentsLimit + 1,
                        currency = CurrencyUnit.USD.name,
                    ),
                    generateToken = true,
                ),
            )
        }.isBadRequest()
            .hasMessage("unlisted_product must have a wholesale_price.amount_cents less than or equal to $maxAmountCentsLimit cents")
    }

    @Test
    fun `wholesalePrice must have valid amountCents`() {
        assertThatThrownBy {
            brandUser.acceptUnlistedProducts(
                testHelper.createUnlistedProducts(
                    count = 1,
                    brandToken = brandToken,
                    generateToken = true,
                    wholesalePrice = null,
                ),
            )
        }.isBadRequest()
            .hasMessage("unlisted_product must have a wholesale_price")

        assertThatThrownBy {
            brandUser.acceptUnlistedProducts(
                testHelper.createUnlistedProducts(
                    count = 1,
                    brandToken = brandToken,
                    generateToken = true,
                    wholesalePrice = FaireMoney(
                        amountCents = null,
                        currency = CurrencyUnit.USD.name,
                    ),
                ),
            )
        }.isBadRequest()
            .hasMessage("unlisted_product must have a wholesale_price.amount_cents")
    }

    @Test
    fun `wholesalePrice can be zero`() {
        val unlistedProducts = testHelper.createUnlistedProducts(
            count = 1,
            brandToken = brandToken,
            retailerToken = retailerToken,
            cartToken = cartToken,
            wholesalePrice = FaireMoney(
                amountCents = 0,
                currency = CurrencyUnit.USD.name,
            ),
        )

        val createResponse = retailerUser.createOrUpdateUnlistedProducts(
            cartToken = cartToken,
            brandToken = brandToken,
            unlistedProducts = unlistedProducts,
        )

        val brandOrder = retailerUser.orderUnlistedProducts(unlistedProducts)
        val unlistedProductsToAccept = createResponse.unlistedProducts
            .map { it.copy(brandOrderToken = brandOrder.token.id) }
        brandUser.acceptUnlistedProducts(unlistedProductsToAccept)

        testHelper.verifyDbUnlistedProductsExists(
            cartToken = cartToken,
            brandToken = brandToken,
            unlistedProducts = unlistedProductsToAccept,
            state = UnlistedProduct.State.ACCEPTED,
            stateToQuery = UnlistedProduct.State.ACCEPTED,
        )
    }

    @Test
    fun `wholesalePrice must have valid currency`() {
        assertThatThrownBy {
            brandUser.acceptUnlistedProducts(
                testHelper.createUnlistedProducts(
                    count = 1,
                    brandToken = brandToken,
                    generateToken = true,
                    wholesalePrice = FaireMoney(
                        amountCents = 10L,
                        currency = null,
                    ),
                ),
            )
        }.isBadRequest()
            .hasMessage("unlisted_product must have a wholesale_price.currency")
    }

    @Test
    fun `quantity must be valid`() {
        assertThatThrownBy {
            brandUser.acceptUnlistedProducts(
                testHelper.createUnlistedProducts(
                    count = 1,
                    brandToken = brandToken,
                    generateToken = true,
                    quantity = null,
                ),
            )
        }.isBadRequest()
            .hasMessage("unlisted_product must have a quantity")

        assertThatThrownBy {
            brandUser.acceptUnlistedProducts(
                testHelper.createUnlistedProducts(
                    count = 1,
                    brandToken = brandToken,
                    generateToken = true,
                    quantity = 0,
                ),
            )
        }.isBadRequest()
            .hasMessage("unlisted_product must have a quantity")

        assertThatThrownBy {
            brandUser.acceptUnlistedProducts(
                testHelper.createUnlistedProducts(
                    count = 1,
                    brandToken = brandToken,
                    generateToken = true,
                    quantity = MAX_ORDER_ITEM_QUANTITY_IN_REQUEST + 1,
                ),
            )
        }.isBadRequest()
            .hasMessage("unlisted_product must have a quantity less than or equal to $MAX_ORDER_ITEM_QUANTITY_IN_REQUEST")
    }

    @Test
    fun `surface errors from internal createCustomProduct api to caller`() {
        val exceptionThrownByInternalService = Exception("Internal server error createCustomProduct")
        val method = "createCustomProduct"
        internalCustomProductBrandOrderServiceApi.addThrowableToThrow(method, exceptionThrownByInternalService)
        assertThatThrownBy { brandUser.acceptUnlistedProducts(unlistedProductsToAccept) }
            .isInternalServerError()
            .hasMessage("Failed to $method for unlisted products: internal request failed with statusCode: 500 and message ${exceptionThrownByInternalService.message}")
    }

    @Test
    fun `surface errors from internal addOrderItemsToBrandOrder api to caller`() {
        val exceptionThrownByInternalService = Exception("Internal server error addOrderItemsToBrandOrder")
        val method = "addOrderItemsToBrandOrder"
        internalCustomProductBrandOrderServiceApi.addThrowableToThrow(method, exceptionThrownByInternalService)
        assertThatThrownBy { brandUser.acceptUnlistedProducts(unlistedProductsToAccept) }
            .isInternalServerError()
            .hasMessage("Failed to $method for unlisted products: internal request failed with statusCode: 500 and message ${exceptionThrownByInternalService.message}")
    }

    private fun verifyAcceptResponse(
        acceptResponse: AcceptUnlistedProductsResponse,
        unlistedProductsToAccept: List<UnlistedProduct>,
    ) {
        assertThat(acceptResponse.unlistedProducts)
            .usingRecursiveFieldByFieldElementComparatorOnFields(*testHelper.fieldsToCompareForCreate.toTypedArray())
            .containsExactlyInAnyOrderElementsOf(unlistedProductsToAccept)
        assertThat(acceptResponse.unlistedProducts)
            .allMatch { it.state == UnlistedProduct.State.ACCEPTED }
        assertThat(acceptResponse.unlistedProducts.map { it.token })
            .containsExactlyInAnyOrderElementsOf(unlistedProductsToAccept.map { it.token })
        assertThat(acceptResponse.unlistedProducts.map { it.productToken })
            .allMatch { it != null }
    }

    private fun verifyProductCreation(
        acceptResponse: AcceptUnlistedProductsResponse,
        unlistedProductsToAccept: List<UnlistedProduct>,
        isPreorder: Boolean = false,
    ) {
        assertThat(acceptResponse.unlistedProducts).allSatisfy { unlistedProduct ->
            val product = serviceEventFixture.singleProductOrNull(unlistedProduct.productToken!!.toToken())!!

            with(product) {
                val unlistedProduct = unlistedProductsToAccept.first {
                    it.name == name && it.brandToken == brandToken.id
                }
                assertThat(merchandisingType).isEqualTo(Product.MerchandisingType.CUSTOM)
                assertThat(lifecycleState).isEqualTo(Product.LifecycleState.SOFT_DELETED)

                val options = serviceEventFixture.getProductOptionsByProduct(token)
                assertThat(options).singleElement().satisfies { option ->
                    assertThat(option.prices).singleElement().satisfies { price ->
                        price.wholesalePrice == unlistedProduct.wholesalePrice
                        price.retailPrice == unlistedProduct.wholesalePrice?.times(DEFAULT_RETAILER_PRICE_MULTIPLIER)
                        price.geoConstraint == GeoConstraints.USA_GEOCONSTRAINT
                    }
                    val orderabilityType = if (isPreorder) OrderabilityType.PREORDER else OrderabilityType.IMMEDIATE
                    assertThat(option.orderabilityType).isEqualTo(orderabilityType)
                }
            }

            with(serviceEventFixture.getProductCreationSource(product.token)) {
                assertThat(createdWith).isEqualTo(Product.CreatedWith.UNLISTED_PRODUCTS)
            }
        }
    }

    private fun verifyProductsInBrandOrder(acceptResponse: AcceptUnlistedProductsResponse) {
        assertThat(acceptResponse.unlistedProducts).allSatisfy { unlistedProduct ->
            with(unlistedProduct) {
                // Products are created through ServiceEventFixture as FakeCatalogsRPCServiceClient
                // that's used to create the products uses it to replicate the products in tests
                val brandOrder = serviceEventFixture.singleBrandOrderOrNull(brandOrderToken!!.toToken())!!
                val product = serviceEventFixture.singleProductOrNull(productToken!!.toToken<PRODUCT>())!!
                val productOption = serviceEventFixture.getProductOptionsByProduct(product.token).single()

                val brandOrderItem = brandOrder.items.single { brandOrderItem ->
                    brandOrderItem.productOptionToken == productOption.token
                }
                assertThat(brandOrderItem.brandOrderToken!!.id).isEqualTo(brandOrderToken)
                assertThat(brandOrderItem.quantity).isEqualTo(quantity)
                assertThat(brandOrderItem.productToken).isEqualTo(product.token)
                assertThat(brandOrderItem.type).isEqualTo(OrderItem.Type.PRODUCT)
            }
        }
    }
}
