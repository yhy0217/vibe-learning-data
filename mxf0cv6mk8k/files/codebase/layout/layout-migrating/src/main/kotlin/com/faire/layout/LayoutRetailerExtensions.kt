package com.faire.layout

import com.faire.address.AddressUtils
import com.faire.address.Country
import com.faire.address.LegacyStateOrProvince
import com.faire.core.protos.getLatestMembership
import com.faire.core.protos.hasFreeShippingOnEverything
import com.faire.layout.retailers.hasActiveInsiderMembership
import com.faire.layout.retailers.isFaireEmployeeRetailer
import com.faire.proto.data.Address
import com.faire.proto.data.Membership
import com.faire.proto.data.Membership.Type.SELECT
import com.faire.proto.data.MembershipBenefit
import com.faire.proto.data.MembershipBenefit.LocalFreeShippingType.LOCAL_FREE_SHIPPING_ALL
import com.faire.proto.data.MembershipBenefit.XBFreeShippingType.XB_FREE_SHIPPING_ALL
import com.faire.proto.data.Retailer
import com.faire.proto.layout.LayoutRetailer
import com.faire.retailers.BusinessTypes

fun LayoutRetailer.Companion.fromRetailer(retailer: Retailer): LayoutRetailer {
    // This retrieves retailer default address and falls back to shipping address
    val bestAddress = AddressUtils.bestLocation(retailer)

    // Use bestAddress, then fallback to retailer country if null (better than nothing)
    val country = bestAddress?.country?.let { Country.from(it) }
        ?: Country.fromIsoCode(retailer.country)

    // Use retailer default location state/province, fallback to shipping address stateOrProvince (new),
    // then fallback to shipping address state (legacy)
    // TODO(victoria): fix LayoutRetailer to be a stateOrProvince field as LegacyStateOrProvince will be null for non-nam.
    val state = bestAddress?.stateOrProvince?.let { LegacyStateOrProvince.from(it) }
        ?: bestAddress?.state?.let { LegacyStateOrProvince.from(it) }

    val latestMembership = retailer.memberships.getLatestMembership()

    return LayoutRetailer(
        token = retailer.token,
        name = retailer.name,
        countryCode = retailer.country,
        stateForInsider = retailer.insiderExperimentState,
        latestMembershipVersion = latestMembership?.membershipVersion,
        latestMembershipState = latestMembership?.state,
        latestMembershipCreatedAtMillis = latestMembership?.createdAt,
        latestMembershipToken = latestMembership?.token,
        latestMembershipCurrentPeriodStartAtMillis = latestMembership?.currentPeriodStartAt,
        latestMembershipCurrentPeriodEndAtMillis = latestMembership?.currentPeriodEndAt,
        latestMembershipFreeShippingAll = latestMembership?.hasFreeShippingOnEverything() == true,
        isLatestMembershipActive = latestMembership?.active == true,
        bestAddressCountryCode = country?.name,
        bestAddressStateCode = state?.name,
        bestAddressPostalCode = bestAddress?.postalCode,
        bestAddressLatitude = bestAddress?.latitude ?: retailer.defaultShippingAddress?.latitude,
        bestAddressLongitude = bestAddress?.longitude ?: retailer.defaultShippingAddress?.longitude,
        identityConfirmed = retailer.identityConfirmed == true,
        createdAtMillis = retailer.createdAt,
        firstOrderAtMillis = retailer.firstOrderAt,
        lastOrderedAtMillis = retailer.lastOrderAt,
        firstOrderFreeShippingEnabled = retailer.firstOrderFreeShippingEnabled == true,
        currencyCode = retailer.currency,
        emailAddress = retailer.emailAddress,
        blacklisted = retailer.blacklisted == true,
        isOnlineOnly = BusinessTypes.isOnlineOnly(retailer.businessType) || retailer.socialSeller == true,
        businessType = retailer.businessType,
        bankrupted = retailer.bankrupted == true,
        blockedFromExclusivity = retailer.blockedFromExclusivity == true,
        bestAddressH3Index = AddressUtils.bestExclusivityLocation(retailer)?.h3IndexCell,
        isSocialSeller = retailer.socialSeller == true,
        isReseller = retailer.isReseller,
        ownerUserToken = retailer.ownerUserToken,
        activeCartToken = retailer.activeCartToken,
        shippingCountryCode = retailer.defaultShippingAddress?.country,
        shippingStateOrProvince = retailer.defaultShippingAddress?.stateOrProvince?.name,
        shippingCity = retailer.defaultShippingAddress?.city,
    )
}

/**
 * Reconstructs a [Retailer] from the Layout-replicated [LayoutRetailer], the inverse of
 * [LayoutRetailer.Companion.fromRetailer].
 *
 * ## Parity contract
 *
 * The reference is `DbRetailer.toWire`'s output. Every `Retailer` field that the replica cannot source is listed
 * below; everything else round-trips. `paymentTermData`, `multiUserState`, `salesTaxNumber`, `posLinked` and
 * `netTerms` are absent from the replica entirely, so callers needing them must read the retailer directly.
 *
 * ### Address reconstruction
 *
 * The replica stores only the *winner* of `AddressUtils.bestLocation`, flattened onto `bestAddress*`, and cannot
 * tell whether it came from `Retailer.address` or `Retailer.defaultShippingAddress`.
 * `AddressUtils.bestGeoLocation` prefers `address` when its `postalCode` is set and otherwise falls through to
 * `defaultShippingAddress`, so the reconstructed address is written to **both** slots, except that
 * `defaultShippingAddress.country` comes from the replicated `shippingCountryCode` when it is set. That makes
 * `bestLocation`/`bestGeoLocation`/`bestExclusivityLocation` return the replicated best address whether or not a
 * postal code was replicated, which is the only choice that preserves the precedence without knowing the origin
 * slot. `address1` and `name` are absent from the replica and stay null. The replicated `shippingCity` and
 * `shippingStateOrProvince` are not written back, since doing so would change the state and city `bestLocation` returns
 * whenever the shipping slot wins.
 *
 * ### Membership
 *
 * [LayoutRetailer] carries only the latest membership, so at most one [Membership] is reconstructed. `active` is
 * derived via [hasActiveInsiderMembership], the state-based definition every other Layout caller already uses,
 * rather than the newer replicated `isLatestMembershipActive` column. The replicated column is arguably closer to
 * the monolith's `Membership.active`, but switching would change behaviour for existing callers of this mapping.
 *
 * `token`, `currentPeriodStartAt` and `currentPeriodEndAt` MUST stay mapped. `Membership.toLeanMembership()` — the
 * only route to `Retailer.leanInsiderMemberships()`, and so to every Insider standing and trial check — non-null
 * asserts all three, so an unmapped field throws for every retailer holding a membership rather than degrading.
 * `currentPeriodEndAt` is also the value the remaining-trial-day count is computed from, so there is nothing to
 * approximate it with.
 *
 * The reconstructed membership is always typed `SELECT`. [LayoutRetailer] replicates no membership type, and the
 * writer records whichever membership `List<Membership>.getLatestMembership()` selected without filtering by type,
 * so this relies on the invariant that every retailer membership is `SELECT`. It holds today: the only other type,
 * `ELEVATE`, is deprecated, no code path writes it, and the production `memberships` table held no `ELEVATE` rows
 * when this was checked for EVA-888 (September 2026). If a new non-`SELECT` type is ever written, this label
 * would make `Retailer.hasActiveInsiderMembership()` and `leanInsiderMemberships()` treat that membership as
 * Insider, since the `type == SELECT` half of both checks is always satisfied here. The fix then is to replicate
 * the type onto [LayoutRetailer], not to re-select on the writer side, which would change
 * `RetailerEvent.latestMembership` for every consumer, and not to filter in individual Layout consumers.
 *
 * `channel` is deliberately not replicated. `leanInsiderMemberships()` uses it only to drop canceled
 * `AUTOMATIC_FREE_TRIAL` memberships, and `getLatestMembership()` already excludes those on both branches — a
 * `CANCELED` membership cannot satisfy the current-state branch, and the fallback branch filters them explicitly —
 * so the replicated membership is never one the channel filter would have removed.
 *
 * ### Fields left null
 *
 *  - `postalCode` — the monolith populates this from the retailer's own column, which is not replicated. Filling
 *    it from `bestAddressPostalCode` would substitute a different field, so it is left null rather than approximated.
 *  - `onlineOnly` — replicable from `isOnlineOnly`, but the proto field is deprecated, so it is not written.
 *
 * ### First-order free shipping
 *
 * `firstOrderFreeShippingEnabled` and `firstOrderAt` MUST stay mapped. `FirstOrderFreeShippingRule` reads
 * `firstOrderFreeShippingEnabled && firstOrderAt == null`, so it treats an unset field as a legitimate value
 * rather than as missing data: leaving either unmapped silently answers "not eligible" for every retailer
 * instead of failing. A runtime guard cannot catch that, because a null `firstOrderAt` is exactly the value
 * that makes a retailer eligible and so is indistinguishable from an unreplicated one. The only defence is the
 * mapping here plus the round-trip assertions over [LayoutRetailer].
 */
fun LayoutRetailer.toRetailerProto(): Retailer {
    val bestAddress = toBestAddress()

    return Retailer(
        token = token,
        name = name,
        country = countryCode,
        currency = currencyCode,
        insiderExperimentState = stateForInsider,
        memberships = toMemberships(),
        identityConfirmed = identityConfirmed,
        createdAt = createdAtMillis,
        lastOrderAt = lastOrderedAtMillis,
        emailAddress = emailAddress,
        blacklisted = blacklisted,
        socialSeller = isSocialSeller,
        isReseller = isReseller,
        isFaireEmployeeRetailer = isFaireEmployeeRetailer(),
        ownerUserToken = ownerUserToken,
        activeCartToken = activeCartToken,
        address = bestAddress,
        defaultShippingAddress = bestAddress?.let { it.copy(country = shippingCountryCode ?: it.country) },
        postalCode = null,
        firstOrderFreeShippingEnabled = firstOrderFreeShippingEnabled,
        firstOrderAt = firstOrderAtMillis,
        businessCategory = toBusinessCategory(),
        bankrupted = bankrupted,
        blockedFromExclusivity = blockedFromExclusivity,
    )
}

private fun LayoutRetailer.toBusinessCategory(): Retailer.BusinessCategory {
    return when {
        BusinessTypes.isBrickAndMortar(businessType) -> Retailer.BusinessCategory.BRICK_AND_MORTAR
        BusinessTypes.isOnlineOnly(businessType) -> Retailer.BusinessCategory.ONLINE_ONLY
        BusinessTypes.isPopUp(businessType) -> Retailer.BusinessCategory.POP_UP
        else -> Retailer.BusinessCategory.BUSINESS_OTHER
    }
}

private fun LayoutRetailer.toBestAddress(): Address? {
    if (bestAddressCountryCode == null &&
        bestAddressStateCode == null &&
        bestAddressPostalCode == null &&
        bestAddressLatitude == null &&
        bestAddressLongitude == null &&
        bestAddressH3Index == null
    ) {
        return null
    }

    return Address(
        country = bestAddressCountryCode,
        state = bestAddressStateCode,
        postalCode = bestAddressPostalCode,
        latitude = bestAddressLatitude,
        longitude = bestAddressLongitude,
        h3IndexCell = bestAddressH3Index,
    )
}

private fun LayoutRetailer.toMemberships(): List<Membership> {
    // membershipVersion is not required: a retailer can have a real ACTIVE/TRIALING membership state
    // with no version recorded, and dropping the membership entirely here would wrongly hide that
    // state from InsiderBenefitServiceRetailer.hasActiveMembership() and Retailer.hasActiveInsiderMembership().
    val membershipState = latestMembershipState ?: return listOf()

    return listOf(
        Membership(
            token = latestMembershipToken,
            type = SELECT,
            active = hasActiveInsiderMembership(),
            membershipVersion = latestMembershipVersion,
            state = membershipState,
            retailerToken = token,
            createdAt = latestMembershipCreatedAtMillis,
            currentPeriodStartAt = latestMembershipCurrentPeriodStartAtMillis,
            currentPeriodEndAt = latestMembershipCurrentPeriodEndAtMillis,
            membershipBenefit = if (latestMembershipFreeShippingAll == true) {
                MembershipBenefit(
                    localFreeShippingType = LOCAL_FREE_SHIPPING_ALL,
                    xbFreeShippingType = XB_FREE_SHIPPING_ALL,
                )
            } else {
                null
            },
        ),
    )
}
