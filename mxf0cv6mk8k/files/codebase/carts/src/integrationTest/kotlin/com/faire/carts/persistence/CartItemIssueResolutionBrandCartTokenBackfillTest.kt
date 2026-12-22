package com.faire.carts.persistence

import app.cash.backfila.embedded.Backfila
import app.cash.backfila.embedded.createDryRun
import app.cash.backfila.embedded.createWetRun
import com.faire.brands.BrandEvent
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.issues.CartItemIssueTranslationKeys
import com.faire.carts.issues.auto_resolution.ResolutionType
import com.faire.carts.persistence.CartItemIssueResolutionBrandCartTokenBackfill.Parameters
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.singleAddedItemToken
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.CartItemIssue
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class CartItemIssueResolutionBrandCartTokenBackfillTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var backfila: Backfila

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var brand: BrandEvent
    private lateinit var cartItemToken: Token<CART_ITEM>
    private lateinit var brandCartToken: Token<BRAND_CART>

    @BeforeEach
    fun setup() {
        retailerUser = retailerUserTesterFactory.create()
        brand = testSetupHelper.createBrand()
        cartItemToken = addCartItem()
        brandCartToken = retailerUser.getBrandCartToken(brand.token)
    }

    @Test
    fun `fills the brand cart token and flags the brand cart for an active removal`() {
        createLegacyResolution(cartItemToken)

        runBackfill(Parameters(cartItemTokensString = cartItemToken.id))

        assertThat(getResolutionBrandCartToken(cartItemToken)).isEqualTo(brandCartToken)
        assertThat(hasActiveRemovalResolution()).isTrue()
    }

    @Test
    fun `fills a removal ready for clean up without flagging the brand cart when not limited to active removals`() {
        createLegacyResolution(cartItemToken, isReadyForCleanUp = true)

        runBackfill(Parameters(onlyActiveItemRemoved = false, cartItemTokensString = cartItemToken.id))

        assertThat(getResolutionBrandCartToken(cartItemToken)).isEqualTo(brandCartToken)
        assertThat(hasActiveRemovalResolution()).isFalse()
    }

    @Test
    fun `skips a resolution whose cart item no longer exists and fills the rest of the batch`() {
        val missingCartItemToken = Token.generate<CART_ITEM>()
        createLegacyResolution(missingCartItemToken)
        createLegacyResolution(cartItemToken)

        runBackfill(Parameters(cartItemTokensString = "${missingCartItemToken.id},${cartItemToken.id}"))

        assertThat(getResolutionBrandCartToken(missingCartItemToken)).isNull()
        assertThat(getResolutionBrandCartToken(cartItemToken)).isEqualTo(brandCartToken)
        assertThat(hasActiveRemovalResolution()).isTrue()
    }

    @Test
    fun `only fills active item removals by default`() {
        val readyForCleanUpCartItemToken = addCartItem()
        val priceUpdatedCartItemToken = addCartItem()
        createLegacyResolution(cartItemToken)
        createLegacyResolution(readyForCleanUpCartItemToken, isReadyForCleanUp = true)
        createLegacyResolution(
            priceUpdatedCartItemToken,
            type = ResolutionType.PRICE_UPDATED,
            reason = CartItemIssue.Reason.STALE_PRICE,
        )

        runBackfill(
            Parameters(
                cartItemTokensString = listOf(cartItemToken, readyForCleanUpCartItemToken, priceUpdatedCartItemToken)
                    .joinToString(",") { it.id },
            ),
        )

        assertThat(getResolutionBrandCartToken(cartItemToken)).isEqualTo(brandCartToken)
        assertThat(getResolutionBrandCartToken(readyForCleanUpCartItemToken)).isNull()
        assertThat(getResolutionBrandCartToken(priceUpdatedCartItemToken)).isNull()
        assertThat(hasActiveRemovalResolution()).isTrue()
    }

    @Test
    fun `dry run changes nothing`() {
        createLegacyResolution(cartItemToken)

        runBackfill(Parameters(cartItemTokensString = cartItemToken.id), dryRun = true)

        assertThat(getResolutionBrandCartToken(cartItemToken)).isNull()
        assertThat(hasActiveRemovalResolution()).isFalse()
    }

    private fun addCartItem(): Token<CART_ITEM> {
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(productToken = product.token)
        return retailerUser.addToCart(product, productOption).singleAddedItemToken()
    }

    private fun createLegacyResolution(
        cartItemToken: Token<CART_ITEM>,
        type: ResolutionType = ResolutionType.ITEM_REMOVED,
        reason: CartItemIssue.Reason = CartItemIssue.Reason.PRODUCT_DEACTIVATED,
        isReadyForCleanUp: Boolean = false,
    ) {
        transactor.callPrimary { session ->
            val resolution = DbCartItemIssueResolution.Factory().create(
                session = session,
                brandCartToken = brandCartToken,
                cartItemToken = cartItemToken,
                originalIssueReason = reason,
                type = type,
                stringKey = CartItemIssueTranslationKeys.getTranslationKey(reason),
            )
            resolution.brandCartToken = null
            resolution.isReadyForCleanUp = isReadyForCleanUp
            session.update(resolution)
        }
        assertThat(getResolutionBrandCartToken(cartItemToken)).isNull()
        assertThat(hasActiveRemovalResolution()).isFalse()
    }

    private fun getResolutionBrandCartToken(cartItemToken: Token<CART_ITEM>): Token<BRAND_CART>? {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbCartItemIssueResolutionTable) { resolutions ->
                addEq(resolutions.cartItemToken, cartItemToken)
            }.list().single().brandCartToken
        }
    }

    private fun hasActiveRemovalResolution(): Boolean {
        return transactor.callPrimaryReadOnly { session ->
            BrandCartQueries.findByToken(session, brandCartToken).hasActiveRemovalResolution
        }
    }

    private fun runBackfill(parameters: Parameters, dryRun: Boolean = false) {
        if (dryRun) {
            backfila.createDryRun<CartItemIssueResolutionBrandCartTokenBackfill>(parameters).execute()
        } else {
            backfila.createWetRun<CartItemIssueResolutionBrandCartTokenBackfill>(parameters).execute()
        }
    }
}
