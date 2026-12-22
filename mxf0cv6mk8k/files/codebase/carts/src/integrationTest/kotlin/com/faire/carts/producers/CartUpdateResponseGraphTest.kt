package com.faire.carts.producers

import com.faire.carts.CoreCartSetting.ENABLE_ON_SALE_CART_PRIORITIZATION_261202
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.getAllCartItems
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.ProductBuilder
import com.faire.carts.v2.CartRetailerLoader
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.proto.carts.BrandCartPromoStatusEnum.PromoStatus
import com.faire.settings.FakeSettingAssignmentRecorder
import com.faire.settings.SettingsMutator
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class CartUpdateResponseGraphTest {
    @MiskTestModule
    private val module = TestCartsAppModule()

    @Inject
    private lateinit var responseGraph: CartUpdateResponseGraph

    @Inject
    private lateinit var cartFetcherProducerGraph: CartFetcherProducerGraph

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var cartRetailerLoader: CartRetailerLoader

    @Inject
    private lateinit var getCartRequestValidator: ValidatedGetCartRequest.Validator

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var settingAssignmentRecorder: FakeSettingAssignmentRecorder

    @Test
    fun `builds the same cart information as the fetch graph for the brands of an update`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()
        val otherBrand = testSetupHelper.createBrand()
        retailerUser.addToCart(productBuilderProvider.get().build(otherBrand))
        val updateResponse = retailerUser.addToCart(
            productBuilderProvider.get().build(brand),
            productBuilderProvider.get().build(brand),
        )
        val cartRetailer = cartRetailerLoader.loadCartRetailer(retailerUser.retailerToken)
        val request = getCartRequestValidator.validateFetchAfterCartUpdateRequest(
            cartToken = retailerUser.cartToken,
            retailerToken = retailerUser.retailerToken,
            brandTokens = setOf(brand.token),
            amountAddedByCartItem = updateResponse.getAllCartItems().associate { it.token!!.toToken<CART_ITEM>() to it.price!! },
            editedShipmentKeysByBrand = mapOf(),
        )

        val expected = retailerUser.inSession {
            cartFetcherProducerGraph.produces(
                cartRetailer = cartRetailer,
                validatedGetCartRequest = request,
                includeEmptyBrandCarts = true,
            )
        }
        val actual = retailerUser.inSession {
            responseGraph.produces(
                cartRetailer = cartRetailer,
                validatedGetCartRequest = request,
                includeEmptyBrandCarts = true,
            )
        }

        assertThat(actual.brandCartsV2.map { it.brandToken }).containsExactly(brand.token.id)
        assertThat(actual).isEqualTo(expected)
    }

    @Test
    fun `populates BrandCartV2 promoStatus on detail, side cart, and update responses without recording XP assignment`() {
        settingsMutator.writeConfiguration(ENABLE_ON_SALE_CART_PRIORITIZATION_261202) {
            abTest(controlValue = false, treatmentValue = true) {
                traffic = ONE_HUNDRED_PERCENT
                treatmentRatio = ONE_HUNDRED_PERCENT
            }
        }
        settingAssignmentRecorder.reset()

        val now = clock.currentDateTime()
        val retailerUser = retailerUserTesterFactory.create()

        val endingSoonBrand = testSetupHelper.createBrand()
        testSetupHelper.createBrandPromoCollection(
            brandToken = endingSoonBrand.token,
            startAt = now.minusDays(14),
            endAt = now.plusDays(2),
            childPromos = listOf(testSetupHelper.createBrandPromo(discountBps = 10_00L)),
        )

        val newBrand = testSetupHelper.createBrand()
        testSetupHelper.createBrandPromoCollection(
            brandToken = newBrand.token,
            startAt = now.minusDays(2),
            endAt = now.plusDays(14),
            childPromos = listOf(testSetupHelper.createBrandPromo(discountBps = 10_00L)),
        )

        val regularBrand = testSetupHelper.createBrand()
        testSetupHelper.createBrandPromoCollection(
            brandToken = regularBrand.token,
            startAt = now.minusDays(14),
            endAt = now.plusDays(14),
            childPromos = listOf(testSetupHelper.createBrandPromo(discountBps = 10_00L)),
        )

        val noneBrand = testSetupHelper.createBrand()

        retailerUser.addToCart(productBuilderProvider.get().build(endingSoonBrand))
        retailerUser.addToCart(productBuilderProvider.get().build(newBrand))
        retailerUser.addToCart(productBuilderProvider.get().build(regularBrand))
        val updateResponse = retailerUser.addToCart(productBuilderProvider.get().build(noneBrand))

        val expectedStatusesByBrand = mapOf(
            endingSoonBrand.token.id to PromoStatus.ENDING_SOON,
            newBrand.token.id to PromoStatus.NEW,
            regularBrand.token.id to PromoStatus.REGULAR,
            noneBrand.token.id to PromoStatus.NONE,
        )

        val detailCart = retailerUser.getCart(isSideCart = false)
        assertThat(detailCart.brandCarts.associate { it.brandToken!! to it.promoStatus })
            .containsExactlyInAnyOrderEntriesOf(expectedStatusesByBrand)

        val sideCart = retailerUser.getCart(isSideCart = true)
        assertThat(sideCart.brandCarts.associate { it.brandToken!! to it.promoStatus })
            .containsExactlyInAnyOrderEntriesOf(expectedStatusesByBrand)

        settingAssignmentRecorder.assertNotBucketed(
            setting = ENABLE_ON_SALE_CART_PRIORITIZATION_261202,
            experimentIdentifier = retailerUser.retailerToken.id,
        )

        val cartRetailer = cartRetailerLoader.loadCartRetailer(retailerUser.retailerToken)
        val updateRequest = getCartRequestValidator.validateFetchAfterCartUpdateRequest(
            cartToken = retailerUser.cartToken,
            retailerToken = retailerUser.retailerToken,
            brandTokens = setOf(endingSoonBrand.token, newBrand.token, regularBrand.token, noneBrand.token),
            amountAddedByCartItem = updateResponse.getAllCartItems()
                .associate { it.token!!.toToken<CART_ITEM>() to it.price!! },
            editedShipmentKeysByBrand = mapOf(),
        )
        val updateCartInfo = retailerUser.inSession {
            responseGraph.produces(
                cartRetailer = cartRetailer,
                validatedGetCartRequest = updateRequest,
                includeEmptyBrandCarts = true,
            )
        }
        assertThat(updateCartInfo.brandCartsV2.associate { it.brandToken!! to it.promoStatus })
            .containsExactlyInAnyOrderEntriesOf(expectedStatusesByBrand)
    }
}
