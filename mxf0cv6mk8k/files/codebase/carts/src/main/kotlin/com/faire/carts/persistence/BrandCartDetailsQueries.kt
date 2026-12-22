package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART
import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.carts.BrandCart.State.ACTIVE
import com.faire.yawn.project.YawnProjection
import com.faire.yawn.query.YawnRestrictions
import org.joda.time.DateTime

internal object BrandCartDetailsQueries : EntityQueries<DbBrandCartDetails>(DbBrandCartDetails::class.java) {
    fun singleByToken(
        session: ReadSession,
        token: Token<BRAND_CART>,
    ): DbBrandCartDetails {
        return requireNotNull(singleOrNullByToken(session, token)) {
            "BrandCartDetails not found for token: $token"
        }
    }

    fun singleOrNullByToken(
        session: ReadSession,
        token: Token<BRAND_CART>,
    ): DbBrandCartDetails? {
        return session.createYawnCriteria(DbBrandCartDetailsTable) { details ->
            addEq(details.brandCartToken, token)
        }.uniqueResult()
    }

    fun listByTokens(
        session: ReadSession,
        tokens: Collection<Token<BRAND_CART>>,
    ): List<DbBrandCartDetails> {
        if (tokens.isEmpty()) return listOf()
        return session.createYawnCriteria(DbBrandCartDetailsTable) { details ->
            addIn(details.brandCartToken, tokens)
        }.list()
    }

    fun hasActiveTieredPromoForCart(
        session: ReadSession,
        cartToken: Token<CART>,
        now: DateTime,
    ): Boolean {
        return session.createYawnProjectedCriteria(DbBrandCartTable) { brandCarts ->
            addActiveTieredPromoCriteria(brandCarts = brandCarts, cartToken = cartToken, now = now)
            project(brandCarts.token)
        }.maxResults(1).list().isNotEmpty()
    }

    fun findActiveTieredPromoSummaries(
        session: ReadSession,
        cartToken: Token<CART>,
        now: DateTime,
    ): List<ActiveTieredPromoSummary> {
        return session.createYawnProjectedCriteria(DbBrandCartTable) { brandCarts ->
            val details = addActiveTieredPromoCriteria(brandCarts = brandCarts, cartToken = cartToken, now = now)

            orderDesc(brandCarts.lastUpdatedByRetailerAt)
            orderAsc(brandCarts.token)
            project(
                ActiveTieredPromoSummaryProjection.create(
                    brandToken = brandCarts.brandToken,
                    earliestPromoEndAt = details.earliestPromoEndAt,
                    latestPromoStartAt = details.latestPromoStartAt,
                ),
            )
        }.list()
    }

    private fun DbBrandCartProjectedQueryScope<*>.addActiveTieredPromoCriteria(
        brandCarts: DbBrandCartTableDef<DbBrandCart>,
        cartToken: Token<CART>,
        now: DateTime,
    ): DbBrandCartDetailsTableDef<DbBrandCart> {
        addEq(brandCarts.cartToken, cartToken)
        addIsNull(brandCarts.checkedOutAt)
        addEq(brandCarts.state, ACTIVE)
        addOr(
            YawnRestrictions.eq(brandCarts.hasPositiveQuantityItem, true),
            YawnRestrictions.eq(brandCarts.hasActiveRemovalResolution, true),
        )

        val details = join(brandCarts.brandCartDetails)
        addEq(details.cartToken, cartToken)
        addEq(details.hasActiveTieredPromo, true)
        addOr(
            YawnRestrictions.eq(details.hasOpenEndedPromo, true),
            YawnRestrictions.gt(details.latestPromoEndAt, now),
        )
        return details
    }
}

@YawnProjection
internal data class ActiveTieredPromoSummary(
    val brandToken: Token<BRAND>,
    val earliestPromoEndAt: DateTime? = null,
    val latestPromoStartAt: DateTime? = null,
)
