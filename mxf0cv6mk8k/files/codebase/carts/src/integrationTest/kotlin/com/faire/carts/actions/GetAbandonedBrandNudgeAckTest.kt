package com.faire.carts.actions

import com.faire.api.isNotFound
import com.faire.api.isUnauthorized
import com.faire.carts.CoreCartSetting.ABANDONED_BRAND_CART_NUDGE_PRIORITIZATION_261201
import com.faire.carts.persistence.DbBrandCartTable
import com.faire.carts.persistence.DbRetailerFaireSourceNudgeDismissalTable
import com.faire.carts.proto.AcknowledgeBrandCartNudgedRequest
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isEqualToUSD
import com.faire.persistence.createYawnCriteria
import com.faire.proto.carts.BrandCart
import com.faire.proto.carts.UpdateCartRequestV2
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_SHIPPING
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.retailers.insider.MembershipEligibility
import com.faire.test.RunJobs
import misk.testing.MiskTest
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class GetAbandonedBrandNudgeAckWithProducersTest : GetAbandonedBrandNudgeAckTest(useProducers = true)

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class GetAbandonedBrandNudgeAckWithoutProducersTest : GetAbandonedBrandNudgeAckTest(useProducers = false)

@TagProductArea(ProductArea.CART)
internal abstract class GetAbandonedBrandNudgeAckTest(
    useProducers: Boolean,
) : GetAbandonedBrandNudgeTestFixture(useProducers) {

    @Test
    fun `Saved for later brand cart should not be fetched`() {
        val cartToken = retailerUserTester.cartToken
        retailerUserTester.updateCart(
            request = UpdateCartRequestV2(
                brandCarts = listOf(
                    UpdateCartRequestV2.BrandCartForUpdate(
                        brandToken = brand1.token.id,
                        items = listOf(
                            UpdateCartRequestV2.CartItemForUpdate(
                                productOptionToken = brand1ProductOption1.token.id,
                                quantity = 10L,
                            ),
                        ),
                        savedForLater = true,
                    ),
                ),
            ),
        )

        assertThat(retailerUserTester.getAbandonedBrandCartNudge(cartToken).brandToken).isNull()
    }

    @Test
    fun `Checked out brand cart should not be fetched`() {
        retailerUserTester.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = brand1ProductOption1.token.id,
                    quantity = 10L,
                ),
            ),
        )

        assertThat(retailerUserTester.getAbandonedBrandCartNudge(retailerUserTester.cartToken).brandToken)
            .isEqualTo(brand1.token.id)

        retailerUserTester.checkoutCart(listOf(brand1.token))

        assertThat(retailerUserTester.getAbandonedBrandCartNudge(retailerUserTester.cartToken).brandToken).isNull()
    }

    @Test
    fun `Empty brand cart should not be fetched`() {
        retailerUserTester.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = brand1ProductOption1.token.id,
                    quantity = 10L,
                ),
            ),
        )

        assertThat(retailerUserTester.getAbandonedBrandCartNudge(retailerUserTester.cartToken).brandToken)
            .isEqualTo(brand1.token.id)

        retailerUserTester.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = brand1ProductOption1.token.id,
                    quantity = 0L,
                ),
            ),
        )

        assertThat(retailerUserTester.getAbandonedBrandCartNudge(retailerUserTester.cartToken).brandToken).isNull()
    }

    @Test
    fun `Acknowledge brand cart nudged`() {
        retailerUserTester.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = brand1ProductOption1.token.id,
                    quantity = 10L,
                ),
            ),
        )

        val cartToken = retailerUserTester.cartToken

        assertThat(retailerUserTester.acknowledgeBrandCartNudged(cartToken, brand1.token).brandToken)
            .isEqualTo(brand1.token.id)
        assertThatThrownBy {
            retailerUserTester.acknowledgeBrandCartNudged(cartToken, brand2.token).brandToken
        }.isNotFound("Could not find matching brand cart")

        transactor.callPrimaryReadOnly { session ->
            val brandCart = session.createYawnCriteria(DbBrandCartTable) { brandCarts ->
                addEq(brandCarts.cartToken, retailerUserTester.cartToken)
                addEq(brandCarts.state, BrandCart.State.ACTIVE)
                addEq(brandCarts.brandToken, brand1.token)
            }.uniqueResult()!!
            assertThat(brandCart.nudgeShowTime).isEqualTo(clock.currentDateTime())
        }
    }

    @Test
    fun `Acknowledge brand cart nudged throws unauthorized when caller does not own cart`() {
        retailerUserTester.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = brand1ProductOption1.token.id,
                    quantity = 10L,
                ),
            ),
        )

        val otherRetailer = retailerUserTesterFactory.create()
        assertThatThrownBy {
            otherRetailer.acknowledgeBrandCartNudged(retailerUserTester.cartToken, brand1.token)
        }.isUnauthorized()

        transactor.callPrimaryReadOnly { session ->
            val brandCart = session.createYawnCriteria(DbBrandCartTable) { brandCarts ->
                addEq(brandCarts.cartToken, retailerUserTester.cartToken)
                addEq(brandCarts.state, BrandCart.State.ACTIVE)
                addEq(brandCarts.brandToken, brand1.token)
            }.uniqueResult()!!
            assertThat(brandCart.nudgeShowTime).isNull()
        }
    }

    @Test
    fun `Acknowledge Faire Source cart nudged records retailer dismissal`() {
        val cartToken = retailerUserTester.cartToken

        assertThat(
            retailerUserTester.acknowledgeBrandCartNudged(
                cartToken = cartToken,
                nudgeType = AcknowledgeBrandCartNudgedRequest.NudgeType.FAIRE_SOURCE,
            ).brandToken,
        ).isNull()

        transactor.callPrimaryReadOnly { session ->
            val dismissal = session.createYawnCriteria(DbRetailerFaireSourceNudgeDismissalTable) { dismissals ->
                addEq(dismissals.retailerToken, retailerUserTester.retailerToken)
            }.uniqueResult()!!
            assertThat(dismissal.dismissedAt).isEqualTo(clock.currentDateTime())
        }

        clock.advance(1, TimeUnit.HOURS)

        assertThat(
            retailerUserTester.acknowledgeBrandCartNudged(
                cartToken = cartToken,
                nudgeType = AcknowledgeBrandCartNudgedRequest.NudgeType.FAIRE_SOURCE,
            ).brandToken,
        ).isNull()

        transactor.callPrimaryReadOnly { session ->
            val dismissal = session.createYawnCriteria(DbRetailerFaireSourceNudgeDismissalTable) { dismissals ->
                addEq(dismissals.retailerToken, retailerUserTester.retailerToken)
            }.uniqueResult()!!
            assertThat(dismissal.dismissedAt).isEqualTo(clock.currentDateTime())
        }
    }

    @Test
    @RunJobs
    fun `Faire source dismissal suppresses candidate until constituent cart is re-touched`() {
        settingsMutator.writeSingleValue(ABANDONED_BRAND_CART_NUDGE_PRIORITIZATION_261201, false)
        membershipUtils.configureAllMembershipBuckets()
        membershipUtils.enrollInInsider(retailerUserTester.retailerToken, MembershipEligibility.NAM_V4_LOW)

        val fbfBrand1 = testSetupHelper.createBrand(
            fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
        )
        val fbfProduct1 = testSetupHelper.publishProduct(
            brandToken = fbfBrand1.token,
            imageToken = Token.generate<IMAGE>(),
        )
        val fbfProductOption1 = testSetupHelper.createProductOption(fbfProduct1.token)

        val fbfBrand2 = testSetupHelper.createBrand(
            fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
        )
        val fbfProduct2 = testSetupHelper.publishProduct(
            brandToken = fbfBrand2.token,
            imageToken = Token.generate<IMAGE>(),
        )
        val fbfProductOption2 = testSetupHelper.createProductOption(fbfProduct2.token)

        val sharedBenefits = ApplicableMembershipBenefits(
            benefits = listOf(INSIDER_FREE_SHIPPING),
        )
        testSetupHelper.addInsiderBenefitsForRetailer(
            retailerToken = retailerUserTester.retailerToken,
            brandToken = fbfBrand1.token,
            applicableBenefits = sharedBenefits,
        )
        testSetupHelper.addInsiderBenefitsForRetailer(
            retailerToken = retailerUserTester.retailerToken,
            brandToken = fbfBrand2.token,
            applicableBenefits = sharedBenefits,
        )

        retailerUserTester.addToCart(fbfProduct1, fbfProductOption1, 2L)
        clock.advance(1, TimeUnit.HOURS)
        retailerUserTester.addToCart(fbfProduct2, fbfProductOption2, 2L)

        val cartToken = retailerUserTester.cartToken

        val nudgeResponse = retailerUserTester.getAbandonedBrandCartNudgeV3(cartToken)
        assertThat(nudgeResponse.brandCartNudge).isNull()
        with(nudgeResponse.faireSourceCartNudge!!) {
            assertThat(name).isEqualTo(stringTranslator.get("cart.faire_source_nudge.name"))
            assertThat(title).isEqualTo(
                stringTranslator.get("cart.abandoned_brand_cart_nudge.title.below_minimum"),
            )
            assertThat(total).isEqualToUSD(40_00L)
            assertThat(minimum).isEqualToUSD(50_00L)
            assertThat(amountBelowMinimum).isEqualToUSD(10_00L)
            assertThat(cartItemImages.map { it.url }).containsExactlyInAnyOrder(
                fbfProductOption1.bestImage!!.url,
                fbfProductOption2.bestImage!!.url,
            )
            assertThat(cartSize).isEqualTo(2)
            assertThat(insiderLabelV2?.text).isEqualTo("Free shipping unlocked")
        }

        retailerUserTester.acknowledgeBrandCartNudged(
            cartToken = cartToken,
            nudgeType = AcknowledgeBrandCartNudgedRequest.NudgeType.FAIRE_SOURCE,
        )

        clock.advance(8, TimeUnit.DAYS)

        with(retailerUserTester.getAbandonedBrandCartNudgeV3(cartToken)) {
            assertThat(faireSourceCartNudge).isNull()
            val brandNudge = brandCartNudge!!
            assertThat(brandNudge.brandToken).isEqualTo(fbfBrand2.token.id)
            assertThat(brandNudge.title).isEqualTo(
                stringTranslator.get("cart.abandoned_brand_cart_nudge.title.below_minimum"),
            )
        }

        clock.advance(1, TimeUnit.HOURS)

        retailerUserTester.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = fbfProductOption1.token.id,
                    quantity = 3L,
                ),
            ),
        )

        assertThat(retailerUserTester.getAbandonedBrandCartNudgeV3(cartToken).faireSourceCartNudge).isNotNull()
    }

    @Test
    fun `Nudged brand cart should not be nudged until the a new brand cart update`() {
        retailerUserTester.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = brand1ProductOption1.token.id,
                    quantity = 10L,
                ),
            ),
        )
        val cartToken = retailerUserTester.cartToken

        assertThat(retailerUserTester.getAbandonedBrandCartNudge(cartToken).brandToken)
            .isEqualTo(brand1.token.id)
        assertThat(retailerUserTester.acknowledgeBrandCartNudged(cartToken, brand1.token).brandToken)
            .isEqualTo(brand1.token.id)

        clock.advance(8, TimeUnit.DAYS)

        // we should get empty response because the brand cart has been acknowledged nudged
        assertThat(retailerUserTester.getAbandonedBrandCartNudge(cartToken).brandToken).isNull()

        retailerUserTester.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = brand1ProductOption1.token.id,
                    quantity = 10L,
                ),
            ),
        )

        // we should get brand1 again, because the brand cart has been updated after last nudged
        assertThat(retailerUserTester.getAbandonedBrandCartNudge(cartToken).brandToken)
            .isEqualTo(brand1.token.id)
    }

    @Test
    fun `Fetching next brand cart after the previous brand cart is nudged`() {
        retailerUserTester.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = brand1ProductOption1.token.id,
                    quantity = 10L,
                ),
            ),
        )
        clock.advance(1, TimeUnit.HOURS)
        retailerUserTester.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = brand2ProductOption.token.id,
                    quantity = 10L,
                ),
            ),
        )
        val cartToken = retailerUserTester.cartToken

        // brand 2 should be fetched because it is updated later
        assertThat(retailerUserTester.getAbandonedBrandCartNudge(cartToken).brandToken)
            .isEqualTo(brand2.token.id)

        assertThat(retailerUserTester.acknowledgeBrandCartNudged(cartToken, brand2.token).brandToken)
            .isEqualTo(brand2.token.id)

        clock.advance(8, TimeUnit.DAYS)

        // brand 1 should be fetched because brand 2 is acknowledged nudged
        assertThat(retailerUserTester.getAbandonedBrandCartNudge(cartToken).brandToken)
            .isEqualTo(brand1.token.id)

        assertThat(retailerUserTester.acknowledgeBrandCartNudged(cartToken, brand1.token).brandToken)
            .isEqualTo(brand1.token.id)

        clock.advance(8, TimeUnit.DAYS)

        // We should get empty response now, because both brand carts are acknowledged nudged
        assertThat(retailerUserTester.getAbandonedBrandCartNudge(cartToken).brandToken).isNull()
    }

    @Test
    fun `Rate limiting - for each retailer 1 nudge per 7 days`() {
        retailerUserTester.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = brand1ProductOption1.token.id,
                    quantity = 1L,
                ),
            ),
        )
        val cartToken = retailerUserTester.cartToken

        assertThat(retailerUserTester.getAbandonedBrandCartNudge(cartToken).brandToken).isEqualTo(brand1.token.id)

        assertThat(retailerUserTester.acknowledgeBrandCartNudged(cartToken, brand1.token).brandToken)
            .isEqualTo(brand1.token.id)

        clock.advance(4, TimeUnit.DAYS)

        // new abandonment so it can be nudged again
        retailerUserTester.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = brand1ProductOption1.token.id,
                    quantity = 2L,
                ),
            ),
        )

        // rate limited since only 4 hrs passed
        assertThat(retailerUserTester.getAbandonedBrandCartNudge(cartToken).brandToken).isNull()

        clock.advance(4, TimeUnit.DAYS)

        // we can get the nudge again, because 8 days passed
        assertThat(retailerUserTester.acknowledgeBrandCartNudged(cartToken, brand1.token).brandToken)
            .isEqualTo(brand1.token.id)
    }

    @Test
    fun `Rate limiting is applied to each retailer and other retailers won't be effected`() {
        retailerUserTester.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = brand1ProductOption1.token.id,
                    quantity = 1L,
                ),
            ),
        )
        val cartToken = retailerUserTester.cartToken

        assertThat(retailerUserTester.getAbandonedBrandCartNudge(cartToken).brandToken).isEqualTo(brand1.token.id)
        assertThat(retailerUserTester.acknowledgeBrandCartNudged(cartToken, brand1.token).brandToken)
            .isEqualTo(brand1.token.id)
        assertThat(retailerUserTester.getAbandonedBrandCartNudge(cartToken).brandToken).isNull()

        val retailerUserTester2 = retailerUserTesterFactory.create()
        retailerUserTester2.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = brand1ProductOption1.token.id,
                    quantity = 1L,
                ),
            ),
        )
        val cartToken2 = retailerUserTester2.cartToken
        assertThat(retailerUserTester2.getAbandonedBrandCartNudge(cartToken2).brandToken).isEqualTo(brand1.token.id)
    }
}
