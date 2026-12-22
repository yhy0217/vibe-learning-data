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
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class CartStatsProducerTest {
    @MiskTestModule
    private val module = TestCartsAppModule()

    @Inject
    private lateinit var producer: CartStatsProducer

    @Inject
    private lateinit var getCartRequestValidator: ValidatedGetCartRequest.Validator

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
    private lateinit var fbfBenefitsBrand: BrandEvent
    private lateinit var fbfSavedForLaterBrand: BrandEvent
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

        fbfBenefitsBrand = testSetupHelper.createBrand(fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US)
        fbfSavedForLaterBrand = testSetupHelper.createBrand(fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US)

        val fbfActiveCartProduct = productBuilderProvider.get().build(fbfBenefitsBrand)
        val fbfSavedForLaterCartProduct = productBuilderProvider.get().build(fbfSavedForLaterBrand)

        cartsPersistenceTestHelper.createBrandCartWithCartItem(
            cartToken = retailerUserTester.cartToken,
            savedForLater = true,
            brand = savedForLaterCartBrand,
            product = savedForLaterProduct,
        )
        cartsPersistenceTestHelper.createBrandCartWithCartItem(
            cartToken = retailerUserTester.cartToken,
            savedForLater = false,
            brand = activeCartBrand,
            product = activeCartProduct,
        )
        cartsPersistenceTestHelper.createBrandCartWithCartItem(
            cartToken = retailerUserTester.cartToken,
            savedForLater = false,
            brand = otherActiveCartBrand,
            product = otherActiveCartProduct,
        )
        cartsPersistenceTestHelper.createBrandCartWithCartItem(
            cartToken = retailerUserTester.cartToken,
            savedForLater = false,
            brand = fbfBenefitsBrand,
            product = fbfActiveCartProduct,
        )
        cartsPersistenceTestHelper.createBrandCartWithCartItem(
            cartToken = retailerUserTester.cartToken,
            savedForLater = true,
            brand = fbfSavedForLaterBrand,
            product = fbfSavedForLaterCartProduct,
        )
    }

    @Test
    @RunJobs
    fun `returns null when maxResults is null`() {
        val getCartRequest = GetCartRequest(
            cartToken = retailerUserTester.cartToken.id,
            maxResults = null,
            savedForLater = false,
        )

        retailerUserTester.inSession {
            val validatedGetCartRequest = getCartRequestValidator.validateGetCartRequest(getCartRequest)
            assertThat(producer.produces(validatedGetCartRequest, FilterArguments())).isNull()
        }
    }

    @Test
    @RunJobs
    fun `returns CartStats when maxResults is not null`() {
        val getCartRequest = GetCartRequest(
            cartToken = retailerUserTester.cartToken.id,
            maxResults = 10,
            savedForLater = false,
        )

        val validatedGetCartRequest = retailerUserTester.inSession {
            getCartRequestValidator.validateGetCartRequest(getCartRequest)
        }
        with(producer.produces(validatedGetCartRequest, FilterArguments())!!) {
            assertThat(activeBrandCount).isEqualTo(3)
            assertThat(savedForLaterBrandCount).isEqualTo(2)
            assertThat(fulfilledByFaireBenefitsCount).isEqualTo(1)
        }
    }

    @Test
    @RunJobs
    fun `returns fbf benefits count correctly when query is not null`() {
        val getCartRequest = GetCartRequest(
            cartToken = retailerUserTester.cartToken.id,
            maxResults = 10,
            savedForLater = false,
        )
        val validatedGetCartRequest = retailerUserTester.inSession {
            getCartRequestValidator.validateGetCartRequest(getCartRequest)
        }
        with(producer.produces(validatedGetCartRequest, FilterArguments(query = fbfBenefitsBrand.name))!!) {
            assertThat(activeBrandCount).isEqualTo(1)
            assertThat(savedForLaterBrandCount).isEqualTo(0)
            assertThat(fulfilledByFaireBenefitsCount).isEqualTo(1)
        }
    }

    @Test
    @RunJobs
    fun `returns zero counts when cart is empty`() {
        val emptyRetailerUserTester = retailerUserTesterFactory.create()

        val getCartRequest = GetCartRequest(
            cartToken = emptyRetailerUserTester.cartToken.id,
            maxResults = 10,
            savedForLater = false,
        )

        emptyRetailerUserTester.inSession {
            val validatedGetCartRequest = getCartRequestValidator.validateGetCartRequest(getCartRequest)
            with(producer.produces(validatedGetCartRequest, FilterArguments())!!) {
                assertThat(activeBrandCount).isEqualTo(0)
                assertThat(savedForLaterBrandCount).isEqualTo(0)
                assertThat(fulfilledByFaireBenefitsCount).isEqualTo(0)
            }
        }
    }
}
