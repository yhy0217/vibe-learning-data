package com.faire.carts.restrictions

import com.faire.carts.CartRetailerFixture
import com.faire.carts.UpdateRequestCartItem
import com.faire.carts.exceptions.CartServiceException
import com.faire.carts.v2.CartProductOptionForCartUpdate
import com.faire.carts.v2.CartRetailer
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ProductOption.OrderabilityType
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class PreorderRestrictionCheckerTest {

    private val dataLoader = mockk<PreorderRestrictionChecker.DataLoader>()
    private val checker = PreorderRestrictionChecker(dataLoader)

    private val brandToken = Token.generate<BRAND>()
    private val productOptionToken = Token.generate<PRODUCT_OPTION>()

    @Test
    fun `preorderable item is blocked when session cannot view preorders`() {
        every { dataLoader.loadCanViewPreorders(any(), any()) } returns mapOf(brandToken to false)
        every { dataLoader.loadBrandNames(listOf(brandToken)) } returns mapOf(brandToken to "Acme Brand")
        assertThatThrownBy {
            checker.verifyRestrictions(
                createRetailer(),
                listOf(createCartItem()),
                createProductOptionMap(orderabilityType = OrderabilityType.PREORDER),
            )
        }
            .isInstanceOf(CartServiceException::class.java)
            .satisfies({ exception ->
                val cartException = exception as CartServiceException
                assertThat(cartException.type)
                    .isEqualTo(CartServiceException.Type.PREORDERABLE_PRODUCT_CANNOT_BE_ADDED)
                assertThat(cartException.localizedMessage?.localizationKey)
                    .isEqualTo("cart.errors.preorderable_product_cannot_be_added")
                assertThat(cartException.localizedMessage?.formatArgs).containsExactly("Acme Brand")
                assertThat(cartException.debugMessage)
                    .isEqualTo("Preorderable product from $brandToken cannot be added to cart")
            })
    }

    @Test
    fun `brand absent from the data loader map is treated as not viewable`() {
        every { dataLoader.loadCanViewPreorders(any(), any()) } returns mapOf()
        every { dataLoader.loadBrandNames(listOf(brandToken)) } returns mapOf()
        assertThatThrownBy {
            checker.verifyRestrictions(
                createRetailer(),
                listOf(createCartItem()),
                createProductOptionMap(orderabilityType = OrderabilityType.PREORDER),
            )
        }
            .isInstanceOf(CartServiceException::class.java)
            .satisfies({ exception ->
                val cartException = exception as CartServiceException
                assertThat(cartException.type)
                    .isEqualTo(CartServiceException.Type.PREORDERABLE_PRODUCT_CANNOT_BE_ADDED)
                assertThat(cartException.localizedMessage?.localizationKey)
                    .isEqualTo("cart.errors.preorderable_product_cannot_be_added")
                assertThat(cartException.localizedMessage?.formatArgs).containsExactly(brandToken.id)
            })
    }

    @Test
    fun `brand name lookup failure still throws the preorder restriction`() {
        every { dataLoader.loadCanViewPreorders(any(), any()) } returns mapOf(brandToken to false)
        every { dataLoader.loadBrandNames(listOf(brandToken)) } throws RuntimeException("cache unavailable")
        assertThatThrownBy {
            checker.verifyRestrictions(
                createRetailer(),
                listOf(createCartItem()),
                createProductOptionMap(orderabilityType = OrderabilityType.PREORDER),
            )
        }
            .isInstanceOf(CartServiceException::class.java)
            .satisfies({ exception ->
                val cartException = exception as CartServiceException
                assertThat(cartException.type)
                    .isEqualTo(CartServiceException.Type.PREORDERABLE_PRODUCT_CANNOT_BE_ADDED)
                assertThat(cartException.localizedMessage?.formatArgs).containsExactly(brandToken.id)
            })
    }

    @Test
    fun `preorderable item is allowed when session can view preorders`() {
        every { dataLoader.loadCanViewPreorders(any(), any()) } returns mapOf(brandToken to true)
        assertThatCode {
            checker.verifyRestrictions(
                createRetailer(),
                listOf(createCartItem()),
                createProductOptionMap(orderabilityType = OrderabilityType.PREORDER),
            )
        }.doesNotThrowAnyException()
    }

    @Test
    fun `non-preorderable item is allowed even when session cannot view preorders`() {
        every { dataLoader.loadCanViewPreorders(any(), any()) } returns mapOf(brandToken to false)
        assertThatCode {
            checker.verifyRestrictions(
                createRetailer(),
                listOf(createCartItem()),
                createProductOptionMap(orderabilityType = OrderabilityType.IMMEDIATE),
            )
        }.doesNotThrowAnyException()
    }

    @Test
    fun `null orderability type is allowed even when session cannot view preorders`() {
        every { dataLoader.loadCanViewPreorders(any(), any()) } returns mapOf(brandToken to false)
        assertThatCode {
            checker.verifyRestrictions(
                createRetailer(),
                listOf(createCartItem()),
                createProductOptionMap(orderabilityType = null),
            )
        }.doesNotThrowAnyException()
    }

    @Test
    fun `zero quantity preorderable item is not checked`() {
        every { dataLoader.loadCanViewPreorders(any(), any()) } returns mapOf(brandToken to false)
        assertThatCode {
            checker.verifyRestrictions(
                createRetailer(),
                listOf(createCartItem(quantity = 0)),
                createProductOptionMap(orderabilityType = OrderabilityType.PREORDER),
            )
        }.doesNotThrowAnyException()
    }

    @Test
    fun `empty cart items does not throw`() {
        every { dataLoader.loadCanViewPreorders(any(), any()) } returns mapOf()
        assertThatCode {
            checker.verifyRestrictions(createRetailer(), listOf(), mapOf())
        }.doesNotThrowAnyException()
    }

    @Test
    fun `non-viewable preorderable brand throws when multiple brands present`() {
        val viewableBrand = Token.generate<BRAND>()
        val viewableOption = Token.generate<PRODUCT_OPTION>()
        every { dataLoader.loadCanViewPreorders(any(), any()) } returns
            mapOf(viewableBrand to true, brandToken to false)
        every { dataLoader.loadBrandNames(listOf(brandToken)) } returns mapOf(brandToken to "Blocked Brand")

        val productOptions = createProductOptionMap(orderabilityType = OrderabilityType.PREORDER) +
            mapOf(
                viewableOption to createProductOption(
                    productOptionToken = viewableOption,
                    brandToken = viewableBrand,
                    orderabilityType = OrderabilityType.PREORDER,
                ),
            )

        assertThatThrownBy {
            checker.verifyRestrictions(
                createRetailer(),
                listOf(
                    createCartItem(productOptionToken = viewableOption),
                    createCartItem(),
                ),
                productOptions,
            )
        }
            .isInstanceOf(CartServiceException::class.java)
            .satisfies({ exception ->
                val cartException = exception as CartServiceException
                assertThat(cartException.type)
                    .isEqualTo(CartServiceException.Type.PREORDERABLE_PRODUCT_CANNOT_BE_ADDED)
                assertThat(cartException.localizedMessage?.localizationKey)
                    .isEqualTo("cart.errors.preorderable_product_cannot_be_added")
                assertThat(cartException.localizedMessage?.formatArgs).containsExactly("Blocked Brand")
            })
    }

    private fun createRetailer(): CartRetailer {
        return CartRetailerFixture.create(token = Token.generate(), name = "Test Retailer")
    }

    private fun createCartItem(
        quantity: Long = 1,
        productOptionToken: Token<PRODUCT_OPTION> = this.productOptionToken,
    ): UpdateRequestCartItem {
        return UpdateRequestCartItem(
            productOptionToken = productOptionToken,
            quantity = quantity,
        )
    }

    private fun createProductOptionMap(
        orderabilityType: OrderabilityType?,
    ): Map<Token<PRODUCT_OPTION>, CartProductOptionForCartUpdate> {
        return mapOf(
            productOptionToken to createProductOption(
                productOptionToken = productOptionToken,
                brandToken = brandToken,
                orderabilityType = orderabilityType,
            ),
        )
    }

    private fun createProductOption(
        productOptionToken: Token<PRODUCT_OPTION>,
        brandToken: Token<BRAND>,
        orderabilityType: OrderabilityType?,
    ): CartProductOptionForCartUpdate {
        return CartProductOptionForCartUpdate(
            token = productOptionToken,
            name = "Test Option",
            productToken = Token.generate<PRODUCT>(),
            brandToken = brandToken,
            styleName = null,
            englishStyleName = null,
            orderabilityType = orderabilityType,
            isPreorder = orderabilityType == OrderabilityType.PREORDER,
            expectedShipWindow = null,
            isDeleted = false,
            lifecycleState = null,
            hasTesters = false,
            isForSale = true,
            tariffCode = null,
            predictedTariffCode = null,
            prices = listOf(),
        )
    }
}
