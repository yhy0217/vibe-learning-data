package com.faire.carts.actions

import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.api.isBadRequest
import com.faire.brands.BrandEvent
import com.faire.carts.MembershipTestUtils
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.singleAddedItemToken
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isEqualToUSD
import com.faire.core.money.moneyOf
import com.faire.proto.carts.BatchUpdateCartItemSelectedRequest
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.proto.data.ProductOption
import com.faire.retailers.insider.MembershipEligibility
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.FAIRE_SOURCE)
internal class IncludeOnlySelectedItemsTest {
    @MiskTestModule
    private val module = TestCartsAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var membershipTestUtils: MembershipTestUtils

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var cartToken: Token<TokenType.CART>
    private lateinit var brand: BrandEvent
    private lateinit var keptProduct: ProductEvent
    private lateinit var keptProductOption: ProductOptionEvent
    private lateinit var unselectedProduct: ProductEvent
    private lateinit var unselectedProductOption: ProductOptionEvent

    @BeforeEach
    fun setup() {
        retailerUser = retailerUserTesterFactory.create()
        membershipTestUtils.enrollInInsider(retailerUser.retailerToken, MembershipEligibility.NAM_V4_LOW)
        cartToken = retailerUser.cartToken

        brand = testSetupHelper.createBrand(
            name = "Brand",
            fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
        )
        keptProduct = testSetupHelper.publishProduct(brandToken = brand.token)
        keptProductOption = testSetupHelper.createProductOption(
            productToken = keptProduct.token,
            prices = listOf(
                ProductOption.Price(
                    geoConstraint = USA_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(10_00L, USD),
                    retailPrice = moneyOf(20_00L, USD),
                ),
            ),
        )
        unselectedProduct = testSetupHelper.publishProduct(brandToken = brand.token)
        unselectedProductOption = testSetupHelper.createProductOption(
            productToken = unselectedProduct.token,
            prices = listOf(
                ProductOption.Price(
                    geoConstraint = USA_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(30_00L, USD),
                    retailPrice = moneyOf(60_00L, USD),
                ),
            ),
        )

        retailerUser.addToCart(keptProduct, keptProductOption)
        val unselectedCartItemToken = retailerUser.addToCart(unselectedProduct, unselectedProductOption)
            .singleAddedItemToken()
        unselectCartItem(unselectedCartItemToken)
    }

    @Test
    fun `faire source cart keeps unselected items in the totals by default`() {
        with(retailerUser.getFaireSourceCart(cartToken)) {
            assertThat(faireSourceBrandCarts.single().cartItems.values.associate { it.productToken to it.selected })
                .containsExactlyInAnyOrderEntriesOf(
                    mapOf(keptProduct.token.id to true, unselectedProduct.token.id to false),
                )
            assertThat(total).isEqualToUSD(40_00L)
            assertThat(itemCount).isEqualTo(2)
            assertThat(amountBelowMinimum).isEqualToUSD(minimumOrderAmount!!.amountCents!! - 40_00L)
        }
    }

    @Test
    fun `faire source cart excludes unselected items from the totals but still returns them`() {
        with(retailerUser.getFaireSourceCart(cartToken, includeOnlySelectedItemsInTotals = true)) {
            assertThat(faireSourceBrandCarts.single().cartItems.values.map { it.productToken })
                .containsExactlyInAnyOrder(keptProduct.token.id, unselectedProduct.token.id)
            assertThat(faireSourceBrandCarts.single().shipmentGroups.flatMap { it.cartItemTokens })
                .containsExactlyInAnyOrderElementsOf(faireSourceBrandCarts.single().cartItems.keys)
            assertThat(total).isEqualToUSD(10_00L)
            assertThat(faireSourceBrandCarts.single().total).isEqualToUSD(10_00L)
            assertThat(itemCount).isEqualTo(1)
            assertThat(amountBelowMinimum).isEqualToUSD(minimumOrderAmount!!.amountCents!! - 10_00L)
        }
    }

    @Test
    fun `faire source cart drops unselected items from the item lists and the totals`() {
        with(
            retailerUser.getFaireSourceCart(
                cartToken,
                includeOnlySelectedItemsInTotals = true,
                includeOnlySelectedItems = true,
            ),
        ) {
            assertThat(faireSourceBrandCarts.single().cartItems.values.map { it.productToken })
                .containsExactly(keptProduct.token.id)
            assertThat(faireSourceBrandCarts.single().shipmentGroups.flatMap { it.cartItemTokens })
                .containsExactlyElementsOf(faireSourceBrandCarts.single().cartItems.keys)
            assertThat(total).isEqualToUSD(10_00L)
            assertThat(itemCount).isEqualTo(1)
            assertThat(amountBelowMinimum).isEqualToUSD(minimumOrderAmount!!.amountCents!! - 10_00L)
        }
    }

    @Test
    fun `excluding unselected items from the lists but not the totals is rejected`() {
        assertThatThrownBy {
            retailerUser.getFaireSourceCart(
                cartToken,
                includeOnlySelectedItemsInTotals = false,
                includeOnlySelectedItems = true,
            )
        }.isBadRequest()

        assertThatThrownBy {
            retailerUser.getCart(cartToken, includeOnlySelectedItems = true)
        }.isBadRequest()
    }

    @Test
    fun `get cart keeps unselected items in the totals by default`() {
        with(retailerUser.getCart(cartToken, brandTokens = listOf(brand.token)).brandCarts.single()) {
            assertThat(cartItems.values.map { it.productToken })
                .containsExactlyInAnyOrder(keptProduct.token.id, unselectedProduct.token.id)
            assertThat(total).isEqualToUSD(40_00L)
        }
    }

    @Test
    fun `get cart excludes unselected items from the totals but still returns them`() {
        with(
            retailerUser.getCart(
                cartToken,
                brandTokens = listOf(brand.token),
                includeOnlySelectedItemsInTotals = true,
            ).brandCarts.single(),
        ) {
            assertThat(cartItems.values.map { it.productToken })
                .containsExactlyInAnyOrder(keptProduct.token.id, unselectedProduct.token.id)
            assertThat(shipmentGroups.flatMap { it.cartItemTokens }).containsExactlyInAnyOrderElementsOf(cartItems.keys)
            assertThat(total).isEqualToUSD(10_00L)
        }
    }

    @Test
    fun `get cart drops unselected items from the item lists and the totals`() {
        with(
            retailerUser.getCart(
                cartToken,
                brandTokens = listOf(brand.token),
                includeOnlySelectedItemsInTotals = true,
                includeOnlySelectedItems = true,
            ).brandCarts.single(),
        ) {
            assertThat(cartItems.values.map { it.productToken }).containsExactly(keptProduct.token.id)
            assertThat(shipmentGroups.flatMap { it.cartItemTokens }).containsExactlyElementsOf(cartItems.keys)
            assertThat(total).isEqualToUSD(10_00L)
        }
    }

    @Test
    fun `brand carts listing counts unselected items`() {
        with(retailerUser.getBrandCarts().brandCarts.single { it.brandToken == brand.token.id }) {
            assertThat(cartItemCount).isEqualTo(2)
            assertThat(total).isEqualToUSD(40_00L)
        }
    }

    @Test
    fun `faire source cart preview counts unselected items`() {
        with(retailerUser.getFaireSourceCartPreview().preview!!) {
            assertThat(itemCount).isEqualTo(2)
            assertThat(totalAfterDiscount).isEqualToUSD(40_00L)
        }
    }

    @Test
    fun `totals cover every faire source brand and drop each brand's unselected items`() {
        val secondBrand = testSetupHelper.createBrand(
            name = "SecondBrand",
            fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
        )
        val secondBrandKeptProduct = testSetupHelper.publishProduct(brandToken = secondBrand.token)
        val secondBrandKeptOption = testSetupHelper.createProductOption(
            productToken = secondBrandKeptProduct.token,
            prices = listOf(
                ProductOption.Price(
                    geoConstraint = USA_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(50_00L, USD),
                    retailPrice = moneyOf(100_00L, USD),
                ),
            ),
        )
        val secondBrandUnselectedProduct = testSetupHelper.publishProduct(brandToken = secondBrand.token)
        val secondBrandUnselectedOption = testSetupHelper.createProductOption(
            productToken = secondBrandUnselectedProduct.token,
            prices = listOf(
                ProductOption.Price(
                    geoConstraint = USA_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(70_00L, USD),
                    retailPrice = moneyOf(140_00L, USD),
                ),
            ),
        )
        retailerUser.addToCart(secondBrandKeptProduct, secondBrandKeptOption)
        val secondBrandUnselectedCartItemToken = retailerUser.addToCart(secondBrandUnselectedProduct, secondBrandUnselectedOption)
            .singleAddedItemToken()
        unselectCartItem(secondBrandUnselectedCartItemToken)

        with(retailerUser.getFaireSourceCart(cartToken)) {
            assertThat(faireSourceBrandCarts).hasSize(2)
            assertThat(total).isEqualToUSD(160_00L)
            assertThat(itemCount).isEqualTo(4)
        }

        with(retailerUser.getFaireSourceCart(cartToken, includeOnlySelectedItemsInTotals = true)) {
            assertThat(total).isEqualToUSD(60_00L)
            assertThat(faireSourceBrandCarts.single { it.brandToken == brand.token.id }.total).isEqualToUSD(10_00L)
            assertThat(faireSourceBrandCarts.single { it.brandToken == secondBrand.token.id }.total)
                .isEqualToUSD(50_00L)
            assertThat(itemCount).isEqualTo(2)
        }

        with(
            retailerUser.getFaireSourceCart(
                cartToken,
                includeOnlySelectedItemsInTotals = true,
                includeOnlySelectedItems = true,
            ),
        ) {
            assertThat(total).isEqualToUSD(60_00L)
            assertThat(faireSourceBrandCarts.flatMap { it.cartItems.values }.map { it.productToken })
                .containsExactlyInAnyOrder(keptProduct.token.id, secondBrandKeptProduct.token.id)
            assertThat(itemCount).isEqualTo(2)
        }
    }

    @Test
    fun `a brand cart keeps its place when every one of its items is unselected`() {
        val emptiedBrand = testSetupHelper.createBrand(
            name = "EmptiedBrand",
            fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
        )
        val emptiedBrandProduct = testSetupHelper.publishProduct(brandToken = emptiedBrand.token)
        val emptiedBrandOption = testSetupHelper.createProductOption(
            productToken = emptiedBrandProduct.token,
            prices = listOf(
                ProductOption.Price(
                    geoConstraint = USA_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(50_00L, USD),
                    retailPrice = moneyOf(100_00L, USD),
                ),
            ),
        )
        val emptiedBrandCartItemToken = retailerUser.addToCart(emptiedBrandProduct, emptiedBrandOption)
            .singleAddedItemToken()
        unselectCartItem(emptiedBrandCartItemToken)

        with(retailerUser.getFaireSourceCart(cartToken, includeOnlySelectedItemsInTotals = true)) {
            val emptiedBrandCart = faireSourceBrandCarts.single { it.brandToken == emptiedBrand.token.id }
            assertThat(emptiedBrandCart.total).isEqualToUSD(0L)
            assertThat(emptiedBrandCart.cartItems.values.map { it.productToken })
                .containsExactly(emptiedBrandProduct.token.id)
            assertThat(emptiedBrandCart.shipmentGroups.flatMap { it.cartItemTokens })
                .containsExactlyElementsOf(emptiedBrandCart.cartItems.keys)
            assertThat(total).isEqualToUSD(10_00L)
            assertThat(itemCount).isEqualTo(1)
        }

        with(
            retailerUser.getFaireSourceCart(
                cartToken,
                includeOnlySelectedItemsInTotals = true,
                includeOnlySelectedItems = true,
            ),
        ) {
            val emptiedBrandCart = faireSourceBrandCarts.single { it.brandToken == emptiedBrand.token.id }
            assertThat(emptiedBrandCart.cartItems).isEmpty()
            assertThat(emptiedBrandCart.shipmentGroups).isEmpty()
            assertThat(emptiedBrandCart.total).isEqualToUSD(0L)
            assertThat(total).isEqualToUSD(10_00L)
            assertThat(itemCount).isEqualTo(1)
        }
    }

    private fun unselectCartItem(cartItemToken: Token<TokenType.CART_ITEM>) {
        retailerUser.batchUpdateCartItemsSelected(
            BatchUpdateCartItemSelectedRequest(
                selectedByCartItemToken = mapOf(cartItemToken.id to false),
            ),
        )
    }
}
