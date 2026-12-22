package com.faire.retailers.insider

import com.faire.carts.persistence.CrdbConstants
import com.faire.carts.persistence.DbRetailerTable
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.CaffeineProvider
import com.faire.core.env.Env
import com.faire.core.inject.typeLiteral
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.retailers.insider.MembershipEligibility.NOT_ELIGIBLE
import com.faire.yawn.project.YawnProjection
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.PessimisticLockException
import org.joda.money.CurrencyUnit
import java.time.Duration

private val logger = Logger.getLogger(ProductArea.CART)

@Singleton
@TagProductArea(ProductArea.INSIDER)
internal class CartAvailableMembershipDataLoader @Inject constructor(
    private val transactor: Transactor,
    private val env: Env,
    caffeineProvider: CaffeineProvider,
) : CoreInsiderEligibilityService.DataLoader {
    private val availableMembershipCache = caffeineProvider.getWithRedisCaching(
        expireAfter = Duration.ofDays(1),
        cacheName = "CartAvailableMembershipDataLoader.availableMembershipCache",
        keyTypeLiteral = typeLiteral(),
        valueTypeLiteral = typeLiteral(),
        batchLoadFunction = ::loadAvailableMemberships,
        maximumSize = 100_000L,
        serializerPerformanceMode = CacheSerializationPerformance.STANDARD,
        productArea = ProductArea.INSIDER,
    )

    override fun loadMembershipEligibilityForRetailer(retailerToken: Token<RETAILER>): MembershipEligibility {
        return availableMembershipCache[retailerToken]?.eligibility ?: NOT_ELIGIBLE
    }

    override fun loadCurrencyForRetailer(retailerToken: Token<RETAILER>): CurrencyUnit? {
        return availableMembershipCache[retailerToken]?.currency
    }

    override fun invalidateCaches(retailerToken: Token<RETAILER>) {
        availableMembershipCache.invalidate(retailerToken)
    }

    override fun invalidateCaches(retailerTokens: Collection<Token<RETAILER>>) {
        availableMembershipCache.invalidateAll(retailerTokens)
    }

    @YawnProjection
    data class TokenAndEligibilityAndCurrency(
        val token: Token<RETAILER>,
        val membershipEligibility: MembershipEligibility = NOT_ELIGIBLE,
        val isBlacklisted: Boolean = false,
        val isBankrupt: Boolean = false,
        val currency: CurrencyUnit,
    ) {
        fun toEligibilityAndCurrency(): EligibilityAndCurrency {
            val eligibility = if (isBlacklisted || isBankrupt) NOT_ELIGIBLE else membershipEligibility
            return EligibilityAndCurrency(eligibility = eligibility, currency = currency)
        }
    }

    @Suppress("DoNotUseNativeQueries", "MaxLineLength")
    private fun loadAvailableMemberships(keys: Set<Token<RETAILER>>): Map<Token<RETAILER>, EligibilityAndCurrency> {
        val memberships: Map<Token<RETAILER>, EligibilityAndCurrency>
        try {
            memberships = transactor.callReplicaReadOnly { session ->
                keys.chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE).flatMap { retailerTokens ->
                    session.createYawnProjectedCriteria(DbRetailerTable) { retailers ->
                        addIn(retailers.token, retailerTokens)
                        project(
                            CartAvailableMembershipDataLoader_TokenAndEligibilityAndCurrencyProjection.create(
                                token = retailers.token,
                                membershipEligibility = retailers.membershipEligibility,
                                isBlacklisted = retailers.blacklisted,
                                isBankrupt = retailers.bankrupted,
                                currency = retailers.currencyUnit,
                            ),
                        )
                    }
                        .set()
                        .map { projected ->
                            projected.token to projected.toEligibilityAndCurrency()
                        }
                }.toMap()
            }
        } catch (e: PessimisticLockException) {
            if (env.isSandbox) {
                transactor.callPrimaryReadOnly { session ->
                    val locks = session.hibernateSession()
                        .createNativeQuery("SELECT locks.range_id, locks.table_id, locks.database_name, locks.schema_name, locks.table_name, locks.index_name, locks.lock_key_pretty, Cast(locks.txn_id as varchar), locks.ts, locks.granted, locks.contended, Cast(locks.duration as varchar), txn.session_id, txn.start, txn.application_name, txn.num_stmts, txn.num_retries, txn.num_auto_retries FROM crdb_internal.cluster_locks AS locks LEFT JOIN crdb_internal.cluster_transactions AS txn ON locks.txn_id = txn.id;")
                        .list()
                    for ((i, lock) in locks.withIndex()) {
                        logger.error(
                            """
                  Cluster lock $i (in CSV format):
                  ${(lock as Array<Any?>).joinToString(";") { it.toString() }}
                            """.trimIndent(),
                        )
                    }

                    val queries = session.hibernateSession()
                        .createNativeQuery("SELECT locks.range_id, locks.table_id, locks.database_name, locks.schema_name, locks.table_name, locks.index_name, locks.lock_key_pretty, Cast(locks.txn_id as varchar), locks.ts, locks.granted, locks.contended, Cast(locks.duration as varchar), queries.session_id, queries.start, queries.query, queries.application_name FROM crdb_internal.cluster_locks AS locks LEFT JOIN crdb_internal.cluster_queries AS queries ON locks.txn_id = queries.txn_id;")
                        .list()
                    for ((i, query) in queries.withIndex()) {
                        logger.error(
                            """
                  Cluster query $i (in CSV format):
                  ${(query as Array<Any?>).joinToString(";") { it.toString() }}
                            """.trimIndent(),
                        )
                    }
                }
            }
            throw e
        }
        return memberships
    }
}
