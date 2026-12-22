package com.faire.retailers

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.CaffeineProvider
import com.faire.core.inject.typeLiteral
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbRetailerTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.retailers.insider.CoreInsiderEligibilityService
import com.faire.retailers.insider.EligibilityAndCurrency
import com.faire.retailers.insider.MembershipEligibility
import com.faire.yawn.project.YawnProjection
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit
import java.time.Duration

@Singleton
@TagProductArea(ProductArea.INSIDER)
internal class LayoutAvailableMembershipDataLoader @Inject internal constructor(
    private val transactor: Transactor,
    caffeineProvider: CaffeineProvider,
) : CoreInsiderEligibilityService.DataLoader {
    private val availableMembershipCache = caffeineProvider.getWithRedisCaching(
        expireAfter = Duration.ofDays(1),
        cacheName = "LayoutAvailableMembershipDataLoader.availableMembershipCache",
        keyTypeLiteral = typeLiteral(),
        valueTypeLiteral = typeLiteral(),
        batchLoadFunction = ::loadAvailableMemberships,
        maximumSize = 100_000L,
        serializerPerformanceMode = CacheSerializationPerformance.STANDARD,
        productArea = ProductArea.INSIDER,
    )

    override fun loadMembershipEligibilityForRetailer(retailerToken: Token<RETAILER>): MembershipEligibility {
        return availableMembershipCache[retailerToken]?.eligibility ?: MembershipEligibility.NOT_ELIGIBLE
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

    private fun loadAvailableMemberships(keys: Set<Token<RETAILER>>): Map<Token<RETAILER>, EligibilityAndCurrency> {
        return transactor.callPrimaryReadOnly { session ->
            val result: MutableMap<Token<RETAILER>, EligibilityAndCurrency> = mutableMapOf()
            keys.chunked(100) { retailerTokens ->
                result += session.createYawnProjectedCriteria(DbRetailerTable) { dbRetailers ->
                    addIn(dbRetailers.token, retailerTokens)
                    project(
                        LayoutAvailableMembershipDataLoader_TokenAndEligibilityProjection.create(
                            token = dbRetailers.token,
                            membershipEligibility = dbRetailers.membershipEligibility,
                            isBlacklisted = dbRetailers.blacklisted,
                            currency = dbRetailers.currency,
                        ),
                    )
                }
                    .set()
                    .associate { projected ->
                        projected.token to projected.toEligibilityAndCurrency()
                    }
            }
            result
        }
    }

    @YawnProjection
    data class TokenAndEligibility(
        val token: Token<RETAILER>,
        val membershipEligibility: MembershipEligibility = MembershipEligibility.NOT_ELIGIBLE,
        val isBlacklisted: Boolean = false,
        val currency: CurrencyUnit,
    ) {
        fun toEligibilityAndCurrency(): EligibilityAndCurrency {
            val eligibility = if (isBlacklisted) MembershipEligibility.NOT_ELIGIBLE else membershipEligibility
            return EligibilityAndCurrency(eligibility = eligibility, currency = currency)
        }
    }
}
