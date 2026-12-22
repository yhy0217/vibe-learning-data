package com.faire.layout.sessions

import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.layout.persistence.DbRetailer
import com.faire.layout.persistence.RetailerQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScopedProvider
import java.util.Optional

@Singleton
internal class CurrentSessionInfoProvider @Inject constructor(
    private val transactor: Transactor,
    private val sessionDataProvider: SessionDataProvider,
) : ActionScopedProvider<Optional<CurrentSessionInfo>> {
    override fun get(): Optional<CurrentSessionInfo> {
        val sessionData = sessionDataProvider.get() ?: return Optional.empty()

        return Optional.of(fetchFromDb(sessionData))
    }

    // TODO(agith.y) Cache this
    private fun fetchFromDb(sessionData: SessionData): CurrentSessionInfo {
        return transactor.callPrimaryReadOnly { session ->
            val dbRetailer = sessionData.retailerToken?.let { retailerToken ->
                RetailerQueries.findByTokenOrNull(session, retailerToken)
            }

            when {
                dbRetailer != null -> RetailerSessionInfo.fromDbRetailer(session, dbRetailer)
                else -> LoggedOutSessionInfo
            }
        }
    }
}

internal fun RetailerSessionInfo.Companion.fromDbRetailer(
    session: ReadSession,
    dbRetailer: DbRetailer,
): RetailerSessionInfo {
    return RetailerSessionInfo(
        retailerToken = dbRetailer.token,
        name = dbRetailer.name,
        country = dbRetailer.country,
        bestAddressCountry = dbRetailer.bestAddressCountry,
        bestAddressState = dbRetailer.bestAddressState,
        bestAddressPostalCode = dbRetailer.bestAddressPostalCode,
        shippingCountry = dbRetailer.shippingCountry,
        firstOrderAt = dbRetailer.firstOrderAt,
        lastOrderAt = dbRetailer.lastOrderAt,
        firstOrderFreeShippingEnabled = dbRetailer.firstOrderFreeShippingEnabled,
        stateForInsider = dbRetailer.insiderExperimentState?.name,
        latestMembershipState = dbRetailer.latestMembershipState,
        latestMembershipVersion = dbRetailer.latestMembershipVersion,
        latestMembershipCreatedAt = dbRetailer.latestMembershipCreatedAt,
        latestMembershipToken = dbRetailer.latestMembershipToken,
        latestMembershipCurrentPeriodStartAt = dbRetailer.latestMembershipCurrentPeriodStartAt,
        latestMembershipCurrentPeriodEndAt = dbRetailer.latestMembershipCurrentPeriodEndAt,
        latestMembershipFreeShippingAll = dbRetailer.latestMembershipFreeShippingAll,
        hasActiveMembership = dbRetailer.isLatestMembershipActive,
        identityConfirmed = dbRetailer.identityConfirmed,
        emailAddress = dbRetailer.emailAddress?.emailAddress,
        currency = dbRetailer.currency,
        retailerCreatedAt = dbRetailer.createdAt,
        blacklisted = dbRetailer.blacklisted,
        isOnlineOnly = dbRetailer.isOnlineOnly(),
        isSocialSeller = dbRetailer.isSocialSeller,
        isReseller = dbRetailer.isReseller,
        businessType = dbRetailer.businessType,
        bankrupted = dbRetailer.bankrupted,
        blockedFromExclusivity = dbRetailer.blockedFromExclusivity,
        bestAddressH3Index = dbRetailer.bestAddressH3Index?.h3Index,
        ownerUserToken = dbRetailer.ownerUserToken,
        activeCartToken = dbRetailer.cartToken,
        bestAddressLatLong = null, // TODO(shawn): where can we get this?
        shippingStateOrProvince = dbRetailer.shippingStateOrProvince,
        shippingCity = dbRetailer.shippingCity,
    )
}
