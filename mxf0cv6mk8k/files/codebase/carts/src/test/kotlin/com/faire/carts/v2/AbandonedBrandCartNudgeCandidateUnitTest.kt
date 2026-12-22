package com.faire.carts.v2

import com.faire.api.isIllegalArgumentException
import com.faire.api.isInstanceOf
import com.faire.carts.v2.AbandonedBrandCartNudgeCandidates.PROMOTION_BRAND_MILLISECOND_ADDITION
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toDateTime
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.carts.BrandCart
import com.faire.proto.data.BrandPromoCollection
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

private val REQUESTED_AT = Instant.ofEpochMilli(1_790_000_000_000L)

@TagProductArea(ProductArea.CART)
internal class AbandonedBrandCartNudgeCandidateUnitTest {

    @Test
    fun `higher priority candidate wins`() {
        val lowerPriorityBrandToken = Token.generate<BRAND>()
        val higherPriorityBrandToken = Token.generate<BRAND>()
        val candidates = listOf(
            AbandonedBrandCartNudgeCandidates.brandCandidate(
                brandCart(brandToken = lowerPriorityBrandToken.id, lastUpdatedByRetailerAt = 100L),
                brandPromoCollections = mapOf(),
            ),
            AbandonedBrandCartNudgeCandidates.brandCandidate(
                brandCart(brandToken = higherPriorityBrandToken.id, lastUpdatedByRetailerAt = 200L),
                brandPromoCollections = mapOf(),
            ),
        )
        val winner = AbandonedBrandCartNudgeCandidates.mostRecentlyTouchedPromo24hHeadStart(candidates)

        assertThat(winner).isInstanceOf<BrandCandidate>()
        assertThat((winner as BrandCandidate).brandCart.brandToken).isEqualTo(higherPriorityBrandToken.id)
    }

    @Test
    fun `promo boost increases brand candidate priority`() {
        val brandToken = Token.generate<BRAND>()
        val boostedPriority = AbandonedBrandCartNudgeCandidates.brandCartPriority(
            brandCart = brandCart(brandToken = brandToken.id, lastUpdatedByRetailerAt = 100L),
            brandPromoCollections = mapOf(brandToken to listOf(BrandPromoCollection())),
        )
        val unboostedPriority = AbandonedBrandCartNudgeCandidates.brandCartPriority(
            brandCart = brandCart(brandToken = brandToken.id, lastUpdatedByRetailerAt = 100L),
            brandPromoCollections = mapOf(),
        )

        assertThat(boostedPriority).isEqualTo(100L + PROMOTION_BRAND_MILLISECOND_ADDITION)
        assertThat(unboostedPriority).isEqualTo(100L)
    }

    @Test
    fun `faire source candidate wins exact priority tie with brand candidate`() {
        val brandToken = Token.generate<BRAND>()
        val faireSourceBrandToken1 = Token.generate<BRAND>()
        val faireSourceBrandToken2 = Token.generate<BRAND>()
        val brandCart = brandCart(brandToken = brandToken.id, lastUpdatedByRetailerAt = 200L)
        val candidates = listOf(
            AbandonedBrandCartNudgeCandidates.brandCandidate(brandCart, brandPromoCollections = mapOf()),
            AbandonedBrandCartNudgeCandidates.faireSourceCandidate(
                listOf(
                    brandCart(brandToken = faireSourceBrandToken1.id, lastUpdatedByRetailerAt = 150L),
                    brandCart(brandToken = faireSourceBrandToken2.id, lastUpdatedByRetailerAt = 200L),
                ),
            ),
        )
        val winner = AbandonedBrandCartNudgeCandidates.mostRecentlyTouchedPromo24hHeadStart(candidates)

        assertThat(winner).isInstanceOf<FaireSourceCandidate>()
    }

    @Test
    fun `faire source candidate priority is max constituent lastUpdatedByRetailerAt`() {
        val brandToken1 = Token.generate<BRAND>()
        val brandToken2 = Token.generate<BRAND>()
        val brandToken3 = Token.generate<BRAND>()
        val candidate = AbandonedBrandCartNudgeCandidates.faireSourceCandidate(
            listOf(
                brandCart(brandToken = brandToken1.id, lastUpdatedByRetailerAt = 100L),
                brandCart(brandToken = brandToken2.id, lastUpdatedByRetailerAt = 250L),
                brandCart(brandToken = brandToken3.id, lastUpdatedByRetailerAt = 200L),
            ),
        )

        assertThat(candidate.priority).isEqualTo(250L)
    }

    @Test
    fun `faire source candidate requires at least two constituent carts`() {
        val brandToken = Token.generate<BRAND>()
        assertThatThrownBy {
            AbandonedBrandCartNudgeCandidates.faireSourceCandidate(
                listOf(brandCart(brandToken = brandToken.id, lastUpdatedByRetailerAt = 100L)),
            )
        }.isIllegalArgumentException()
    }

    @Test
    fun `faire source candidate is not blocked when no dismissal row exists`() {
        assertThat(
            AbandonedBrandCartNudgeCandidates.isDismissalAtOrAfterCartTouch(dismissedAt = null, faireSourceLastUpdatedByRetailerAt = 200L),
        ).isFalse()
    }

    @Test
    fun `faire source candidate is not blocked when constituent cart was touched after dismissal`() {
        assertThat(
            AbandonedBrandCartNudgeCandidates.isDismissalAtOrAfterCartTouch(
                dismissedAt = 100L.toDateTime(),
                faireSourceLastUpdatedByRetailerAt = 200L,
            ),
        ).isFalse()
    }

    @Test
    fun `faire source candidate is blocked when dismissed at constituent cart touch time`() {
        assertThat(
            AbandonedBrandCartNudgeCandidates.isDismissalAtOrAfterCartTouch(
                dismissedAt = 200L.toDateTime(),
                faireSourceLastUpdatedByRetailerAt = 200L,
            ),
        ).isTrue()
    }

    @Test
    fun `faire source candidate is blocked when dismissed after constituent cart was last touched`() {
        assertThat(
            AbandonedBrandCartNudgeCandidates.isDismissalAtOrAfterCartTouch(
                dismissedAt = 300L.toDateTime(),
                faireSourceLastUpdatedByRetailerAt = 200L,
            ),
        ).isTrue()
    }

    @Test
    fun `promo brand candidate beats more recently updated non-promo brand within boost window`() {
        val promoBrandToken = Token.generate<BRAND>()
        val nonPromoBrandToken = Token.generate<BRAND>()
        val promoBrandCart = brandCart(brandToken = promoBrandToken.id, lastUpdatedByRetailerAt = 100L)
        val nonPromoBrandCart = brandCart(brandToken = nonPromoBrandToken.id, lastUpdatedByRetailerAt = 200L)
        val candidates = listOf(
            AbandonedBrandCartNudgeCandidates.brandCandidate(
                promoBrandCart,
                brandPromoCollections = mapOf(promoBrandToken to listOf(BrandPromoCollection())),
            ),
            AbandonedBrandCartNudgeCandidates.brandCandidate(nonPromoBrandCart, brandPromoCollections = mapOf()),
        )
        val winner = AbandonedBrandCartNudgeCandidates.mostRecentlyTouchedPromo24hHeadStart(candidates)

        assertThat(winner).isInstanceOf<BrandCandidate>()
        assertThat((winner as BrandCandidate).brandCart.brandToken).isEqualTo(promoBrandToken.id)
    }

    @Test
    fun `non-promo brand candidate wins when updated after promo boost window elapsed`() {
        val promoBrandToken = Token.generate<BRAND>()
        val nonPromoBrandToken = Token.generate<BRAND>()
        val promoBrandCart = brandCart(brandToken = promoBrandToken.id, lastUpdatedByRetailerAt = 100L)
        val nonPromoBrandCart = brandCart(
            brandToken = nonPromoBrandToken.id,
            lastUpdatedByRetailerAt = 100L + PROMOTION_BRAND_MILLISECOND_ADDITION + 1,
        )
        val candidates = listOf(
            AbandonedBrandCartNudgeCandidates.brandCandidate(
                promoBrandCart,
                brandPromoCollections = mapOf(promoBrandToken to listOf(BrandPromoCollection())),
            ),
            AbandonedBrandCartNudgeCandidates.brandCandidate(nonPromoBrandCart, brandPromoCollections = mapOf()),
        )
        val winner = AbandonedBrandCartNudgeCandidates.mostRecentlyTouchedPromo24hHeadStart(candidates)

        assertThat((winner as BrandCandidate).brandCart.brandToken).isEqualTo(nonPromoBrandToken.id)
    }

    @Test
    fun `touched 3 to 14 days picks a cart touched 5 days ago over one touched 1 day ago`() {
        val oneDayAgo = brandCandidate(touchedAt = touchedAgo(Duration.ofDays(1)))
        val fiveDaysAgo = brandCandidate(touchedAt = touchedAgo(Duration.ofDays(5)))

        assertThat(touched3To14DaysPromoFirst(listOf(oneDayAgo, fiveDaysAgo))).isEqualTo(fiveDaysAgo)
    }

    @Test
    fun `touched 3 to 14 days includes a cart touched exactly 14 days ago`() {
        val oneDayAgo = brandCandidate(touchedAt = touchedAgo(Duration.ofDays(1)))
        val fourteenDaysAgo = brandCandidate(touchedAt = touchedAgo(Duration.ofDays(14)))

        assertThat(touched3To14DaysPromoFirst(listOf(oneDayAgo, fourteenDaysAgo))).isEqualTo(fourteenDaysAgo)
    }

    @Test
    fun `touched 3 to 14 days excludes a cart touched just over 14 days ago`() {
        val oneDayAgo = brandCandidate(touchedAt = touchedAgo(Duration.ofDays(1)))
        val overFourteenDaysAgo = brandCandidate(touchedAt = touchedAgo(Duration.ofDays(14).plusMillis(1)))

        assertThat(touched3To14DaysPromoFirst(listOf(oneDayAgo, overFourteenDaysAgo))).isEqualTo(oneDayAgo)
    }

    @Test
    fun `touched 3 to 14 days includes a cart touched just over 3 days ago`() {
        val oneDayAgo = brandCandidate(touchedAt = touchedAgo(Duration.ofDays(1)))
        val overThreeDaysAgo = brandCandidate(touchedAt = touchedAgo(Duration.ofDays(3).plusMillis(1)))

        assertThat(touched3To14DaysPromoFirst(listOf(oneDayAgo, overThreeDaysAgo))).isEqualTo(overThreeDaysAgo)
    }

    @Test
    fun `touched 3 to 14 days excludes a cart touched exactly 3 days ago`() {
        val oneDayAgo = brandCandidate(touchedAt = touchedAgo(Duration.ofDays(1)))
        val threeDaysAgo = brandCandidate(touchedAt = touchedAgo(Duration.ofDays(3)))

        assertThat(touched3To14DaysPromoFirst(listOf(oneDayAgo, threeDaysAgo))).isEqualTo(oneDayAgo)
    }

    @Test
    fun `touched 3 to 14 days ranks a promo started after the touch over an older promo over no promo`() {
        val noPromoTouchedAt = touchedAgo(Duration.ofDays(4))
        val olderPromoTouchedAt = touchedAgo(Duration.ofDays(5))
        val newPromoTouchedAt = touchedAgo(Duration.ofDays(6))
        val noPromo = brandCandidate(touchedAt = noPromoTouchedAt)
        val olderPromo = brandCandidate(touchedAt = olderPromoTouchedAt)
        val newPromo = brandCandidate(touchedAt = newPromoTouchedAt)
        val brandPromoCollections = mapOf(
            olderPromo.brandToken() to listOf(BrandPromoCollection(startAt = olderPromoTouchedAt - 1)),
            newPromo.brandToken() to listOf(BrandPromoCollection(startAt = newPromoTouchedAt + 1)),
        )

        assertThat(touched3To14DaysPromoFirst(listOf(noPromo, olderPromo, newPromo), brandPromoCollections))
            .isEqualTo(newPromo)
        assertThat(touched3To14DaysPromoFirst(listOf(noPromo, olderPromo), brandPromoCollections))
            .isEqualTo(olderPromo)
    }

    @Test
    fun `touched 3 to 14 days counts a promo with no start as any promo only`() {
        val noPromo = brandCandidate(touchedAt = touchedAgo(Duration.ofDays(4)))
        val noStartPromo = brandCandidate(touchedAt = touchedAgo(Duration.ofDays(5)))
        val newPromoTouchedAt = touchedAgo(Duration.ofDays(6))
        val newPromo = brandCandidate(touchedAt = newPromoTouchedAt)
        val brandPromoCollections = mapOf(
            noStartPromo.brandToken() to listOf(BrandPromoCollection(startAt = null)),
            newPromo.brandToken() to listOf(BrandPromoCollection(startAt = newPromoTouchedAt + 1)),
        )

        assertThat(touched3To14DaysPromoFirst(listOf(noPromo, noStartPromo, newPromo), brandPromoCollections))
            .isEqualTo(newPromo)
        assertThat(touched3To14DaysPromoFirst(listOf(noPromo, noStartPromo), brandPromoCollections))
            .isEqualTo(noStartPromo)
    }

    @Test
    fun `touched 3 to 14 days breaks a promo tie with the most recently touched cart`() {
        val fourDaysAgo = brandCandidate(touchedAt = touchedAgo(Duration.ofDays(4)))
        val fiveDaysAgo = brandCandidate(touchedAt = touchedAgo(Duration.ofDays(5)))
        val brandPromoCollections = mapOf(
            fourDaysAgo.brandToken() to listOf(BrandPromoCollection()),
            fiveDaysAgo.brandToken() to listOf(BrandPromoCollection()),
        )

        assertThat(touched3To14DaysPromoFirst(listOf(fiveDaysAgo, fourDaysAgo), brandPromoCollections))
            .isEqualTo(fourDaysAgo)
    }

    @Test
    fun `touched 3 to 14 days gives a full tie to faire source`() {
        val touchedAt = touchedAgo(Duration.ofDays(5))
        val brand = brandCandidate(touchedAt = touchedAt)
        val faireSource = AbandonedBrandCartNudgeCandidates.faireSourceCandidate(
            listOf(
                brandCart(brandToken = Token.generate<BRAND>().id, lastUpdatedByRetailerAt = touchedAt - 1),
                brandCart(brandToken = Token.generate<BRAND>().id, lastUpdatedByRetailerAt = touchedAt),
            ),
        )

        assertThat(touched3To14DaysPromoFirst(listOf(brand, faireSource))).isEqualTo(faireSource)
    }

    @Test
    fun `touched 3 to 14 days never counts faire source as a promo cart`() {
        val faireSourceBrandToken = Token.generate<BRAND>()
        val faireSource = AbandonedBrandCartNudgeCandidates.faireSourceCandidate(
            listOf(
                brandCart(brandToken = faireSourceBrandToken.id, lastUpdatedByRetailerAt = touchedAgo(Duration.ofDays(5))),
                brandCart(brandToken = Token.generate<BRAND>().id, lastUpdatedByRetailerAt = touchedAgo(Duration.ofDays(4))),
            ),
        )
        val promo = brandCandidate(touchedAt = touchedAgo(Duration.ofDays(6)))
        val brandPromoCollections = mapOf(
            faireSourceBrandToken to listOf(BrandPromoCollection()),
            promo.brandToken() to listOf(BrandPromoCollection()),
        )

        assertThat(touched3To14DaysPromoFirst(listOf(faireSource, promo), brandPromoCollections)).isEqualTo(promo)
    }

    @Test
    fun `touched 3 to 14 days falls back to the most recently touched pick when no cart is in the window`() {
        val brandToken = Token.generate<BRAND>()
        val brandPromoCollections = mapOf(brandToken to listOf(BrandPromoCollection()))
        val promo = AbandonedBrandCartNudgeCandidates.brandCandidate(
            brandCart(brandToken = brandToken.id, lastUpdatedByRetailerAt = touchedAgo(Duration.ofHours(30))),
            brandPromoCollections = brandPromoCollections,
        )
        val noPromo = brandCandidate(touchedAt = touchedAgo(Duration.ofHours(12)))
        val candidates = listOf(noPromo, promo)

        assertThat(touched3To14DaysPromoFirst(candidates, brandPromoCollections))
            .isEqualTo(AbandonedBrandCartNudgeCandidates.mostRecentlyTouchedPromo24hHeadStart(candidates))
            .isEqualTo(promo)
    }

    private fun touched3To14DaysPromoFirst(
        candidates: List<Candidate>,
        brandPromoCollections: Map<Token<BRAND>, List<BrandPromoCollection>> = mapOf(),
    ): Candidate {
        return AbandonedBrandCartNudgeCandidates.touched3To14DaysPromoFirst(
            candidates = candidates,
            brandPromoCollections = brandPromoCollections,
            requestedAt = REQUESTED_AT,
        )
    }

    private fun touchedAgo(age: Duration): Long = REQUESTED_AT.minus(age).toEpochMilli()

    private fun brandCandidate(touchedAt: Long): BrandCandidate {
        return BrandCandidate(
            brandCart = brandCart(brandToken = Token.generate<BRAND>().id, lastUpdatedByRetailerAt = touchedAt),
            priority = touchedAt,
        )
    }

    private fun BrandCandidate.brandToken(): Token<BRAND> = brandCart.brandToken!!.toToken()

    private fun brandCart(
        brandToken: String,
        lastUpdatedByRetailerAt: Long,
    ): BrandCart {
        return BrandCart(
            brandToken = brandToken,
            lastUpdatedByRetailerAt = lastUpdatedByRetailerAt,
        )
    }
}
