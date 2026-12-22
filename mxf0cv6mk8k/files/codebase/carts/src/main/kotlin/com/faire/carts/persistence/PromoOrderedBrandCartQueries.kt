package com.faire.carts.persistence

import com.faire.carts.filter_sections.FilterArguments
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.carts.BrandCart.State
import com.faire.proto.carts.BrandCart.State.ACTIVE
import com.faire.proto.carts.BrandCart.State.SAVED_FOR_LATER
import com.faire.yawn.project.YawnProjection
import com.faire.yawn.query.YawnRestrictions
import org.hibernate.sql.JoinType
import org.joda.time.DateTime

internal object PromoOrderedBrandCartQueries {
    fun getEndingSoonBrandCartRows(
        session: ReadSession,
        cartToken: Token<CART>,
        hasFbfBenefits: Boolean?,
        includeAutoRemovedBrandCarts: Boolean,
        filterArguments: FilterArguments,
        now: DateTime,
        endingSoonCutoff: DateTime,
        cursor: Cursor?,
        maxResults: Int,
    ): List<PromoOrderedBrandCartRow> {
        return session.createYawnProjectedCriteria(DbBrandCartTable) { brandCarts ->
            with(BrandCartQueries) {
                getBrandCartBaseCriteria(
                    brandCarts = brandCarts,
                    cartToken = cartToken,
                    states = setOf(ACTIVE),
                    hasFbfBenefits = hasFbfBenefits,
                    collaboratorUserTokens = filterArguments.collaboratorUserTokens,
                    submittedForReview = filterArguments.submittedForReview,
                    query = filterArguments.query,
                    includeAutoRemovedBrandCarts = includeAutoRemovedBrandCarts,
                )
            }

            val details = join(brandCarts.brandCartDetails)
            addEq(details.cartToken, cartToken)
            addEq(details.hasActiveTieredPromo, true)
            addGt(details.earliestPromoEndAt, now)
            addLe(details.earliestPromoEndAt, endingSoonCutoff)
            if (filterArguments.onlyContainsSale) {
                addEq(details.containsSale, true)
            }

            val cursorTimestamp = cursor?.promoOrderTimestamp
            if (cursor != null && cursorTimestamp != null) {
                addOr(
                    YawnRestrictions.gt(details.earliestPromoEndAt, cursorTimestamp),
                    YawnRestrictions.and(
                        YawnRestrictions.eq(details.earliestPromoEndAt, cursorTimestamp),
                        YawnRestrictions.lt(brandCarts.lastUpdatedByRetailerAt, cursor.lastUpdatedByRetailerAt),
                    ),
                    YawnRestrictions.and(
                        YawnRestrictions.eq(details.earliestPromoEndAt, cursorTimestamp),
                        YawnRestrictions.eq(brandCarts.lastUpdatedByRetailerAt, cursor.lastUpdatedByRetailerAt),
                        YawnRestrictions.gt(brandCarts.token, cursor.token),
                    ),
                )
            }

            orderAsc(details.earliestPromoEndAt)
            orderDesc(brandCarts.lastUpdatedByRetailerAt)
            orderAsc(brandCarts.token)
            project(
                PromoOrderedBrandCartRowProjection.create(
                    token = brandCarts.token,
                    lastUpdatedByRetailerAt = brandCarts.lastUpdatedByRetailerAt,
                    state = brandCarts.state,
                    promoOrderTimestamp = details.earliestPromoEndAt,
                ),
            )
        }.distinct().maxResults(maxResults).list()
    }

    fun getNewPromoBrandCartRows(
        session: ReadSession,
        cartToken: Token<CART>,
        hasFbfBenefits: Boolean?,
        includeAutoRemovedBrandCarts: Boolean,
        filterArguments: FilterArguments,
        now: DateTime,
        endingSoonCutoff: DateTime,
        newPromoCutoff: DateTime,
        cursor: Cursor?,
        maxResults: Int,
    ): List<PromoOrderedBrandCartRow> {
        return session.createYawnProjectedCriteria(DbBrandCartTable) { brandCarts ->
            with(BrandCartQueries) {
                getBrandCartBaseCriteria(
                    brandCarts = brandCarts,
                    cartToken = cartToken,
                    states = setOf(ACTIVE),
                    hasFbfBenefits = hasFbfBenefits,
                    collaboratorUserTokens = filterArguments.collaboratorUserTokens,
                    submittedForReview = filterArguments.submittedForReview,
                    query = filterArguments.query,
                    includeAutoRemovedBrandCarts = includeAutoRemovedBrandCarts,
                )
            }

            val details = join(brandCarts.brandCartDetails)
            addEq(details.cartToken, cartToken)
            addEq(details.hasActiveTieredPromo, true)
            addOr(
                YawnRestrictions.eq(details.hasOpenEndedPromo, true),
                YawnRestrictions.gt(details.latestPromoEndAt, now),
            )
            addOr(
                YawnRestrictions.isNull(details.earliestPromoEndAt),
                YawnRestrictions.le(details.earliestPromoEndAt, now),
                YawnRestrictions.gt(details.earliestPromoEndAt, endingSoonCutoff),
            )
            addGe(details.latestPromoStartAt, newPromoCutoff)
            addLe(details.latestPromoStartAt, now)
            if (filterArguments.onlyContainsSale) {
                addEq(details.containsSale, true)
            }

            val cursorTimestamp = cursor?.promoOrderTimestamp
            if (cursor != null && cursorTimestamp != null) {
                addOr(
                    YawnRestrictions.lt(details.latestPromoStartAt, cursorTimestamp),
                    YawnRestrictions.and(
                        YawnRestrictions.eq(details.latestPromoStartAt, cursorTimestamp),
                        YawnRestrictions.lt(brandCarts.lastUpdatedByRetailerAt, cursor.lastUpdatedByRetailerAt),
                    ),
                    YawnRestrictions.and(
                        YawnRestrictions.eq(details.latestPromoStartAt, cursorTimestamp),
                        YawnRestrictions.eq(brandCarts.lastUpdatedByRetailerAt, cursor.lastUpdatedByRetailerAt),
                        YawnRestrictions.gt(brandCarts.token, cursor.token),
                    ),
                )
            }

            orderDesc(details.latestPromoStartAt)
            orderDesc(brandCarts.lastUpdatedByRetailerAt)
            orderAsc(brandCarts.token)
            project(
                PromoOrderedBrandCartRowProjection.create(
                    token = brandCarts.token,
                    lastUpdatedByRetailerAt = brandCarts.lastUpdatedByRetailerAt,
                    state = brandCarts.state,
                    promoOrderTimestamp = details.latestPromoStartAt,
                ),
            )
        }.distinct().maxResults(maxResults).list()
    }

    fun getRestPromoOrderedBrandCartRows(
        session: ReadSession,
        cartToken: Token<CART>,
        savedForLater: Boolean?,
        hasFbfBenefits: Boolean?,
        includeAutoRemovedBrandCarts: Boolean,
        filterArguments: FilterArguments,
        now: DateTime,
        endingSoonCutoff: DateTime,
        newPromoCutoff: DateTime,
        cursor: Cursor?,
        maxResults: Int,
    ): List<PromoOrderedBrandCartRow> {
        return session.createYawnProjectedCriteria(DbBrandCartTable) { brandCarts ->
            with(BrandCartQueries) {
                getBrandCartBaseCriteria(
                    brandCarts = brandCarts,
                    cartToken = cartToken,
                    states = when (savedForLater) {
                        null -> null
                        true -> setOf(SAVED_FOR_LATER)
                        false -> setOf(ACTIVE)
                    },
                    hasFbfBenefits = hasFbfBenefits,
                    collaboratorUserTokens = filterArguments.collaboratorUserTokens,
                    submittedForReview = filterArguments.submittedForReview,
                    query = filterArguments.query,
                    includeAutoRemovedBrandCarts = includeAutoRemovedBrandCarts,
                )
            }

            val joinType = if (filterArguments.onlyContainsSale) {
                JoinType.INNER_JOIN
            } else {
                JoinType.LEFT_OUTER_JOIN
            }
            val details = join(brandCarts.brandCartDetails, joinType)
            if (filterArguments.onlyContainsSale) {
                addEq(details.cartToken, cartToken)
                addEq(details.containsSale, true)
            }

            val notEndingSoon = YawnRestrictions.or(
                YawnRestrictions.isNull(details.earliestPromoEndAt),
                YawnRestrictions.le(details.earliestPromoEndAt, now),
                YawnRestrictions.gt(details.earliestPromoEndAt, endingSoonCutoff),
            )
            val noActivePromoEnd = YawnRestrictions.or(
                YawnRestrictions.isNull(details.latestPromoEndAt),
                YawnRestrictions.le(details.latestPromoEndAt, now),
            )
            val expiredPromo = YawnRestrictions.and(
                YawnRestrictions.eq(details.hasOpenEndedPromo, false),
                noActivePromoEnd,
            )
            val notNew = YawnRestrictions.or(
                expiredPromo,
                YawnRestrictions.isNull(details.latestPromoStartAt),
                YawnRestrictions.lt(details.latestPromoStartAt, newPromoCutoff),
                YawnRestrictions.gt(details.latestPromoStartAt, now),
            )
            val neitherEndingSoonNorNew = YawnRestrictions.and(notEndingSoon, notNew)
            addOr(
                YawnRestrictions.ne(brandCarts.state, ACTIVE),
                YawnRestrictions.isNull(details.brandCartToken),
                YawnRestrictions.eq(details.hasActiveTieredPromo, false),
                neitherEndingSoonNorNew,
            )

            if (cursor != null) {
                if (cursor.state != null) {
                    addOr(
                        YawnRestrictions.gt(brandCarts.state, cursor.state),
                        YawnRestrictions.and(
                            YawnRestrictions.eq(brandCarts.state, cursor.state),
                            YawnRestrictions.lt(brandCarts.lastUpdatedByRetailerAt, cursor.lastUpdatedByRetailerAt),
                        ),
                        YawnRestrictions.and(
                            YawnRestrictions.eq(brandCarts.state, cursor.state),
                            YawnRestrictions.eq(brandCarts.lastUpdatedByRetailerAt, cursor.lastUpdatedByRetailerAt),
                            YawnRestrictions.gt(brandCarts.token, cursor.token),
                        ),
                    )
                } else {
                    addOr(
                        YawnRestrictions.and(
                            YawnRestrictions.eq(brandCarts.lastUpdatedByRetailerAt, cursor.lastUpdatedByRetailerAt),
                            YawnRestrictions.gt(brandCarts.token, cursor.token),
                        ),
                        YawnRestrictions.lt(brandCarts.lastUpdatedByRetailerAt, cursor.lastUpdatedByRetailerAt),
                    )
                }
            }

            orderAsc(brandCarts.state)
            orderDesc(brandCarts.lastUpdatedByRetailerAt)
            orderAsc(brandCarts.token)
            project(
                BrandCartTokenAndLastUpdatedByRetailerAtProjection.create(
                    token = brandCarts.token,
                    lastUpdatedByRetailerAt = brandCarts.lastUpdatedByRetailerAt,
                    state = brandCarts.state,
                ),
            )
        }.distinct().maxResults(maxResults).list().map { row ->
            PromoOrderedBrandCartRow(
                token = row.token,
                lastUpdatedByRetailerAt = row.lastUpdatedByRetailerAt,
                state = row.state,
            )
        }
    }
}

@YawnProjection
internal data class PromoOrderedBrandCartRow(
    val token: Token<BRAND_CART>,
    val lastUpdatedByRetailerAt: DateTime,
    val state: State,
    val promoOrderTimestamp: DateTime? = null,
)
