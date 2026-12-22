package com.faire.layout.persistence

import com.faire.address.FaireEncodedH3Index
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.common.filterNotNullValues
import com.faire.common.mapToSet
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.Retailer
import com.faire.users.AccountUserStatus
import com.faire.yawn.YawnDef
import com.faire.yawn.criteria.query.BaseYawnQueryScope
import com.faire.yawn.project.ProjectionLeaf
import com.faire.yawn.project.YawnProjections
import com.faire.yawn.project.YawnSingleValueProjection
import com.faire.yawn.query.YawnLockMode
import com.faire.yawn.query.YawnQueryCriterion
import com.faire.yawn.query.YawnRestrictions
import com.faire.yawn.query.YawnSubQueryRestrictions
import org.hibernate.criterion.MatchMode
import org.joda.time.DateTime

internal object RetailerQueries : EntityWithTokenQueries<DbRetailer, RETAILER>(DbRetailer::class.java) {
    private const val FIRST_ORDER_AT_SCAN_CHUNK_SIZE = 1000

    fun singleOrNullByTokenForUpdate(session: ReadSession, token: Token<RETAILER>): DbRetailer? {
        return session.createYawnCriteria(DbRetailerTable) { retailers ->
            addEq(retailers.token, token)
        }.setLockMode(YawnLockMode.PESSIMISTIC_WRITE)
            .uniqueResult()
    }

    fun getRetailerTokensByBestAddressPostalCodePrefix(
        session: ReadSession,
        postalCode: String,
    ): Set<Token<RETAILER>> {
        return session.createYawnProjectedCriteria(DbRetailerTable) { retailers ->
            addLike(retailers.bestAddressPostalCode, postalCode, MatchMode.START)
            project(retailers.token)
        }.set()
    }

    fun getRetailerWebsiteUrl(session: ReadSession, retailerToken: Token<RETAILER>): String? {
        return session.createYawnProjectedCriteria(DbRetailerTable) { retailers ->
            addEq(retailers.token, retailerToken)
            project(retailers.websiteUrl)
        }.uniqueResult()
    }

    fun getRetailerMatchedBusinessUrl(session: ReadSession, retailerToken: Token<RETAILER>): String? {
        return session.createYawnProjectedCriteria(DbRetailerTable) { retailers ->
            addEq(retailers.token, retailerToken)
            project(retailers.url)
        }.uniqueResult()
    }

    fun getOwnerUserToken(session: ReadSession, retailerToken: Token<RETAILER>): Token<USER>? {
        return session.createYawnProjectedCriteria(DbRetailerTable) { retailers ->
            addEq(retailers.token, retailerToken)
            project(retailers.ownerUserToken)
        }.uniqueResult()
    }

    /**
     * Stored best-address H3 cell per retailer. Retailers that have not replicated, and retailers whose best
     * address has no cell, are both absent from the map.
     */
    fun getBestAddressH3IndexesByTokens(
        session: ReadSession,
        retailerTokens: Set<Token<RETAILER>>,
    ): Map<Token<RETAILER>, FaireEncodedH3Index> {
        if (retailerTokens.isEmpty()) return mapOf()

        return retailerTokens.chunked(ReadSession.BATCH_FETCH_CHUNK_SIZE).flatMap { chunk ->
            session.createYawnProjectedCriteria(DbRetailerTable) { retailers ->
                addIn(retailers.token, chunk)
                addIsNotNull(retailers.bestAddressH3Index)
                project(
                    YawnProjections.pair(
                        retailers.token,
                        faireEncodedH3IndexProjection(retailers.bestAddressH3Index),
                    ),
                )
            }.list()
        }.toMap().filterNotNullValues()
    }

    fun getUserTokensBelongingToRetailer(session: ReadSession, retailerToken: Token<RETAILER>): Set<Token<USER>> {
        return session.createYawnProjectedCriteria(DbAccountUserTable) { accountUsers ->
            addEq(accountUsers.retailerToken, retailerToken)
            addEq(accountUsers.status, AccountUserStatus.ACTIVE)
            addIsNotNull(accountUsers.userToken)
            project(accountUsers.userToken)
        }.set().filterNotNullTo(mutableSetOf())
    }

    fun findOpeningSoonTokens(session: ReadSession, signedUpSince: DateTime): Set<Token<RETAILER>> {
        return session.createYawnProjectedCriteria(DbRetailerTable) { retailers ->
            addEq(retailers.reportedCreationTime, Retailer.ReportedCreationTime.OPENING_SOON)
            addGe(retailers.createdAt, signedUpSince)
            project(retailers.token)
        }.set()
    }

    fun filterOpeningSoon(
        session: ReadSession,
        retailerTokens: Collection<Token<RETAILER>>,
        signedUpSince: DateTime,
    ): Set<Token<RETAILER>> {
        return retailerTokens.chunked(ReadSession.BATCH_FETCH_CHUNK_SIZE).flatMapTo(mutableSetOf()) { chunk ->
            session.createYawnProjectedCriteria(DbRetailerTable) { retailers ->
                addIn(retailers.token, chunk)
                addEq(retailers.reportedCreationTime, Retailer.ReportedCreationTime.OPENING_SOON)
                addGe(retailers.createdAt, signedUpSince)
                project(retailers.token)
            }.list()
        }
    }

    fun filterCreatedSince(
        session: ReadSession,
        retailerTokens: Collection<Token<RETAILER>>,
        createdSince: DateTime,
    ): Set<Token<RETAILER>> {
        return retailerTokens.chunked(ReadSession.BATCH_FETCH_CHUNK_SIZE).flatMapTo(mutableSetOf()) { chunk ->
            session.createYawnProjectedCriteria(DbRetailerTable) { retailers ->
                addIn(retailers.token, chunk)
                addGe(retailers.createdAt, createdSince)
                project(retailers.token)
            }.list()
        }
    }

    fun findRetailerFirstOrderDatesAfter(
        session: ReadSession,
        after: Token<RETAILER>?,
    ): List<Pair<Token<RETAILER>, DateTime?>> {
        return session.createYawnProjectedCriteria(DbRetailerTable) { retailers ->
            after?.let { addGt(retailers.token, it) }
            orderAsc(retailers.token)
            project(YawnProjections.pair(retailers.token, retailers.firstOrderAt))
        }.maxResults(FIRST_ORDER_AT_SCAN_CHUNK_SIZE).list()
    }

    // Filters for retailers with a brand visit, product visit, or purchase since the given time.
    fun filterActiveSince(
        session: ReadSession,
        retailerTokens: Collection<Token<RETAILER>>,
        since: DateTime,
    ): Set<Token<RETAILER>> {
        if (retailerTokens.isEmpty()) return setOf()

        return retailerTokens.chunked(ReadSession.BATCH_FETCH_CHUNK_SIZE).flatMap { chunk ->
            session.createYawnProjectedCriteria(DbRetailerTable) { retailers ->
                addIn(retailers.token, chunk)
                add(isActiveSince(this, retailers, since))
                project(retailers.token)
            }.list()
        }.toSet()
    }

    fun isActiveSince(
        scope: BaseYawnQueryScope<DbRetailer, DbRetailer, *>,
        retailers: DbRetailerTableDefType,
        since: DateTime,
    ): YawnQueryCriterion<DbRetailer> {
        val recentBrandVisit = scope.createSubQuery(
            DbRetailerBrandVisitTable.forSubQuery(),
        ) { brandVisits ->
            addEq(brandVisits.cid.retailerToken, retailers.token)
            addGe(brandVisits.lastVisitedAt, since)
        }
        val recentProductVisit = scope.createSubQuery(
            DbRetailerProductVisitTable.forSubQuery(),
        ) { productVisits ->
            addEq(productVisits.retailerToken, retailers.token)
            addGe(productVisits.lastPerformedAt, since)
        }
        val recentPurchase = scope.createSubQuery(
            DbRetailerPurchasedProductTable.forSubQuery(),
        ) { purchases ->
            addEq(purchases.cid.retailerToken, retailers.token)
            addGe(purchases.sourceCreatedAt, since)
        }
        return YawnRestrictions.or(
            YawnSubQueryRestrictions.exists(recentBrandVisit),
            YawnSubQueryRestrictions.exists(recentProductVisit),
            YawnSubQueryRestrictions.exists(recentPurchase),
        )
    }

    fun getTokenAndLastOrderAtPairs(
        session: ReadSession,
        tokens: Collection<Token<RETAILER>>,
    ): Set<Pair<Token<RETAILER>, Long>> {
        if (tokens.isEmpty()) return setOf()
        return tokens.chunked(ReadSession.BATCH_FETCH_CHUNK_SIZE).flatMap { chunk ->
            session.createYawnProjectedCriteria(DbRetailerTable) { retailers ->
                addIn(retailers.token, chunk)
                addIsNotNull(retailers.lastOrderAt)
                project(YawnProjections.pair(retailers.token, retailers.lastOrderAt))
            }.list()
        }.mapToSet { it.first to it.second!!.millis }
    }
}

/**
 * Yawn projects a column by casting the row value to the column's declared type, which for a generic projection is
 * the boxed value class, so a value class over a [String] has to re-wrap the stored string itself.
 */
private fun <SOURCE : Any> faireEncodedH3IndexProjection(
    column: YawnDef<SOURCE, *>.YawnColumnDef<FaireEncodedH3Index?>,
): YawnSingleValueProjection<SOURCE, FaireEncodedH3Index?> {
    return YawnSingleValueProjection(ProjectionLeaf.Property(column)) { value ->
        (value as String?)?.let(::FaireEncodedH3Index)
    }
}
