package com.faire.carts.v2.logging

import com.faire.carts.BrandCartFixture
import com.faire.carts.proto.AcknowledgeBrandCartNudgedRequest.NudgeType
import com.faire.carts.v2.AbandonedBrandCartNudgeSelection
import com.faire.carts.v2.AbandonedBrandCartNudgeSelection.MOST_RECENTLY_TOUCHED_PROMO_24H_HEAD_START
import com.faire.carts.v2.AbandonedBrandCartNudgeSelection.TOUCHED_3_TO_14_DAYS_PROMO_FIRST
import com.faire.carts.v2.BrandCandidate
import com.faire.carts.v2.Candidate
import com.faire.carts.v2.FaireSourceCandidate
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.carts.BrandCart
import com.faire.proto.data.BrandPromo
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.FulfilledByFaireBenefitsType.FULFILLED_BY_FAIRE_LAUNCH_BENEFITS
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Instant

private const val NUDGE_REQUEST_ID = "nudge-request-id"
private const val PICKED_TOUCHED_AT = 1_700_000_300_000L
private const val OTHER_TOUCHED_AT = 1_700_000_200_000L
private const val LAST_ITEM_ADDED_AT = 1_700_000_100_000L
private const val NUDGE_ACKNOWLEDGED_AT = 1_700_000_000_000L
private const val PROMO_STARTS_AT = 1_699_000_000_000L
private const val PROMO_ENDS_AT = 1_701_000_000_000L
private const val SMALLER_DISCOUNT_BPS = 1_000L
private const val LARGER_DISCOUNT_BPS = 1_500L
private const val PICKED_BY = "MOST_RECENTLY_TOUCHED_PROMO_24H_HEAD_START"
private val REQUESTED_AT = Instant.ofEpochMilli(1_700_000_400_000L)

@TagProductArea(ProductArea.CART)
internal class AbandonedBrandCartNudgeLogRecordsBuilderTest {
    private val retailerToken = Token.generate<RETAILER>()
    private val cartToken = Token.generate<CART>()
    private val pickedBrandToken = Token.generate<BRAND>()
    private val pickedBrandCart = BrandCartFixture.create(
        brandToken = pickedBrandToken,
        lastUpdatedByRetailerAt = PICKED_TOUCHED_AT,
        lastItemAddedAt = LAST_ITEM_ADDED_AT,
        fulfilledByFaireBenefitsType = FULFILLED_BY_FAIRE_LAUNCH_BENEFITS,
    ).copy(nudgeAcknowledgedAt = NUDGE_ACKNOWLEDGED_AT)
    private val otherBrandCart = BrandCartFixture.create(lastUpdatedByRetailerAt = OTHER_TOUCHED_AT)

    @Test
    fun `brand cart pick records one request row and labels only the picked cart`() {
        val records = build(shownCandidate = BrandCandidate(brandCart = pickedBrandCart, priority = PICKED_TOUCHED_AT))

        assertThat(records.request).isEqualTo(
            AbandonedBrandCartNudgeRequestRecord(
                nudgeRequestId = NUDGE_REQUEST_ID,
                retailerToken = retailerToken.id,
                cartToken = cartToken.id,
                requestedAt = REQUESTED_AT,
                candidateCount = 2,
                nudgeReturned = true,
                selectedType = NudgeType.BRAND,
                selectedBrandCartToken = pickedBrandCart.token,
            ),
        )
        assertThat(records.request.candidateCount).isEqualTo(records.candidates.size)
        assertThat(records.candidates.associate { it.brandCartToken to it.pickedBy }).isEqualTo(
            mapOf(
                pickedBrandCart.token to listOf(PICKED_BY),
                otherBrandCart.token to listOf(),
            ),
        )
    }

    @Test
    fun `candidate row copies the brand cart`() {
        val records = build(shownCandidate = BrandCandidate(brandCart = pickedBrandCart, priority = PICKED_TOUCHED_AT))

        assertThat(records.candidates.first()).isEqualTo(
            AbandonedBrandCartNudgeCandidateRecord(
                nudgeRequestId = NUDGE_REQUEST_ID,
                requestedAt = REQUESTED_AT,
                brandCartToken = pickedBrandCart.token!!,
                brandToken = pickedBrandToken.id,
                fulfilledByFaireBenefitsType = FULFILLED_BY_FAIRE_LAUNCH_BENEFITS.name,
                lastUpdatedByRetailerAt = Instant.ofEpochMilli(PICKED_TOUCHED_AT),
                lastItemAddedAt = Instant.ofEpochMilli(LAST_ITEM_ADDED_AT),
                nudgeAcknowledgedAt = Instant.ofEpochMilli(NUDGE_ACKNOWLEDGED_AT),
                promos = listOf(),
                pickedBy = listOf(PICKED_BY),
            ),
        )
    }

    @Test
    fun `faire source pick has no selected brand cart and labels each of its brand carts`() {
        val secondFaireSourceBrandCart = BrandCartFixture.create(
            lastUpdatedByRetailerAt = OTHER_TOUCHED_AT,
            fulfilledByFaireBenefitsType = FULFILLED_BY_FAIRE_LAUNCH_BENEFITS,
        )
        val nonFaireSourceBrandCart = BrandCartFixture.create(lastUpdatedByRetailerAt = OTHER_TOUCHED_AT)

        val records = build(
            brandCarts = listOf(pickedBrandCart, secondFaireSourceBrandCart, nonFaireSourceBrandCart),
            shownCandidate = FaireSourceCandidate(
                constituentCarts = listOf(pickedBrandCart, secondFaireSourceBrandCart),
                priority = PICKED_TOUCHED_AT,
            ),
        )

        assertThat(records.request.selectedType).isEqualTo(NudgeType.FAIRE_SOURCE)
        assertThat(records.request.selectedBrandCartToken).isNull()
        assertThat(records.request.candidateCount).isEqualTo(3)
        assertThat(records.candidates.associate { it.brandCartToken to it.pickedBy }).isEqualTo(
            mapOf(
                pickedBrandCart.token to listOf(PICKED_BY),
                secondFaireSourceBrandCart.token to listOf(PICKED_BY),
                nonFaireSourceBrandCart.token to listOf(),
            ),
        )
    }

    @Test
    fun `records every promo of a brand`() {
        val records = build(
            shownCandidate = BrandCandidate(brandCart = pickedBrandCart, priority = PICKED_TOUCHED_AT),
            brandPromoCollections = mapOf(
                pickedBrandToken to listOf(
                    BrandPromoCollection(
                        program = BrandPromoCollection.Program.BRAND_PROMOTION,
                        startAt = PROMO_STARTS_AT,
                        endAt = PROMO_ENDS_AT,
                        promos = listOf(
                            BrandPromo(discountBps = SMALLER_DISCOUNT_BPS),
                            BrandPromo(discountBps = LARGER_DISCOUNT_BPS),
                        ),
                    ),
                    BrandPromoCollection(),
                ),
            ),
        )

        assertThat(records.candidates.associate { it.brandCartToken to it.promos }).isEqualTo(
            mapOf(
                pickedBrandCart.token to listOf(
                    AbandonedBrandCartNudgePromo(
                        program = BrandPromoCollection.Program.BRAND_PROMOTION.name,
                        startedAt = Instant.ofEpochMilli(PROMO_STARTS_AT),
                        endsAt = Instant.ofEpochMilli(PROMO_ENDS_AT),
                        maxDiscountBps = LARGER_DISCOUNT_BPS,
                    ),
                    AbandonedBrandCartNudgePromo(
                        program = BrandPromoCollection.Program.PROGRAM_UNKNOWN.name,
                        startedAt = null,
                        endsAt = null,
                        maxDiscountBps = null,
                    ),
                ),
                otherBrandCart.token to listOf(),
            ),
        )
    }

    @Test
    fun `selected type and brand cart come from the shown cart, not the pick`() {
        val records = build(
            shownCandidate = BrandCandidate(brandCart = otherBrandCart, priority = OTHER_TOUCHED_AT),
            picks = mapOf(
                MOST_RECENTLY_TOUCHED_PROMO_24H_HEAD_START to BrandCandidate(
                    brandCart = pickedBrandCart,
                    priority = PICKED_TOUCHED_AT,
                ),
            ),
        )

        assertThat(records.request.selectedType).isEqualTo(NudgeType.BRAND)
        assertThat(records.request.selectedBrandCartToken).isEqualTo(otherBrandCart.token)
        assertThat(records.candidates.associate { it.brandCartToken to it.pickedBy }).isEqualTo(
            mapOf(
                pickedBrandCart.token to listOf(PICKED_BY),
                otherBrandCart.token to listOf(),
            ),
        )
    }

    @Test
    fun `labels one cart with both selections when their picks match`() {
        val pick = BrandCandidate(brandCart = pickedBrandCart, priority = PICKED_TOUCHED_AT)

        val records = build(
            shownCandidate = pick,
            picks = mapOf(MOST_RECENTLY_TOUCHED_PROMO_24H_HEAD_START to pick, TOUCHED_3_TO_14_DAYS_PROMO_FIRST to pick),
        )

        assertThat(records.candidates.associate { it.brandCartToken to it.pickedBy }).isEqualTo(
            mapOf(
                pickedBrandCart.token to listOf(PICKED_BY, TOUCHED_3_TO_14_DAYS_PROMO_FIRST.name),
                otherBrandCart.token to listOf(),
            ),
        )
    }

    @Test
    fun `labels each selection's cart when their picks differ`() {
        val pick = BrandCandidate(brandCart = pickedBrandCart, priority = PICKED_TOUCHED_AT)

        val records = build(
            shownCandidate = pick,
            picks = mapOf(
                TOUCHED_3_TO_14_DAYS_PROMO_FIRST to BrandCandidate(brandCart = otherBrandCart, priority = OTHER_TOUCHED_AT),
                MOST_RECENTLY_TOUCHED_PROMO_24H_HEAD_START to pick,
            ),
        )

        assertThat(records.candidates.associate { it.brandCartToken to it.pickedBy }).isEqualTo(
            mapOf(
                pickedBrandCart.token to listOf(PICKED_BY),
                otherBrandCart.token to listOf(TOUCHED_3_TO_14_DAYS_PROMO_FIRST.name),
            ),
        )
    }

    @Test
    fun `records that the nudge was not returned`() {
        val records = build(
            shownCandidate = BrandCandidate(brandCart = pickedBrandCart, priority = PICKED_TOUCHED_AT),
            nudgeReturned = false,
        )

        assertThat(records.request.nudgeReturned).isFalse()
    }

    private fun build(
        shownCandidate: Candidate,
        picks: Map<AbandonedBrandCartNudgeSelection, Candidate> = mapOf(MOST_RECENTLY_TOUCHED_PROMO_24H_HEAD_START to shownCandidate),
        brandCarts: List<BrandCart> = listOf(pickedBrandCart, otherBrandCart),
        brandPromoCollections: Map<Token<BRAND>, List<BrandPromoCollection>> = mapOf(),
        nudgeReturned: Boolean = true,
    ): AbandonedBrandCartNudgeLogRecords {
        return AbandonedBrandCartNudgeLogRecordsBuilder.build(
            input = AbandonedBrandCartNudgeLogInput(
                retailerToken = retailerToken,
                cartToken = cartToken,
                brandCarts = brandCarts,
                brandPromoCollections = brandPromoCollections,
                picks = picks,
                shownCandidate = shownCandidate,
                nudgeReturned = nudgeReturned,
                requestedAt = REQUESTED_AT,
            ),
            nudgeRequestId = NUDGE_REQUEST_ID,
        )
    }
}
