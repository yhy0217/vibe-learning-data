package com.faire.carts.issues.auto_resolution

import com.faire.brands.BrandEvent
import com.faire.carts.PrePackTestUtils
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.CartItemQueries
import com.faire.carts.persistence.DbCartItem
import com.faire.carts.persistence.DbCartItemIssue
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.ProductBuilder
import com.faire.carts.test.TestSetupProduct
import com.faire.catalogs.prepack.ProductCollectionEvent
import com.faire.catalogs.products.VariationFields
import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.localization.LocaleKey
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.data.CartItemIssue
import com.google.inject.Module
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class ChangeQuantityCartItemIssueResolverTest {
    @MiskTestModule
    val module: Module = TestCartsAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var prePackTestUtils: PrePackTestUtils

    @Inject
    private lateinit var dbCartItemIssueFactory: DbCartItemIssue.Factory

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var changeQuantityCartItemIssueResolver: ChangeQuantityCartItemIssueResolver

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var brand: BrandEvent
    private lateinit var prepackProduct: TestSetupProduct
    private lateinit var prepack: ProductCollectionEvent

    @BeforeEach
    fun setup() {
        retailerUser = retailerUserTesterFactory.create()
        brand = testSetupHelper.createBrand()
        prepackProduct = productBuilderProvider.get()
            .addProductOptionVariant("size", "S")
            .addProductOptionVariant("size", "M")
            .build(brand)

        prepack = prePackTestUtils.makePrePackFrom2OptionProduct(
            product = prepackProduct.productEvent,
            productOption1 = prepackProduct.options[0],
            productOption2 = prepackProduct.options[1],
        )
    }

    @Test
    fun `new prepack items keep saved-for-later when the representative item's option is removed`() {
        retailerUser.addPrePackToCart(prepack.token, quantity = 2L)
        val removedOptionToken = prepackProduct.options[0].token

        val newOption = testSetupHelper.createProductOption(
            productToken = prepackProduct.token,
            variationFieldsByLocale = mapOf(
                LocaleKey.ENGLISH to VariationFields(styleGroupName = "size", styleName = "L"),
            ),
        )
        testSetupHelper.updateProductCollection(prepack.token) { event ->
            event.copy(
                prepackItems = event.prepackItems.filter { it.productOptionToken != removedOptionToken } +
                    ProductCollectionEvent.Item(
                        token = Token.generate(),
                        productOptionToken = newOption.token,
                        productToken = prepackProduct.token,
                        quantity = 1L,
                    ),
            )
        }
        saveAllPrepackItemsForLater()

        val removedItemToken = resolvePrepack(representativeOptionToken = removedOptionToken)

        transactor.callPrimaryReadOnly { session ->
            with(CartItemQueries.findByToken(session, removedItemToken)) {
                assertThat(quantity).isEqualTo(0L)
                assertThat(savedForLater).isFalse()
            }
            val newDbCartItem = CartItemQueries.getAllCartItemsForCart(session, retailerUser.cartToken)
                .single { it.productOptionToken == newOption.token }
            with(newDbCartItem) {
                assertThat(quantity).isEqualTo(2L)
                assertThat(savedForLater).isTrue()
            }
        }
    }

    @Test
    fun `revived prepack items keep the prepack's saved-for-later state`() {
        retailerUser.addPrePackToCart(prepack.token, quantity = 2L)
        saveAllPrepackItemsForLater()
        val toggledOptionToken = prepackProduct.options[0].token
        val toggledPrepackItem = prepack.prepackItems.single { it.productOptionToken == toggledOptionToken }

        testSetupHelper.updateProductCollection(prepack.token) { event ->
            event.copy(prepackItems = event.prepackItems.filter { it.productOptionToken != toggledOptionToken })
        }
        resolvePrepack(representativeOptionToken = toggledOptionToken)

        testSetupHelper.updateProductCollection(prepack.token) { event ->
            event.copy(prepackItems = event.prepackItems + toggledPrepackItem)
        }
        resolvePrepack(representativeOptionToken = toggledOptionToken)

        transactor.callPrimaryReadOnly { session ->
            val dbPrepackCartItems = getPrepackCartItems(session)
            assertThat(dbPrepackCartItems).hasSize(2)
            for (dbPrepackCartItem in dbPrepackCartItems) {
                with(dbPrepackCartItem) {
                    assertThat(quantity).isPositive()
                    assertThat(savedForLater).isTrue()
                }
            }
        }
    }

    private fun getPrepackCartItems(session: ReadSession): List<DbCartItem> {
        return CartItemQueries.getItemsByProductCollectionTokens(
            session = session,
            cartToken = retailerUser.cartToken,
            productCollectionTokens = listOf(prepack.token),
        ).getValue(prepack.token)
    }

    private fun saveAllPrepackItemsForLater() {
        transactor.callPrimary { session ->
            for (dbCartItem in getPrepackCartItems(session)) {
                dbCartItem.savedForLater = true
                session.update(dbCartItem)
            }
        }
    }

    private fun resolvePrepack(representativeOptionToken: Token<PRODUCT_OPTION>): Token<CART_ITEM> {
        return transactor.callPrimary { session ->
            val dbPrepackCartItems = getPrepackCartItems(session)
            val representativeDbCartItem = dbPrepackCartItems.single {
                it.productOptionToken == representativeOptionToken
            }
            val representativeDbCartItemIssue = dbCartItemIssueFactory.create(
                session = session,
                staleEntityVersion = 0L,
                staleEntityToken = prepack.token,
                dbCartItem = representativeDbCartItem,
                issue = CartItemIssue(
                    reason = CartItemIssue.Reason.STALE_PRICE,
                    message = "description",
                    suggestedQuantity = 2L,
                ),
                now = clock.currentDateTime(),
            )
            session.save(representativeDbCartItemIssue)

            assertThat(
                changeQuantityCartItemIssueResolver.tryResolvePrepack(
                    session = session,
                    dbCartItemIssue = representativeDbCartItemIssue,
                    prepackToken = prepack.token,
                    dbPrepackCartItems = dbPrepackCartItems,
                ),
            ).isNotNull()
            session.delete(representativeDbCartItemIssue)
            representativeDbCartItem.token
        }
    }
}
