package com.faire.carts.producers

import com.faire.brand.promos.CartPromoStatus
import com.faire.brand.promos.PromoStatus
import com.faire.carts.BrandCartDetails
import com.faire.carts.CartRetailerFixture
import com.faire.carts.TestCartsAppModule
import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.persistence.CartQueries
import com.faire.carts.persistence.DbBrandCart
import com.faire.carts.persistence.DbBrandCartDetails
import com.faire.carts.persistence.DbCart
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.sessions.RetailerSessionInfo
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.proto.data.FulfilledByFaireStatusType
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class ActiveCartPromoStatusesProducerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var producer: ActiveCartPromoStatusesProducer

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var getCartRequestValidator: ValidatedGetCartRequest.Validator

    @Inject
    private lateinit var dbBrandCartFactory: DbBrandCart.Factory

    @Inject
    private lateinit var dbBrandCartDetailsFactory: DbBrandCartDetails.Factory

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun `returns empty when experiment is disabled`() {
        val retailerUserTester = retailerUserTesterFactory.create()

        val result = producer.produces(
            validatedGetCartRequest = paginatedRequest(retailerUserTester),
            isOnSaleCartPrioritizationEnabled = false,
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `returns active tiered promo statuses in cart recency order and excludes expired and saved-for-later`() {
        val now = clock.currentDateTime()
        val retailerUserTester = retailerUserTesterFactory.create()
        val cartToken = retailerUserTester.cartToken
        val recentNewBrand = Token.generate<BRAND>()
        val olderEndingSoonBrand = Token.generate<BRAND>()
        val expiredBrand = Token.generate<BRAND>()
        val savedForLaterBrand = Token.generate<BRAND>()

        transactor.callPrimary { session ->
            val dbCart = CartQueries.findByToken(session, cartToken)!!
            seedCart(
                session = session,
                dbCart = dbCart,
                brandToken = recentNewBrand,
                updatedAt = now,
                hasActiveTieredPromo = true,
                hasOpenEndedPromo = true,
                latestPromoStartAt = now.minusDays(2),
            )
            seedCart(
                session = session,
                dbCart = dbCart,
                brandToken = olderEndingSoonBrand,
                updatedAt = now.minusHours(3),
                hasActiveTieredPromo = true,
                earliestPromoEndAt = now.plusDays(2),
                latestPromoEndAt = now.plusDays(2),
                latestPromoStartAt = now.minusDays(1),
            )
            seedCart(
                session = session,
                dbCart = dbCart,
                brandToken = expiredBrand,
                updatedAt = now.plusHours(1),
                hasActiveTieredPromo = true,
                hasOpenEndedPromo = false,
                earliestPromoEndAt = now.minusHours(1),
                latestPromoEndAt = now.minusHours(1),
                latestPromoStartAt = now.minusDays(2),
            )
            seedCart(
                session = session,
                dbCart = dbCart,
                brandToken = savedForLaterBrand,
                updatedAt = now.plusHours(2),
                savedForLater = true,
                hasActiveTieredPromo = true,
                earliestPromoEndAt = now.plusDays(1),
                latestPromoEndAt = now.plusDays(1),
            )
        }

        val result = producer.produces(
            validatedGetCartRequest = paginatedRequest(retailerUserTester),
            isOnSaleCartPrioritizationEnabled = true,
        )

        assertThat(result).containsExactly(
            ActiveCartPromoEntry(
                brandToken = recentNewBrand,
                promoStatus = CartPromoStatus(
                    status = PromoStatus.NEW,
                    saleStartedAtMillis = now.minusDays(2).millis,
                ),
            ),
            ActiveCartPromoEntry(
                brandToken = olderEndingSoonBrand,
                promoStatus = CartPromoStatus(
                    status = PromoStatus.ENDING_SOON,
                    daysLeft = 2,
                ),
                earliestPromoEndAtMillis = now.plusDays(2).millis,
            ),
        )
    }

    @Test
    fun `short-circuits and returns empty list on paginated follow-up pages`() {
        val now = clock.currentDateTime()
        val retailerUserTester = retailerUserTesterFactory.create()

        transactor.callPrimary { session ->
            val dbCart = CartQueries.findByToken(session, retailerUserTester.cartToken)!!
            seedCart(
                session = session,
                dbCart = dbCart,
                brandToken = Token.generate(),
                updatedAt = now,
                hasActiveTieredPromo = true,
                earliestPromoEndAt = now.plusDays(2),
                latestPromoEndAt = now.plusDays(2),
            )
        }

        val entries = producer.produces(
            validatedGetCartRequest = paginatedRequest(retailerUserTester, cursor = "page-2-cursor"),
            isOnSaleCartPrioritizationEnabled = true,
        )

        assertThat(entries).isEmpty()
    }

    private fun paginatedRequest(
        retailerUserTester: RetailerUserTester,
        cursor: String? = null,
    ): ValidatedGetCartRequest {
        val cartRetailer = CartRetailerFixture.create(
            token = retailerUserTester.retailerToken,
            cartToken = retailerUserTester.cartToken,
        )
        return getCartRequestValidator.validatePaginatedBrandCartsRequest(
            retailerSessionInfo = RetailerSessionInfo(retailer = cartRetailer),
            filterBrandCartsByKeys = null,
            cursor = cursor,
            maxResults = 10,
            query = null,
        )!!
    }

    private fun seedCart(
        session: WriteSession,
        dbCart: DbCart,
        brandToken: Token<BRAND>,
        updatedAt: DateTime,
        savedForLater: Boolean = false,
        hasActiveTieredPromo: Boolean = false,
        hasOpenEndedPromo: Boolean = false,
        earliestPromoEndAt: DateTime? = null,
        latestPromoEndAt: DateTime? = null,
        latestPromoStartAt: DateTime? = null,
    ) {
        val brandCart = dbBrandCartFactory.create(
            session = session,
            token = Token.generate(),
            dbCart = dbCart,
            brandToken = brandToken,
            savedForLater = savedForLater,
            fulfilledByFaireStatus = FulfilledByFaireStatusType.entries.first(),
        )
        brandCart.hasPositiveQuantityItem = true
        brandCart.lastUpdatedByRetailerAt = updatedAt
        dbBrandCartDetailsFactory.create(
            session = session,
            brandCartDetails = BrandCartDetails(
                brandCartToken = brandCart.token,
                cartToken = dbCart.token,
                brandToken = brandToken,
                containsSale = hasActiveTieredPromo,
                hasActiveTieredPromo = hasActiveTieredPromo,
                hasOpenEndedPromo = hasOpenEndedPromo,
                earliestPromoEndAt = earliestPromoEndAt,
                latestPromoEndAt = latestPromoEndAt,
                latestPromoStartAt = latestPromoStartAt,
                lastComputedAt = updatedAt,
            ),
        )
    }
}
