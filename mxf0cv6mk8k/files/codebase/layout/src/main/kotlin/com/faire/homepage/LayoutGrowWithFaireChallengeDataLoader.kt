package com.faire.homepage

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.WireCache
import com.faire.core.grow_with_faire.CoreGrowWithFaireChallengeService.DataLoader
import com.faire.core.grow_with_faire.CoreGrowWithFaireChallengeService.DataLoader.RetailerSpendDetails
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbRetailer.Companion.getRetailer
import com.faire.layout.persistence.DbRetailerTable
import com.faire.orders.brand_orders.CoreBrandOrderSetting.HOLIDAY_SPEND_CHALLENGE_START_DATE
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.Membership
import com.faire.proto.data.MembershipBenefit
import com.faire.proto.data.Retailer
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

@Singleton
@TagProductArea(ProductArea.GROW_WITH_FAIRE)
internal class LayoutGrowWithFaireChallengeDataLoader @Inject constructor(
    private val transactor: Transactor,
    private val wireCache: WireCache,
    private val settings: Settings,
) : DataLoader {

    override fun getRetailer(retailerToken: Token<RETAILER>): Retailer {
        val layoutRetailer = wireCache.getRetailer(retailerToken)
            ?: error("Retailer $retailerToken not found in wire cache")
        return Retailer(
            token = retailerToken.id,
            memberships = listOfNotNull(
                layoutRetailer.latestMembershipState?.let { state ->
                    Membership(
                        // toLeanMembership() asserts non-null on token/active/currentPeriodStartAt/
                        // currentPeriodEndAt/createdAt, but only `state` reaches getInsiderMembershipState().
                        // token/currentPeriodStartAt/currentPeriodEndAt/createdAt are not in LayoutRetailer.
                        token = "0".repeat(32),
                        type = Membership.Type.SELECT,
                        state = state,
                        active = layoutRetailer.isLatestMembershipActive ?: false,
                        membershipVersion = layoutRetailer.latestMembershipVersion,
                        currentPeriodStartAt = 0L,
                        currentPeriodEndAt = 0L,
                        createdAt = 0L,
                        membershipBenefit = if (layoutRetailer.latestMembershipFreeShippingAll == true) {
                            MembershipBenefit(
                                localFreeShippingType = MembershipBenefit.LocalFreeShippingType.LOCAL_FREE_SHIPPING_ALL,
                                xbFreeShippingType = MembershipBenefit.XBFreeShippingType.XB_FREE_SHIPPING_ALL,
                            )
                        } else {
                            null
                        },
                    )
                },
            ),
        )
    }

    override fun getRetailerSpendDetails(retailerToken: Token<RETAILER>): RetailerSpendDetails? {
        val startAt = settings.get(HOLIDAY_SPEND_CHALLENGE_START_DATE)
        val queryResult = transactor.callReplicaReadOnly { session ->
            LayoutGrowWithFaireEnrolmentQueries.getRetailerSpendDetails(
                session = session,
                retailerToken = retailerToken,
                challengePeriodStart = startAt,
            )
        } ?: return null

        return RetailerSpendDetails(
            currentSpendMinor = queryResult.currentSpendMinor,
            targetSpendMinor = queryResult.targetSpendMinor,
            lastUpdate = queryResult.lastUpdate,
        )
    }

    override fun getRetailerCurrency(retailerToken: Token<RETAILER>): CurrencyUnit {
        return transactor.callReplicaReadOnly { session ->
            session.createYawnProjectedCriteria(DbRetailerTable) { retailer ->
                addEq(retailer.token, retailerToken)
                project(retailer.currency)
            }.uniqueResult()
        }!!
    }
}
