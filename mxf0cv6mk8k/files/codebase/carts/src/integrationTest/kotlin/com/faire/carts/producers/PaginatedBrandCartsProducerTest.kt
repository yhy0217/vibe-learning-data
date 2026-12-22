package com.faire.carts.producers

import com.faire.brands.BrandEvent
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.filter_sections.FilterArguments
import com.faire.carts.proto.GetCartRequest
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.ProductBuilder
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class PaginatedBrandCartsProducerTest {
    @MiskTestModule
    private val module = TestCartsAppModule()

    @Inject
    private lateinit var producer: PaginatedBrandCartsProducer

    @Inject
    private lateinit var getCartRequestValidator: ValidatedGetCartRequest.Validator

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var cartsPersistenceTestHelper: CartsPersistenceTestHelper

    private lateinit var savedForLaterCartBrand: BrandEvent
    private lateinit var activeCartBrand: BrandEvent
    private lateinit var otherActiveCartBrand: BrandEvent
    private lateinit var retailerUserTester: RetailerUserTester

    @BeforeEach
    fun setup() {
        retailerUserTester = retailerUserTesterFactory.create()
        savedForLaterCartBrand = testSetupHelper.createBrand()
        val savedForLaterProduct = productBuilderProvider.get().build(savedForLaterCartBrand)
        activeCartBrand = testSetupHelper.createBrand()
        val activeCartProduct = productBuilderProvider.get().build(activeCartBrand)
        otherActiveCartBrand = testSetupHelper.createBrand()
        val otherActiveCartProduct = productBuilderProvider.get().build(otherActiveCartBrand)
        cartsPersistenceTestHelper.createBrandCartWithCartItem(
            savedForLater = true,
            cartToken = retailerUserTester.cartToken,
            brand = savedForLaterCartBrand,
            product = savedForLaterProduct,
        )
        clock.advance(1, TimeUnit.SECONDS) // Advance time to ensure different timestamps for active and saved for later carts
        cartsPersistenceTestHelper.createBrandCartWithCartItem(
            savedForLater = false,
            cartToken = retailerUserTester.cartToken,
            brand = activeCartBrand,
            product = activeCartProduct,
        )
        clock.advance(1, TimeUnit.SECONDS)
        cartsPersistenceTestHelper.createBrandCartWithCartItem(
            savedForLater = false,
            cartToken = retailerUserTester.cartToken,
            brand = otherActiveCartBrand,
            product = otherActiveCartProduct,
        )
    }

    @Test
    fun `correctly returns brand carts when maxResults is not null and saved for later is false`() {
        val getCartRequest = GetCartRequest(
            cartToken = retailerUserTester.cartToken.id,
            maxResults = 1,
            savedForLater = false,
        )

        val validatedGetCartRequest = retailerUserTester.inSession {
            getCartRequestValidator.validateGetCartRequest(getCartRequest)
        }
        with(
            producer.produces(
                validatedGetCartRequest = validatedGetCartRequest,
                filterArguments = FilterArguments(),
            ),
        ) {
            assertThat(brandCarts).hasSize(1)
            assertThat(brandCarts.map { it.brandCart?.brandToken }).containsExactly(otherActiveCartBrand.token.id)
            assertThat(nextCursor).isNotNull()
        }
    }

    @Test
    fun `correctly returns brand carts when maxResults is not null and saved for later is true`() {
        val getCartRequest = GetCartRequest(
            cartToken = retailerUserTester.cartToken.id,
            maxResults = 1,
            savedForLater = true,
        )
        val validatedGetCartRequest = retailerUserTester.inSession {
            getCartRequestValidator.validateGetCartRequest(getCartRequest)
        }
        with(
            producer.produces(
                validatedGetCartRequest = validatedGetCartRequest,
                filterArguments = FilterArguments(),
            ),
        ) {
            assertThat(brandCarts).hasSize(1)
            assertThat(brandCarts.map { it.brandCart?.brandToken }).containsExactly(savedForLaterCartBrand.token.id)
            assertThat(nextCursor).isNull()
        }
    }

    @Test
    fun `correctly returns brand carts when maxResults is null and brand token is passed`() {
        val getCartRequest = GetCartRequest(
            cartToken = retailerUserTester.cartToken.id,
            maxResults = null,
            brandTokens = listOf(activeCartBrand.token.id),
        )
        val validatedGetCartRequest = retailerUserTester.inSession {
            getCartRequestValidator.validateGetCartRequest(getCartRequest)
        }
        with(
            producer.produces(
                validatedGetCartRequest = validatedGetCartRequest,
                filterArguments = FilterArguments(),
            ),
        ) {
            assertThat(brandCarts).hasSize(1)
            assertThat(brandCarts.map { it.brandCart?.brandToken }).containsExactly(activeCartBrand.token.id)
            assertThat(nextCursor).isNull()
        }
    }
}
