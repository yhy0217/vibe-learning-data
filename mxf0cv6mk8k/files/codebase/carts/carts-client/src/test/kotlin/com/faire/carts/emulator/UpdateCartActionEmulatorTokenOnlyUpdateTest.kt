package com.faire.carts.emulator

import com.faire.carts.pricing.CartItemPriceProvider
import com.faire.carts.pricing.CartProductCustomizationPriceProvider
import com.faire.carts.pricing.CartProductTesterPriceProvider
import com.faire.carts.proto.UpdateBrandInvoiceOrPurchaseOrderCartRequest
import com.faire.carts.proto.UpdateCartShadowRequest
import com.faire.carts.proto.UpdateRequestCartItem
import com.faire.common.RetailerToken
import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.localization.StringTranslator
import com.faire.money.MoneyChanger
import com.faire.proto.carts.UpdateCartRequestV2
import com.faire.proto.data.ItemCustomization
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.retailers.insider.CoreInsiderBenefitService
import com.squareup.wire.GrpcException
import com.squareup.wire.GrpcStatus
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class UpdateCartActionEmulatorTokenOnlyUpdateTest {
    private val updateCartActionEmulator = UpdateCartActionEmulator(
        cartProductDb = mockk(relaxed = true),
        cartProductOptionDb = mockk(relaxed = true),
        cartProductCollectionDb = mockk(relaxed = true),
        cartRetailerLoader = mockk(relaxed = true),
        cartItemPriceProvider = mockk<CartItemPriceProvider>(relaxed = true),
        cartProductCustomizationPriceProvider = mockk<CartProductCustomizationPriceProvider>(relaxed = true),
        productTesterPriceProvider = mockk<CartProductTesterPriceProvider>(relaxed = true),
        retailerTokenProvider = mockk {
            every { getOrThrow() } returns RetailerToken(Token.generate())
        },
        stringTranslator = mockk<StringTranslator>(relaxed = true),
        moneyChanger = mockk<MoneyChanger>(relaxed = true),
        clock = mockk<Clock> {
            every { currentDateTime() } returns DateTime.parse("2026-09-08T00:00:00.000Z")
        },
        eventBus = mockk(relaxed = true),
        sessionDataProvider = mockk(relaxed = true),
        insiderBenefitService = mockk<CoreInsiderBenefitService>(relaxed = true),
        brandCartCollaboratorDb = mockk(relaxed = true),
        cartBrandDb = mockk(relaxed = true),
        faireFulfillmentEligibilityChecker = mockk<FaireFulfillmentEligibilityChecker>(relaxed = true),
    )

    @Test
    fun `token-only update with customizations is rejected`() {
        val cartToken = Token.generate<CART>()
        val cart = TestCart(
            token = cartToken,
            createdAt = DateTime.parse("2026-09-08T00:00:00.000Z"),
        )

        assertThatThrownBy {
            updateCartActionEmulator.update(
                cart = cart,
                request = UpdateBrandInvoiceOrPurchaseOrderCartRequest(
                    token = cartToken.id,
                    items = listOf(
                        UpdateRequestCartItem(
                            token = Token.generate<CART_ITEM>().id,
                            quantity = 1,
                            customizations = listOf(
                                ItemCustomization(
                                    type = CustomizationType.TEXT,
                                    value_ = "Monogram",
                                ),
                            ),
                        ),
                    ),
                ),
            )
        }.isInstanceOf(GrpcException::class.java)
            .satisfies { exception ->
                val grpcException = exception as GrpcException
                assertThat(grpcException.grpcStatus).isEqualTo(GrpcStatus.INVALID_ARGUMENT)
                assertThat(grpcException.message).contains("Token-only cart item updates cannot include customizations")
            }
    }

    @Test
    fun `a shadow request rejects a token-only update that includes customizations`() {
        val cartToken = Token.generate<CART>()
        val cart = TestCart(
            token = cartToken,
            createdAt = DateTime.parse("2026-09-08T00:00:00.000Z"),
        )

        assertThatThrownBy {
            updateCartActionEmulator.update(
                cart = cart,
                request = shadowRequest(
                    cartToken = cartToken,
                    cartItem = UpdateCartRequestV2.CartItemForUpdate(
                        token = Token.generate<CART_ITEM>().id,
                        quantity = 5,
                        customizations = listOf(
                            ItemCustomization(
                                type = CustomizationType.TEXT,
                                value_ = "Ignored monogram",
                            ),
                        ),
                    ),
                ),
            )
        }.isInstanceOf(GrpcException::class.java)
            .satisfies { exception ->
                val grpcException = exception as GrpcException
                assertThat(grpcException.grpcStatus).isEqualTo(GrpcStatus.INVALID_ARGUMENT)
                assertThat(grpcException.message).contains("Token-only cart item updates cannot include customizations")
            }

        assertThat(cart.brandCarts.flatMap { it.cartItems }).isEmpty()
    }

    /**
     * Proves the shadow overload now runs stored-line resolution: a line naming a cart item without its identity is
     * resolved against the cart and reported missing, rather than failing on the product option token it never sent.
     */
    @Test
    fun `a shadow request naming a cart item outside the cart is not found`() {
        val cartToken = Token.generate<CART>()
        val cart = TestCart(
            token = cartToken,
            createdAt = DateTime.parse("2026-09-08T00:00:00.000Z"),
        )
        val missingCartItemToken = Token.generate<CART_ITEM>()

        assertThatThrownBy {
            updateCartActionEmulator.update(
                cart = cart,
                request = shadowRequest(
                    cartToken = cartToken,
                    cartItem = UpdateCartRequestV2.CartItemForUpdate(
                        token = missingCartItemToken.id,
                        quantity = 1,
                    ),
                ),
            )
        }.isInstanceOf(GrpcException::class.java)
            .satisfies { exception ->
                val grpcException = exception as GrpcException
                assertThat(grpcException.grpcStatus).isEqualTo(GrpcStatus.NOT_FOUND)
                assertThat(grpcException.grpcMessage).isEqualTo(missingCartItemToken.id)
            }
    }

    private fun shadowRequest(
        cartToken: Token<CART>,
        cartItem: UpdateCartRequestV2.CartItemForUpdate,
    ): UpdateCartShadowRequest {
        return UpdateCartShadowRequest(
            cartToken = cartToken.id,
            request = UpdateCartRequestV2(items = listOf(cartItem)),
        )
    }

    @Test
    fun `an identity-omitted update naming a cart item outside the cart is not found`() {
        val cartToken = Token.generate<CART>()
        val cart = TestCart(
            token = cartToken,
            createdAt = DateTime.parse("2026-09-08T00:00:00.000Z"),
        )
        val missingCartItemToken = Token.generate<CART_ITEM>()

        assertThatThrownBy {
            updateCartActionEmulator.update(
                cart = cart,
                request = UpdateBrandInvoiceOrPurchaseOrderCartRequest(
                    token = cartToken.id,
                    items = listOf(
                        UpdateRequestCartItem(
                            token = missingCartItemToken.id,
                            quantity = 1,
                        ),
                    ),
                ),
            )
        }.isInstanceOf(GrpcException::class.java)
            .satisfies { exception ->
                val grpcException = exception as GrpcException
                assertThat(grpcException.grpcStatus).isEqualTo(GrpcStatus.NOT_FOUND)
                assertThat(grpcException.grpcMessage).isEqualTo(missingCartItemToken.id)
            }
    }
}
