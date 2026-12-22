package com.faire.carts.persistence

import app.cash.backfila.embedded.Backfila
import com.faire.address.GeoConstraints
import com.faire.backfila.client.runBackfill
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.retailers.RetailerUserTester
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.VariationFields
import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.localization.LocaleKey
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.carts.CartItemV2
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.data.ItemCustomization
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.proto.data.ProductOption
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class OpenSizingStaleSavedForLaterBackfillTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var backfila: Backfila

    private val prices = listOf(
        ProductOption.Price(
            geoConstraint = GeoConstraints.USA_GEOCONSTRAINT,
            wholesalePrice = moneyOf(10_00L, CurrencyUnit.USD),
            retailPrice = moneyOf(20_00L, CurrencyUnit.USD),
        ),
    )

    @Test
    @RunJobs
    fun `backfill collapses a mixed-state open-sizing group to fully saved for later`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()

        val product = testSetupHelper.publishProduct(
            brandToken = brand.token,
            unitMultiplier = 1,
            perStyleMinOrderQuantity = 4,
        )
        val small = testSetupHelper.createProductOption(
            productToken = product.token,
            variationFieldsByLocale = mapOf(LocaleKey.ENGLISH to VariationFields("size", "S")),
            prices = prices,
        )
        val medium = testSetupHelper.createProductOption(
            productToken = product.token,
            variationFieldsByLocale = mapOf(LocaleKey.ENGLISH to VariationFields("size", "M")),
            prices = prices,
        )
        val large = testSetupHelper.createProductOption(
            productToken = product.token,
            variationFieldsByLocale = mapOf(LocaleKey.ENGLISH to VariationFields("size", "L")),
            prices = prices,
        )

        retailerUser.updateCart(
            listOf(
                CartItemV2(productOptionToken = small.token.id, quantity = 2L),
                CartItemV2(productOptionToken = medium.token.id, quantity = 1L),
                CartItemV2(productOptionToken = large.token.id, quantity = 1L),
            ),
        )
        val smallToken = findCartItemToken(retailerUser.cartToken, small.token)
        val mediumToken = findCartItemToken(retailerUser.cartToken, medium.token)
        val largeToken = findCartItemToken(retailerUser.cartToken, large.token)

        // Simulate the pre-existing stale state: two sizes were individually saved for later,
        // bypassing the validator directly since the live API now blocks creating this state.
        setSavedForLaterDirectly(smallToken, true)
        setSavedForLaterDirectly(mediumToken, true)

        backfila.runBackfill<OpenSizingStaleSavedForLaterBackfill>()

        assertThat(loadSavedForLater(smallToken)).isTrue()
        assertThat(loadSavedForLater(mediumToken)).isTrue()
        assertThat(loadSavedForLater(largeToken)).isTrue()
    }

    @Test
    @RunJobs
    fun `backfill collapses a mixed-state group for a product with no separate style dimension`() {
        // A product whose only variation dimension is size (no color/style attribute) has an
        // empty englishStyleName, unlike the other tests in this file which use a non-empty
        // literal "size" placeholder. An empty/null style name must still be treated as a valid,
        // matchable group key rather than causing the group to be skipped.
        val retailerUser = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()

        val product = testSetupHelper.publishProduct(
            brandToken = brand.token,
            unitMultiplier = 1,
            perStyleMinOrderQuantity = 4,
        )
        val small = testSetupHelper.createProductOption(
            productToken = product.token,
            variationFieldsByLocale = mapOf(LocaleKey.ENGLISH to VariationFields(styleName = "", styleGroupName = "S")),
            prices = prices,
        )
        val large = testSetupHelper.createProductOption(
            productToken = product.token,
            variationFieldsByLocale = mapOf(LocaleKey.ENGLISH to VariationFields(styleName = "", styleGroupName = "L")),
            prices = prices,
        )

        retailerUser.updateCart(
            listOf(
                CartItemV2(productOptionToken = small.token.id, quantity = 2L),
                CartItemV2(productOptionToken = large.token.id, quantity = 2L),
            ),
        )
        val smallToken = findCartItemToken(retailerUser.cartToken, small.token)
        val largeToken = findCartItemToken(retailerUser.cartToken, large.token)

        setSavedForLaterDirectly(smallToken, true)

        backfila.runBackfill<OpenSizingStaleSavedForLaterBackfill>()

        assertThat(loadSavedForLater(smallToken)).isTrue()
        assertThat(loadSavedForLater(largeToken)).isTrue()
    }

    @Test
    @RunJobs
    fun `backfill leaves fully active open-sizing groups untouched`() {
        val retailerUser = retailerUserTesterFactory.create()
        val (smallToken, largeToken) = createTwoSizeOpenSizingCart(retailerUser)

        backfila.runBackfill<OpenSizingStaleSavedForLaterBackfill>()

        assertThat(loadSavedForLater(smallToken)).isFalse()
        assertThat(loadSavedForLater(largeToken)).isFalse()
    }

    @Test
    @RunJobs
    fun `backfill leaves fully saved-for-later open-sizing groups untouched`() {
        // The backfill now iterates saved-for-later items (rather than active ones), so a group
        // that's already fully saved for later newly enters criteria() -- verify it's still a no-op.
        val retailerUser = retailerUserTesterFactory.create()
        val (smallToken, largeToken) = createTwoSizeOpenSizingCart(retailerUser)

        setSavedForLaterDirectly(smallToken, true)
        setSavedForLaterDirectly(largeToken, true)

        backfila.runBackfill<OpenSizingStaleSavedForLaterBackfill>()

        assertThat(loadSavedForLater(smallToken)).isTrue()
        assertThat(loadSavedForLater(largeToken)).isTrue()
    }

    @Test
    @RunJobs
    fun `dry run does not update saved_for_later`() {
        val retailerUser = retailerUserTesterFactory.create()
        val (smallToken, largeToken) = createTwoSizeOpenSizingCart(retailerUser)

        setSavedForLaterDirectly(smallToken, true)

        backfila.runBackfill<OpenSizingStaleSavedForLaterBackfill>(dryRun = true)

        assertThat(loadSavedForLater(smallToken)).isTrue()
        assertThat(loadSavedForLater(largeToken)).isFalse()
    }

    @Test
    @RunJobs
    fun `backfill ignores checked-out siblings`() {
        val retailerUser = retailerUserTesterFactory.create()
        val (smallToken, largeToken) = createTwoSizeOpenSizingCart(retailerUser)

        setSavedForLaterDirectly(smallToken, true)
        setCheckedOutAtDirectly(largeToken, clock.currentDateTime())

        backfila.runBackfill<OpenSizingStaleSavedForLaterBackfill>()

        assertThat(loadSavedForLater(smallToken)).isTrue()
        assertThat(loadSavedForLater(largeToken)).isFalse()
    }

    @Test
    @RunJobs
    fun `backfill ignores products that are not open sizing`() {
        val retailerUser = retailerUserTesterFactory.create()
        val (smallToken, largeToken) = createTwoSizeOpenSizingCart(retailerUser, perStyleMinOrderQuantity = 0)

        setSavedForLaterDirectly(smallToken, true)

        backfila.runBackfill<OpenSizingStaleSavedForLaterBackfill>()

        assertThat(loadSavedForLater(smallToken)).isTrue()
        assertThat(loadSavedForLater(largeToken)).isFalse()
    }

    @Test
    @RunJobs
    fun `backfill does not merge differently customized variants of the same style`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()

        val customizationToken = Token.generate<PRODUCT_CUSTOMIZATION>()
        val product = testSetupHelper.publishProduct(
            brandToken = brand.token,
            unitMultiplier = 1,
            perStyleMinOrderQuantity = 4,
            customizations = listOf(
                ProductEvent.Customization(
                    token = customizationToken,
                    type = CustomizationType.TEXT,
                    required = false,
                    minOrderQuantity = 0L,
                    active = true,
                    additionalCharges = listOf(
                        ProductCustomizationAdditionalCharge(
                            geoConstraint = GeoConstraints.USA_GEOCONSTRAINT,
                            additionalCharge = moneyOf(5_00L, CurrencyUnit.USD),
                        ),
                    ),
                ),
            ),
        )
        val small = testSetupHelper.createProductOption(
            productToken = product.token,
            variationFieldsByLocale = mapOf(LocaleKey.ENGLISH to VariationFields("size", "S")),
            prices = prices,
        )

        retailerUser.updateCart(
            listOf(
                // Each customization variant has its own group for per-style moq purposes, so
                // both need to independently meet the product's perStyleMinOrderQuantity.
                CartItemV2(productOptionToken = small.token.id, quantity = 4L),
                CartItemV2(
                    productOptionToken = small.token.id,
                    quantity = 4L,
                    customizations = listOf(
                        ItemCustomization(
                            productCustomizationToken = customizationToken.id,
                            type = CustomizationType.TEXT,
                            value_ = "Custom",
                        ),
                    ),
                ),
            ),
        )
        val cartItemTokens = transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbCartItemTable) { cartItems ->
                addEq(cartItems.cartToken, retailerUser.cartToken)
                addEq(cartItems.productOptionToken, small.token)
            }.list().map { it.token }
        }
        val customizationKeysByToken = transactor.callPrimaryReadOnly { session ->
            ItemCustomizationQueries.findKeysByCartItemTokens(session, cartItemTokens.toSet())
        }
        val customizedToken = cartItemTokens.single { customizationKeysByToken[it]?.isNotEmpty() == true }
        val uncustomizedToken = cartItemTokens.single { it != customizedToken }

        // Simulate the pre-existing stale state on the uncustomized row only.
        setSavedForLaterDirectly(uncustomizedToken, true)

        backfila.runBackfill<OpenSizingStaleSavedForLaterBackfill>()

        assertThat(loadSavedForLater(uncustomizedToken)).isTrue()
        assertThat(loadSavedForLater(customizedToken)).isFalse()
    }

    private data class TwoSizeCartItems(
        val smallToken: Token<CART_ITEM>,
        val largeToken: Token<CART_ITEM>,
    )

    // Creates an open-sizing product with two sizes (S, L), each added to the cart active with
    // quantity 2.
    private fun createTwoSizeOpenSizingCart(
        retailerUser: RetailerUserTester,
        perStyleMinOrderQuantity: Long = 4L,
    ): TwoSizeCartItems {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.publishProduct(
            brandToken = brand.token,
            unitMultiplier = 1,
            perStyleMinOrderQuantity = perStyleMinOrderQuantity,
        )
        val small = testSetupHelper.createProductOption(
            productToken = product.token,
            variationFieldsByLocale = mapOf(LocaleKey.ENGLISH to VariationFields("size", "S")),
            prices = prices,
        )
        val large = testSetupHelper.createProductOption(
            productToken = product.token,
            variationFieldsByLocale = mapOf(LocaleKey.ENGLISH to VariationFields("size", "L")),
            prices = prices,
        )

        retailerUser.updateCart(
            listOf(
                CartItemV2(productOptionToken = small.token.id, quantity = 2L),
                CartItemV2(productOptionToken = large.token.id, quantity = 2L),
            ),
        )

        return TwoSizeCartItems(
            smallToken = findCartItemToken(retailerUser.cartToken, small.token),
            largeToken = findCartItemToken(retailerUser.cartToken, large.token),
        )
    }

    private fun setSavedForLaterDirectly(cartItemToken: Token<CART_ITEM>, savedForLater: Boolean) {
        transactor.callPrimary { session ->
            val entity = loadEntity(session, cartItemToken)
            entity.savedForLater = savedForLater
            session.update(entity)
        }
    }

    private fun setCheckedOutAtDirectly(cartItemToken: Token<CART_ITEM>, checkedOutAt: DateTime) {
        transactor.callPrimary { session ->
            val entity = loadEntity(session, cartItemToken)
            entity.checkedOutAt = checkedOutAt
            session.update(entity)
        }
    }

    private fun loadSavedForLater(cartItemToken: Token<CART_ITEM>): Boolean {
        return transactor.callPrimaryReadOnly { session ->
            loadEntity(session, cartItemToken).savedForLater
        }
    }

    private fun loadEntity(session: ReadSession, cartItemToken: Token<CART_ITEM>): DbCartItem {
        return session.createYawnCriteria(DbCartItemTable) { cartItems ->
            addEq(cartItems.token, cartItemToken)
        }.uniqueResult()!!
    }

    // Open-sizing cart items collapse to a single CartItemV2 in the API response, so the
    // per-size cart item token for each size must be looked up directly from the DB.
    private fun findCartItemToken(cartToken: Token<CART>, productOptionToken: Token<PRODUCT_OPTION>): Token<CART_ITEM> {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbCartItemTable) { cartItems ->
                addEq(cartItems.cartToken, cartToken)
                addEq(cartItems.productOptionToken, productOptionToken)
            }.uniqueResult()!!.token
        }
    }
}
