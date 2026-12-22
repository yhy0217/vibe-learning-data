package com.faire.shop_integration.faire.brand.product_match

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.applyIfNotNull
import com.faire.common.filterIf
import com.faire.persistence.Id
import com.faire.persistence.QueryResultWithTotalCount
import com.faire.persistence.ReadSession
import com.faire.persistence.TypedCriteria
import com.faire.persistence.asTypedCriteria
import com.faire.persistence.createYawnCriteria
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.BrandProductOptionMatchSearchRequest.StateCategory
import com.faire.shop_integration.faire.brand.FaireBrandProductOptionQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import org.hibernate.criterion.MatchMode
import org.hibernate.criterion.Order
import org.hibernate.criterion.Restrictions

internal object BrandProductOptionMatchSearchQueries {
    private fun baseSimpleSearchCriteria(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        state: StateCategory?,
        includeDeletedOptions: Boolean,
        unlinkedIncludesIgnored: Boolean,
    ): EntityYawnQueryBuilder<DbBrandProductOptionMatch, DbBrandProductOptionMatchTableDefType> {
        return session.createYawnCriteria(DbBrandProductOptionMatchTable) { matches ->
            addEq(matches.brand_link.foreignKey, brandLinkId)
            addStateCategoryFilter(matches, state, includeDeletedOptions, unlinkedIncludesIgnored)
        }
    }

    private fun baseCompleteSearchCriteria(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        query: String?,
        state: StateCategory?,
        brandOrderToken: Token<BRAND_ORDER>?,
        includeDeletedOptions: Boolean,
        unlinkedIncludesIgnored: Boolean,
    ): TypedCriteria<DbBrandProductOptionMatch> {
        return baseSimpleSearchCriteria(
            session = session,
            brandLinkId = brandLinkId,
            state = state,
            includeDeletedOptions = includeDeletedOptions,
            unlinkedIncludesIgnored = unlinkedIncludesIgnored,
        )
            .asTypedCriteria()
            .defineAlias("faire_product_option", "option")
            .defineAlias("faire_product_option.product", "product")
            .addQueryCondition(query)
            .addBrandOrderFilter(session, brandOrderToken)
    }

    fun getPaginatedOptionMatches(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        query: String?,
        pageSize: Int,
        pageNumber: Int,
        state: StateCategory?,
        brandOrderToken: Token<BRAND_ORDER>?,
        includeDeletedOptions: Boolean = false,
        unlinkedIncludesIgnored: Boolean,
    ): QueryResultWithTotalCount<DbBrandProductOptionMatch> {
        return baseCompleteSearchCriteria(
            session = session,
            brandLinkId = brandLinkId,
            query = query,
            state = state,
            brandOrderToken = brandOrderToken,
            includeDeletedOptions = includeDeletedOptions,
            unlinkedIncludesIgnored = unlinkedIncludesIgnored,
        ).listWithTotalResults(
            pageNumber = pageNumber,
            pageSize = pageSize,
            orders = sortBy(),
            forceAnsiCompliance = false,
        )
    }

    private fun sortBy(): List<Order> {
        return listOf(
            Order.desc("match_status_sort_order"),
            Order.asc("product.name"),
            Order.asc("option.name"),
        )
    }

    fun getCountInAnyStateCategory(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
    ): Long {
        return baseSimpleSearchCriteria(
            session = session,
            brandLinkId = brandLinkId,
            state = null,
            includeDeletedOptions = false,
            unlinkedIncludesIgnored = false, // it does not matter this value, since state is null
        ).rowCount()
    }

    fun getCountsByRequestState(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        query: String?,
        brandOrderToken: Token<BRAND_ORDER>?,
        includeDeletedOptions: Boolean = false,
        unlinkedIncludesIgnored: Boolean,
    ): Map<StateCategory, Long> {
        return StateCategory.entries
            .asSequence()
            .filterIf(unlinkedIncludesIgnored) { it != StateCategory.IGNORED }
            .associateWith { state ->
                getCountByRequestState(
                    session = session,
                    brandLinkId = brandLinkId,
                    state = state,
                    query = query,
                    brandOrderToken = brandOrderToken,
                    includeDeletedOptions = includeDeletedOptions,
                    unlinkedIncludesIgnored = unlinkedIncludesIgnored,
                )
            }
    }

    private fun getCountByRequestState(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        state: StateCategory,
        query: String?,
        brandOrderToken: Token<BRAND_ORDER>?,
        includeDeletedOptions: Boolean,
        unlinkedIncludesIgnored: Boolean,
    ): Long {
        // We can avoid unnecessary joins on tables using baseSimpleSearchCriteria if query and brandOrderToken are null
        if (query == null && brandOrderToken == null) {
            return baseSimpleSearchCriteria(
                session = session,
                brandLinkId = brandLinkId,
                state = state,
                includeDeletedOptions = includeDeletedOptions,
                unlinkedIncludesIgnored = unlinkedIncludesIgnored,
            ).rowCount()
        }

        return baseCompleteSearchCriteria(
            session = session,
            brandLinkId = brandLinkId,
            query = query,
            state = state,
            brandOrderToken = brandOrderToken,
            includeDeletedOptions = includeDeletedOptions,
            unlinkedIncludesIgnored = unlinkedIncludesIgnored,
        ).rowCount()
    }
}

private fun DbBrandProductOptionMatchEntityQueryScope.addStateCategoryFilter(
    matches: DbBrandProductOptionMatchTableDefType,
    state: StateCategory?,
    includeDeletedOptions: Boolean,
    unlinkedIncludesIgnored: Boolean,
) {
    if (state == null) {
        // TODO: factor in includeDeletedOptions
        addNotIn(matches.match_status, MatchStatus.DELETED, MatchStatus.DELETED_FROM_FAIRE)
        return
    }

    addIn(
        matches.match_status,
        state.toMatchStatuses(unlinkedIncludesIgnored) +
            if (includeDeletedOptions) {
                listOf(MatchStatus.DELETED_FROM_FAIRE, MatchStatus.DELETED)
            } else {
                listOf()
            },
    )
}

private fun TypedCriteria<DbBrandProductOptionMatch>.addQueryCondition(
    query: String?,
): TypedCriteria<DbBrandProductOptionMatch> {
    return this.applyIfNotNull(query) { dbMatch ->
        addOr(
            Restrictions.like("option.name", dbMatch, MatchMode.ANYWHERE),
            Restrictions.like("option.sku", dbMatch, MatchMode.ANYWHERE),
            Restrictions.like("product.name", dbMatch, MatchMode.ANYWHERE),
        )
    }
}

private fun StateCategory.toMatchStatuses(
    unlinkedIncludesIgnored: Boolean,
): List<MatchStatus> {
    return if (unlinkedIncludesIgnored) {
        when (this) {
            StateCategory.LINKED -> listOf(MatchStatus.MATCHED)
            StateCategory.UNLINKED -> listOf(MatchStatus.UNMATCHED, MatchStatus.IGNORED)
            StateCategory.IGNORED ->
                throw IllegalStateException("cannot have `unlinkedIncludesIgnored` and `StateCategory.IGNORED`")
        }
    } else {
        listOf(
            when (this) {
                StateCategory.LINKED -> MatchStatus.MATCHED
                StateCategory.UNLINKED -> MatchStatus.UNMATCHED
                StateCategory.IGNORED -> MatchStatus.IGNORED
            },
        )
    }
}

private fun TypedCriteria<DbBrandProductOptionMatch>.addBrandOrderFilter(
    session: ReadSession,
    brandOrderToken: Token<BRAND_ORDER>?,
): TypedCriteria<DbBrandProductOptionMatch> {
    return this.applyIfNotNull(brandOrderToken) { orderToken ->
        val brandOrderOptionTokens = FaireBrandProductOptionQueries.findTokensByBrandOrderToken(session, orderToken)
        addIn("faireProductOptionToken", brandOrderOptionTokens)
    }
}
