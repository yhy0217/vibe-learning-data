package com.faire.carts.actions

import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.api.BadRequestException
import com.faire.api.isInstanceOf
import com.faire.brands.BrandEvent
import com.faire.carts.CartBrandUpdatesEvent
import com.faire.carts.PrePackTestUtils
import com.faire.carts.SimpleAddItem
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.getSingleCartItem
import com.faire.carts.persistence.DbCartItemTable
import com.faire.carts.proto.AddItemsToCartRequest
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.singleAddedItemToken
import com.faire.carts.test.ProductBuilder
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.toToken
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.session.TestSessionDataProvider
import com.faire.core.time.TestClock
import com.faire.misk.testers.BaseServiceTester
import com.faire.misk.testers.InterceptorChainEmulator
import com.faire.misk.testers.WebActionResponseMarshaller
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.carts.UpdateCartRequestV2
import com.faire.proto.carts.UpdateCartRequestV2.CartItemForUpdate
import com.faire.proto.data.ItemCustomization
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationType.SIZE
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.scope.ActionScope
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit.USD
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class AddItemsToCartActionTest {
    @MiskTestModule
    private val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var prePackTestUtils: PrePackTestUtils

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var shopIntegrationServiceTester: ShopIntegrationServiceTester

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var eventBus: TestEventBus

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var brand1: BrandEvent
    private lateinit var product1: ProductEvent
    private lateinit var productOption1: ProductOptionEvent
    private lateinit var brand2: BrandEvent
    private lateinit var product2: ProductEvent
    private lateinit var productOption2: ProductOptionEvent

    @BeforeEach
    fun setup() {
        retailerUser = retailerUserTesterFactory.create()
        brand1 = testSetupHelper.createBrand()
        product1 = testSetupHelper.publishProduct(brandToken = brand1.token)
        productOption1 = testSetupHelper.createProductOption(productToken = product1.token)

        brand2 = testSetupHelper.createBrand()
        product2 = testSetupHelper.publishProduct(brandToken = brand2.token)
        productOption2 = testSetupHelper.createProductOption(productToken = product2.token)
    }

    @Test
    fun `increments quantities for existing items`() {
        retailerUser.addToCart(product1, productOption1)

        shopIntegrationServiceTester.addItemsToCart(
            cartToken = retailerUser.cartToken,
            items = listOf(
                SimpleAddItem(productOption1.token, 5),
                SimpleAddItem(productOption2.token, 3),
            ),
        )

        with(retailerUser.getCart()) {
            val brand1CartItem = brandCarts.single { it.brandToken == brand1.token.id }.cartItems.values.single()
            assertThat(brand1CartItem.quantity).isEqualTo(1 + 5)
            assertThat(brand1CartItem.productOptionToken).isEqualTo(productOption1.token.id)

            val brand2CartItem = brandCarts.single { it.brandToken == brand2.token.id }.cartItems.values.single()
            assertThat(brand2CartItem.quantity).isEqualTo(3)
            assertThat(brand2CartItem.productOptionToken).isEqualTo(productOption2.token.id)
        }

        with(eventBus.takeEvents<CartBrandUpdatesEvent>().last()) {
            assertThat(cartToken).isEqualTo(retailerUser.cartToken)
            assertThat(retailerToken).isEqualTo(retailerUser.retailerToken)
            assertThat(brandUpdates).hasSize(1)
            assertThat(brandUpdates[brand2.token]).isEqualTo(CartBrandUpdatesEvent.UpdateType.ADD)
        }
    }

    @Test
    fun `rejects increments to prepacks`() {
        val productOptionsPair = prePackTestUtils.makeProductWithVariations(
            brandToken = brand1.token,
            variations = listOf(
                ProductVariation("size", "S", type = SIZE),
                ProductVariation("size", "M", type = SIZE),
                ProductVariation("size", "L", type = SIZE),
                ProductVariation("size", "XL", type = SIZE),
            ),
            wholesalePriceCents = 40_00L,
        )
        val product = productOptionsPair.first
        val productOptions = productOptionsPair.second

        val prePack = prePackTestUtils.make1221PrePackFrom4OptionProduct(
            product,
            productOptions[0],
            productOptions[1],
            productOptions[2],
            productOptions[3],
        )

        retailerUser.addPrePackToCart(prePack.token)

        assertThatThrownBy {
            shopIntegrationServiceTester.addItemsToCart(
                cartToken = retailerUser.cartToken,
                items = listOf(SimpleAddItem(productOptions[0].token, 1)),
            )
        }.isInstanceOf<BadRequestException>()
    }

    @Test
    fun `rejects increments to items with customizations`() {
        val customizable = productBuilderProvider.get()
            .setMinOrderQuantity(1L)
            .setUnitMultiplier(1L)
            .addProductCustomization(
                ProductCustomization(
                    type = CustomizationType.TEXT,
                    required = false,
                    minOrderQuantity = 6L,
                    additionalCharges = listOf(
                        ProductCustomizationAdditionalCharge(
                            geoConstraint = USA_GEOCONSTRAINT,
                            additionalCharge = moneyOf(0, USD),
                        ),
                    ),
                ),
            )
            .build(brand1)

        val customization = customizable.customizations.first()
        retailerUser.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    CartItemForUpdate(
                        productOptionToken = customizable.options.first().token.id,
                        customizations = listOf(
                            ItemCustomization(
                                productCustomizationToken = customization.token.id,
                                type = customization.type,
                                value_ = "Custom customization",
                            ),
                        ),
                        quantity = 10L,
                    ),
                ),
            ),
        )

        assertThatThrownBy {
            shopIntegrationServiceTester.addItemsToCart(
                cartToken = retailerUser.cartToken,
                items = listOf(SimpleAddItem(customizable.options[0].token, 6)),
            )
        }.isInstanceOf<BadRequestException>()
    }

    @Test
    fun `allows increments to deleted items`() {
        val addedItemToken = retailerUser.addToCart(product1, productOption1).getSingleCartItem().token!!.toToken<CART_ITEM>()
        retailerUser.removeFromCart(addedItemToken)

        clock.setNow(DateTime(2024, 3, 14, 0, 0))

        shopIntegrationServiceTester.addItemsToCart(
            cartToken = retailerUser.cartToken,
            items = listOf(
                SimpleAddItem(productOption1.token, 3),
            ),
        )

        with(retailerUser.getCart().getSingleCartItem()) {
            assertThat(token).isEqualTo(addedItemToken.id)
            assertThat(quantity).isEqualTo(3)
            assertThat(productOptionToken).isEqualTo(productOption1.token.id)
        }

        transactor.callPrimaryReadOnly { session ->
            val dbCartItem = session.createYawnCriteria(DbCartItemTable) { cartItems ->
                addEq(cartItems.token, addedItemToken)
            }
                .uniqueResult()!!
            assertThat(dbCartItem.addedToCartAt).isEqualTo(clock.currentDateTime())
        }
    }

    @Test
    fun `does not record a retailer modification time`() {
        val existingItemToken = retailerUser.addToCart(product1, productOption1).singleAddedItemToken()
        val retailerModifiedAt = clock.currentDateTime()
        clock.advance(5, TimeUnit.MINUTES)

        shopIntegrationServiceTester.addItemsToCart(
            cartToken = retailerUser.cartToken,
            items = listOf(
                SimpleAddItem(productOption1.token, 5),
                SimpleAddItem(productOption2.token, 3),
            ),
        )

        val newItemToken = retailerUser.getCart().brandCarts.single { it.brandToken == brand2.token.id }
            .cartItems.values.single().token!!.toToken<CART_ITEM>()
        transactor.callPrimaryReadOnly { session ->
            val lastModifiedByRetailerAtByToken = session.createYawnCriteria(DbCartItemTable) { cartItems ->
                addIn(cartItems.token, listOf(existingItemToken, newItemToken))
            }.list().associate { it.token to it.lastModifiedByRetailerAt }
            assertThat(lastModifiedByRetailerAtByToken).containsExactlyInAnyOrderEntriesOf(
                mapOf(existingItemToken to retailerModifiedAt, newItemToken to null),
            )
        }
    }

    private class ShopIntegrationServiceTester @Inject constructor(
        override val actionScope: ActionScope,
        override val sessionDataProvider: TestSessionDataProvider,
        override val requestInformationProvider: TestActionScopedRequestInformationProvider,
        val addItemsToCartAction: AddItemsToCartAction,
        override val interceptorChainEmulator: InterceptorChainEmulator,
        override val webActionResponseMarshaller: WebActionResponseMarshaller,
    ) : BaseServiceTester() {
        override val serviceName: String = "shop-integration"

        fun addItemsToCart(
            cartToken: Token<CART>,
            items: List<SimpleAddItem>,
        ) {
            wrapAuthenticated(addItemsToCartAction).AddItemsToCart(
                AddItemsToCartRequest(
                    cartToken = cartToken.id,
                    items = items.map { it.toProto() },
                ),
            )
        }
    }
}
