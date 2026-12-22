package com.faire.carts.producers

import com.faire.carts.BrandCartDetails
import com.faire.carts.CartRetailerFixture
import com.faire.carts.TestCartsAppModule
import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.filter_sections.FilterArguments
import com.faire.carts.persistence.CartQueries
import com.faire.carts.persistence.DbBrandCart
import com.faire.carts.persistence.DbBrandCartCollaborator
import com.faire.carts.persistence.DbBrandCartDetails
import com.faire.carts.persistence.DbCart
import com.faire.carts.persistence.UserQueries
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.sessions.RetailerSessionInfo
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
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
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class PromoPrioritizedPaginatedBrandCartsProducerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var producer: PromoPrioritizedPaginatedBrandCartsProducer

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var getCartRequestValidator: ValidatedGetCartRequest.Validator

    @Inject
    private lateinit var dbBrandCartFactory: DbBrandCart.Factory

    @Inject
    private lateinit var dbBrandCartDetailsFactory: DbBrandCartDetails.Factory

    @Inject
    private lateinit var dbBrandCartCollaboratorFactory: DbBrandCartCollaborator.Factory

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun `paginates all matching carts in SQL 3-bucket promo order across pages`() {
        val now = clock.currentDateTime()
        val retailerUserTester = retailerUserTesterFactory.create()
        val cartToken = retailerUserTester.cartToken
        val recentRegularNoDetails = Token.generate<BRAND>()
        val olderEndingSoon1 = Token.generate<BRAND>()
        val olderEndingSoon3 = Token.generate<BRAND>()
        val olderNewPromoRecentStart = Token.generate<BRAND>()
        val olderNewPromoEarlierStart = Token.generate<BRAND>()
        val savedForLater = Token.generate<BRAND>()

        transactor.callPrimary { session ->
            val dbCart = findDbCart(session, cartToken)
            createBrandCart(session, dbCart, recentRegularNoDetails, updatedAt = now)
            createBrandCartWithDetails(
                session = session,
                dbCart = dbCart,
                brandToken = olderNewPromoEarlierStart,
                updatedAt = now.minusHours(1),
                containsSale = true,
                hasActiveTieredPromo = true,
                hasOpenEndedPromo = true,
                latestPromoStartAt = now.minusDays(4),
            )
            createBrandCartWithDetails(
                session = session,
                dbCart = dbCart,
                brandToken = olderNewPromoRecentStart,
                updatedAt = now.minusHours(2),
                containsSale = true,
                hasActiveTieredPromo = true,
                latestPromoEndAt = now.plusDays(20),
                earliestPromoEndAt = now.plusDays(20),
                latestPromoStartAt = now.minusDays(1),
            )
            createBrandCartWithDetails(
                session = session,
                dbCart = dbCart,
                brandToken = olderEndingSoon3,
                updatedAt = now.minusHours(3),
                containsSale = true,
                hasActiveTieredPromo = true,
                earliestPromoEndAt = now.plusDays(3),
                latestPromoEndAt = now.plusDays(3),
                latestPromoStartAt = now.minusDays(10),
            )
            createBrandCartWithDetails(
                session = session,
                dbCart = dbCart,
                brandToken = olderEndingSoon1,
                updatedAt = now.minusHours(4),
                containsSale = true,
                hasActiveTieredPromo = true,
                earliestPromoEndAt = now.plusDays(1),
                latestPromoEndAt = now.plusDays(1),
                latestPromoStartAt = now.minusDays(2),
            )
            createBrandCartWithDetails(
                session = session,
                dbCart = dbCart,
                brandToken = savedForLater,
                updatedAt = now.plusHours(1),
                savedForLater = true,
                containsSale = true,
                hasActiveTieredPromo = true,
                earliestPromoEndAt = now.plusHours(6),
                latestPromoEndAt = now.plusHours(6),
            )
        }

        val page1 = producer.produces(
            validatedGetCartRequest = paginatedRequest(retailerUserTester, maxResults = 2, cursor = null),
            filterArguments = FilterArguments(),
            isOnSaleCartPrioritizationEnabled = true,
        )
        assertThat(page1.brandCarts.map { it.brandCart!!.brandToken })
            .containsExactly(olderEndingSoon1.id, olderEndingSoon3.id)
        assertThat(page1.nextCursor).isNotNull()

        val page2 = producer.produces(
            validatedGetCartRequest = paginatedRequest(retailerUserTester, maxResults = 2, cursor = page1.nextCursor),
            filterArguments = FilterArguments(),
            isOnSaleCartPrioritizationEnabled = true,
        )
        assertThat(page2.brandCarts.map { it.brandCart!!.brandToken })
            .containsExactly(olderNewPromoRecentStart.id, olderNewPromoEarlierStart.id)
        assertThat(page2.nextCursor).isNotNull()

        val page3 = producer.produces(
            validatedGetCartRequest = paginatedRequest(retailerUserTester, maxResults = 2, cursor = page2.nextCursor),
            filterArguments = FilterArguments(),
            isOnSaleCartPrioritizationEnabled = true,
        )
        assertThat(page3.brandCarts.map { it.brandCart!!.brandToken })
            .containsExactly(recentRegularNoDetails.id, savedForLater.id)
        assertThat(page3.nextCursor).isNull()
    }

    @Test
    fun `onlyContainsSale filter matches contains_sale rows including product-only sales with default timing fields`() {
        val now = clock.currentDateTime()
        val retailerUserTester = retailerUserTesterFactory.create()
        val cartToken = retailerUserTester.cartToken
        val endingSoonBrand = Token.generate<BRAND>()
        val productOnlySaleBrand = Token.generate<BRAND>()
        val nonSaleBrand = Token.generate<BRAND>()

        transactor.callPrimary { session ->
            val dbCart = findDbCart(session, cartToken)
            createBrandCartWithDetails(
                session = session,
                dbCart = dbCart,
                brandToken = endingSoonBrand,
                updatedAt = now.minusHours(3),
                containsSale = true,
                hasActiveTieredPromo = true,
                earliestPromoEndAt = now.plusDays(2),
                latestPromoEndAt = now.plusDays(2),
            )
            createBrandCartWithDetails(
                session = session,
                dbCart = dbCart,
                brandToken = productOnlySaleBrand,
                updatedAt = now.minusHours(1),
                containsSale = true,
                hasActiveTieredPromo = false,
                hasOpenEndedPromo = false,
            )
            createBrandCartWithDetails(
                session = session,
                dbCart = dbCart,
                brandToken = nonSaleBrand,
                updatedAt = now.plusHours(1),
                containsSale = false,
            )
        }

        val result = producer.produces(
            validatedGetCartRequest = paginatedRequest(retailerUserTester, maxResults = 10, cursor = null),
            filterArguments = FilterArguments(onlyContainsSale = true),
            isOnSaleCartPrioritizationEnabled = true,
        )

        assertThat(result.brandCarts.map { it.brandCart!!.brandToken })
            .containsExactly(endingSoonBrand.id, productOnlySaleBrand.id)
        assertThat(result.nextCursor).isNull()
    }

    @Test
    fun `onlyContainsSale filter includes product-only sales and paginates across buckets on filtered fallback path`() {
        val now = clock.currentDateTime()
        val retailerUserTester = retailerUserTesterFactory.create()
        val cartToken = retailerUserTester.cartToken
        val endingSoonBrand = Token.generate<BRAND>()
        val productOnlySaleBrand = Token.generate<BRAND>()
        val nonSaleBrand = Token.generate<BRAND>()

        transactor.callPrimary { session ->
            val dbCart = findDbCart(session, cartToken)
            val dbUser = UserQueries.findByToken(session, retailerUserTester.userToken)!!
            val endingSoonCart = createBrandCartWithDetails(
                session = session,
                dbCart = dbCart,
                brandToken = endingSoonBrand,
                updatedAt = now.minusHours(3),
                containsSale = true,
                hasActiveTieredPromo = true,
                earliestPromoEndAt = now.plusDays(2),
                latestPromoEndAt = now.plusDays(2),
            )
            val productOnlySaleCart = createBrandCartWithDetails(
                session = session,
                dbCart = dbCart,
                brandToken = productOnlySaleBrand,
                updatedAt = now.minusHours(1),
                containsSale = true,
                hasActiveTieredPromo = false,
                hasOpenEndedPromo = false,
            )
            val nonSaleCart = createBrandCartWithDetails(
                session = session,
                dbCart = dbCart,
                brandToken = nonSaleBrand,
                updatedAt = now.plusHours(1),
                containsSale = false,
            )
            dbBrandCartCollaboratorFactory.create(session = session, user = dbUser, brandCart = endingSoonCart)
            dbBrandCartCollaboratorFactory.create(session = session, user = dbUser, brandCart = productOnlySaleCart)
            dbBrandCartCollaboratorFactory.create(session = session, user = dbUser, brandCart = nonSaleCart)
        }

        val filters = FilterArguments(
            onlyContainsSale = true,
            collaboratorUserTokens = listOf(retailerUserTester.userToken),
        )
        val page1 = producer.produces(
            validatedGetCartRequest = paginatedRequest(retailerUserTester, maxResults = 1, cursor = null),
            filterArguments = filters,
            isOnSaleCartPrioritizationEnabled = true,
        )
        assertThat(page1.brandCarts.map { it.brandCart!!.brandToken })
            .containsExactly(endingSoonBrand.id)
        assertThat(page1.nextCursor).isNotNull()

        val page2 = producer.produces(
            validatedGetCartRequest = paginatedRequest(retailerUserTester, maxResults = 1, cursor = page1.nextCursor),
            filterArguments = filters,
            isOnSaleCartPrioritizationEnabled = true,
        )
        assertThat(page2.brandCarts.map { it.brandCart!!.brandToken })
            .containsExactly(productOnlySaleBrand.id)
        assertThat(page2.nextCursor).isNull()
    }

    @Test
    fun `treats expired tiered promo as REST bucket when unfiltered`() {
        val now = clock.currentDateTime()
        val retailerUserTester = retailerUserTesterFactory.create()
        val cartToken = retailerUserTester.cartToken
        val expiredTieredBrand = Token.generate<BRAND>()
        val recentRegularBrand = Token.generate<BRAND>()

        transactor.callPrimary { session ->
            val dbCart = findDbCart(session, cartToken)
            createBrandCartWithDetails(
                session = session,
                dbCart = dbCart,
                brandToken = expiredTieredBrand,
                updatedAt = now.minusHours(5),
                containsSale = true,
                hasActiveTieredPromo = true,
                hasOpenEndedPromo = false,
                earliestPromoEndAt = now.minusMinutes(5),
                latestPromoEndAt = now.minusMinutes(5),
                latestPromoStartAt = now.minusDays(1),
            )
            createBrandCart(session, dbCart, recentRegularBrand, updatedAt = now)
        }

        val result = producer.produces(
            validatedGetCartRequest = paginatedRequest(retailerUserTester, maxResults = 10, cursor = null),
            filterArguments = FilterArguments(),
            isOnSaleCartPrioritizationEnabled = true,
        )

        assertThat(result.brandCarts.map { it.brandCart!!.brandToken })
            .containsExactly(recentRegularBrand.id, expiredTieredBrand.id)
    }

    @Test
    fun `places tiered promos outside the 7-day ending-soon and new windows in REST bucket`() {
        val now = clock.currentDateTime()
        val retailerUserTester = retailerUserTesterFactory.create()
        val cartToken = retailerUserTester.cartToken
        val exactEndingSoonBoundary = Token.generate<BRAND>()
        val exactNewBoundary = Token.generate<BRAND>()
        val recentRegular = Token.generate<BRAND>()
        val justOverEndingSoonWindow = Token.generate<BRAND>()
        val justOverNewWindow = Token.generate<BRAND>()

        transactor.callPrimary { session ->
            val dbCart = findDbCart(session, cartToken)
            createBrandCart(session, dbCart, recentRegular, updatedAt = now)
            createBrandCartWithDetails(
                session = session,
                dbCart = dbCart,
                brandToken = justOverEndingSoonWindow,
                updatedAt = now.minusHours(1),
                containsSale = true,
                hasActiveTieredPromo = true,
                earliestPromoEndAt = now.plusDays(7).plusMinutes(1),
                latestPromoEndAt = now.plusDays(7).plusMinutes(1),
                latestPromoStartAt = now.minusDays(10),
            )
            createBrandCartWithDetails(
                session = session,
                dbCart = dbCart,
                brandToken = justOverNewWindow,
                updatedAt = now.minusHours(2),
                containsSale = true,
                hasActiveTieredPromo = true,
                hasOpenEndedPromo = true,
                latestPromoStartAt = now.minusDays(7).minusMinutes(1),
            )
            createBrandCartWithDetails(
                session = session,
                dbCart = dbCart,
                brandToken = exactNewBoundary,
                updatedAt = now.minusHours(3),
                containsSale = true,
                hasActiveTieredPromo = true,
                hasOpenEndedPromo = true,
                latestPromoStartAt = now.minusDays(7),
            )
            createBrandCartWithDetails(
                session = session,
                dbCart = dbCart,
                brandToken = exactEndingSoonBoundary,
                updatedAt = now.minusHours(4),
                containsSale = true,
                hasActiveTieredPromo = true,
                earliestPromoEndAt = now.plusDays(7),
                latestPromoEndAt = now.plusDays(7),
                latestPromoStartAt = now.minusDays(10),
            )
        }

        val result = producer.produces(
            validatedGetCartRequest = paginatedRequest(retailerUserTester, maxResults = 10, cursor = null),
            filterArguments = FilterArguments(),
            isOnSaleCartPrioritizationEnabled = true,
        )

        assertThat(result.brandCarts.map { it.brandCart!!.brandToken })
            .containsExactly(
                exactEndingSoonBoundary.id,
                exactNewBoundary.id,
                recentRegular.id,
                justOverEndingSoonWindow.id,
                justOverNewWindow.id,
            )
    }

    @Test
    fun `delegates to default recency ordering when experiment is disabled`() {
        val now = clock.currentDateTime()
        val retailerUserTester = retailerUserTesterFactory.create()
        val cartToken = retailerUserTester.cartToken
        val recentRegular = Token.generate<BRAND>()
        val olderEndingSoon = Token.generate<BRAND>()

        transactor.callPrimary { session ->
            val dbCart = findDbCart(session, cartToken)
            createBrandCart(session, dbCart, recentRegular, updatedAt = now)
            createBrandCartWithDetails(
                session = session,
                dbCart = dbCart,
                brandToken = olderEndingSoon,
                updatedAt = now.minusHours(4),
                containsSale = true,
                hasActiveTieredPromo = true,
                earliestPromoEndAt = now.plusDays(1),
                latestPromoEndAt = now.plusDays(1),
            )
        }

        val result = producer.produces(
            validatedGetCartRequest = paginatedRequest(retailerUserTester, maxResults = 10, cursor = null),
            filterArguments = FilterArguments(),
            isOnSaleCartPrioritizationEnabled = false,
        )

        assertThat(result.brandCarts.map { it.brandCart!!.brandToken })
            .containsExactly(recentRegular.id, olderEndingSoon.id)
    }

    @Test
    fun `delegates to default ordering for saved-for-later requests`() {
        val now = clock.currentDateTime()
        val retailerUserTester = retailerUserTesterFactory.create()
        val cartToken = retailerUserTester.cartToken
        val recentSaved = Token.generate<BRAND>()
        val olderSavedEndingSoon = Token.generate<BRAND>()

        transactor.callPrimary { session ->
            val dbCart = findDbCart(session, cartToken)
            createBrandCart(session, dbCart, recentSaved, updatedAt = now, savedForLater = true)
            createBrandCartWithDetails(
                session = session,
                dbCart = dbCart,
                brandToken = olderSavedEndingSoon,
                updatedAt = now.minusHours(4),
                savedForLater = true,
                containsSale = true,
                hasActiveTieredPromo = true,
                earliestPromoEndAt = now.plusDays(1),
                latestPromoEndAt = now.plusDays(1),
            )
        }

        val result = producer.produces(
            validatedGetCartRequest = paginatedRequest(
                retailerUserTester = retailerUserTester,
                maxResults = 10,
                cursor = null,
            ),
            filterArguments = FilterArguments(onlySavedForLater = true),
            isOnSaleCartPrioritizationEnabled = true,
        )

        assertThat(result.brandCarts.map { it.brandCart!!.brandToken })
            .containsExactly(recentSaved.id, olderSavedEndingSoon.id)
    }

    @Test
    fun `stateless keyset pagination reflects live bucket transitions when clock advances between pages`() {
        val now = clock.currentDateTime()
        val retailerUserTester = retailerUserTesterFactory.create()
        val cartToken = retailerUserTester.cartToken
        val newThenRestBrand = Token.generate<BRAND>()
        val restThenEndingSoonBrand = Token.generate<BRAND>()
        val steadyRestBrand = Token.generate<BRAND>()

        transactor.callPrimary { session ->
            val dbCart = findDbCart(session, cartToken)
            createBrandCartWithDetails(
                session = session,
                dbCart = dbCart,
                brandToken = newThenRestBrand,
                updatedAt = now.minusHours(1),
                containsSale = true,
                hasActiveTieredPromo = true,
                hasOpenEndedPromo = true,
                latestPromoStartAt = now.minusDays(6),
            )
            createBrandCartWithDetails(
                session = session,
                dbCart = dbCart,
                brandToken = restThenEndingSoonBrand,
                updatedAt = now.minusHours(3),
                containsSale = true,
                hasActiveTieredPromo = true,
                earliestPromoEndAt = now.plusDays(8),
                latestPromoEndAt = now.plusDays(8),
                latestPromoStartAt = now.minusDays(10),
            )
            createBrandCart(session, dbCart, steadyRestBrand, updatedAt = now.minusHours(2))
        }

        val page1 = producer.produces(
            validatedGetCartRequest = paginatedRequest(retailerUserTester, maxResults = 1, cursor = null),
            filterArguments = FilterArguments(),
            isOnSaleCartPrioritizationEnabled = true,
        )
        assertThat(page1.brandCarts.map { it.brandCart!!.brandToken })
            .containsExactly(newThenRestBrand.id)
        assertThat(page1.nextCursor).isNotNull()

        clock.advance(2, TimeUnit.DAYS)

        val page2 = producer.produces(
            validatedGetCartRequest = paginatedRequest(retailerUserTester, maxResults = 10, cursor = page1.nextCursor),
            filterArguments = FilterArguments(),
            isOnSaleCartPrioritizationEnabled = true,
        )
        assertThat(page2.brandCarts.map { it.brandCart!!.brandToken })
            .containsExactly(newThenRestBrand.id, steadyRestBrand.id)
        assertThat(page2.nextCursor).isNull()
    }

    private fun paginatedRequest(
        retailerUserTester: RetailerUserTester,
        maxResults: Int,
        cursor: String?,
    ): ValidatedGetCartRequest {
        val cartRetailer = CartRetailerFixture.create(
            token = retailerUserTester.retailerToken,
            cartToken = retailerUserTester.cartToken,
        )
        return getCartRequestValidator.validatePaginatedBrandCartsRequest(
            retailerSessionInfo = RetailerSessionInfo(retailer = cartRetailer),
            filterBrandCartsByKeys = null,
            cursor = cursor,
            maxResults = maxResults,
            query = null,
        )!!
    }

    private fun findDbCart(session: WriteSession, cartToken: Token<CART>): DbCart =
        CartQueries.findByToken(session, cartToken)!!

    private fun createBrandCart(
        session: WriteSession,
        dbCart: DbCart,
        brandToken: Token<BRAND>,
        updatedAt: DateTime,
        savedForLater: Boolean = false,
    ): DbBrandCart {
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
        return brandCart
    }

    private fun createBrandCartWithDetails(
        session: WriteSession,
        dbCart: DbCart,
        brandToken: Token<BRAND>,
        updatedAt: DateTime,
        savedForLater: Boolean = false,
        containsSale: Boolean = false,
        hasActiveTieredPromo: Boolean = false,
        hasOpenEndedPromo: Boolean = false,
        earliestPromoEndAt: DateTime? = null,
        latestPromoEndAt: DateTime? = null,
        latestPromoStartAt: DateTime? = null,
    ): DbBrandCart {
        val brandCart = createBrandCart(session, dbCart, brandToken, updatedAt, savedForLater)
        dbBrandCartDetailsFactory.create(
            session = session,
            brandCartDetails = BrandCartDetails(
                brandCartToken = brandCart.token,
                cartToken = dbCart.token,
                brandToken = brandToken,
                containsSale = containsSale,
                hasActiveTieredPromo = hasActiveTieredPromo,
                hasOpenEndedPromo = hasOpenEndedPromo,
                earliestPromoEndAt = earliestPromoEndAt,
                latestPromoEndAt = latestPromoEndAt,
                latestPromoStartAt = latestPromoStartAt,
                lastComputedAt = updatedAt,
            ),
        )
        return brandCart
    }
}
