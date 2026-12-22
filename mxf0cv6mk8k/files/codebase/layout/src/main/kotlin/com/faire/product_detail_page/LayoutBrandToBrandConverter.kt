package com.faire.product_detail_page

import com.faire.brand.Badges
import com.faire.proto.data.Address
import com.faire.proto.data.Brand
import com.faire.proto.layout.LayoutBrand

/**
 * Reconstructs a [Brand] from the Layout-replicated [LayoutBrand], for callers typed on [Brand].
 *
 * This is the single [LayoutBrand] -> [Brand] implementation, so every field gap is resolved once here rather
 * than independently at each call site.
 *
 * ## Parity contract
 *
 * The reference is not a fully-populated [Brand] but `BrandWireable.toWire`'s output with **no wire response
 * filters applied**, since those filters run on the response rather than on the entity.
 *
 * Fields left null **at parity**, because `BrandWireable.toWire` does not assign them either and only a
 * response filter ever does:
 *  - `minimumOrderAmount` — written by `BrandMinimumOrderFilter`.
 *  - `freeShippingReason` — written by `BrandPromoStringFilter`.
 *  - `isApparel` — written by `BrandIsApparelFilter`.
 *  - `brandReviewsSummary` — not assigned by `BrandWireable.toWire` at all.
 *
 * Fields the caller resolves from other replicated tables and passes in:
 *  - `shipsFromAddress` — the `addresses` row behind `shipsFromAddressToken`.
 *  - `ownerFirstName` — the `users` row behind `ownerUserToken`, matching the monolith's `owner?.firstName`.
 *
 * `vacationBannerText` on [Brand] is the localized and truncated value: `BrandWireable.toWire` prefers
 * `vacationBannerTextTranslation` from the brand's localized data for the request locale, falls back to the raw
 * column, and then truncates the result with `Descriptions.truncate(..., MAX_VACATION_BANNER_TEXT_LENGTH)`
 * (100 characters). This replica currently carries only the raw column and this converter maps it straight across.
 * The Layout brand fetcher must apply both the locale override, once `brands_localized_data` is replicated, and
 * the truncation when it builds the page's [Brand].
 *
 * `basedIn` and `madeIn` are mapped straight across, but note the two projections encode country differently:
 * the monolith writes `Country.name` while Layout's `DbBrand.toWire` writes `Country.iso3166alpha3.name`.
 * The values coincide for the common cases and the divergence lives in the replica projection, not here.
 */
internal object LayoutBrandToBrandConverter {
    fun LayoutBrand.toBrandProto(shipsFromAddress: Address?, ownerFirstName: String? = null): Brand {
        return Brand(
            token = token,
            name = name,
            active = active,
            score = score,
            firstActiveAt = firstActiveAt,
            numberOfStockists = numberOfStockists,
            selectedForInternationalBestSellers = selectedForInternationalBestSellers,
            isInternal = isInternal,
            leadTimeDays = leadTimeDays,
            lowerBoundLeadTimeDays = lowerBoundLeadTimeDays,
            upperBoundLeadTimeDays = upperBoundLeadTimeDays,
            shipsFromCountry = shipsFromCountry,
            shipsFrom = shipsFrom,
            basedIn = basedInCountry,
            basedInState = basedInState,
            basedInCity = basedInCity,
            madeIn = madeInCountry,
            forbidsSocialMediaOnlyRetailers = forbidsSocialMediaOnlyRetailers,
            forbidsOnlineOnlyRetailers = forbidsOnlineOnlyRetailers,
            forbidsBusinessUseBuyers = forbidsBusinessUseBuyers,
            brandExclusivityEnabled = isExclusivityEnabled,
            zipCodeProtectionEnabled = isZipCodeProtectionEnabled,
            primaryCategory = primaryCategory,
            shopCurrency = shopCurrency,
            activeProductsCount = activeProductsCount,
            profileImage = profileImage,
            squaredImage = squaredImage,
            logoImage = logoImage,
            images = images,
            firstOrderMinimumAmountCents = firstOrderMinimumAmount?.amountCents,
            firstOrderMinimumAmount = firstOrderMinimumAmount,
            reorderMinimumAmountCents = reorderMinimumAmount?.amountCents,
            reorderMinimumAmount = reorderMinimumAmount,
            minimums = minimums,
            restrictedGeoConstraints = restrictedGeoConstraints,
            forbiddenStates = forbiddenStates,
            vacationStartDate = vacationStartDate,
            vacationEndDate = vacationEndDate,
            vacationBannerText = vacationBannerText,
            isTopShop = isTopShop,
            lastProductAddedAt = lastProductAddedAt,
            createdAt = sourceCreatedAt,
            ownerUserToken = ownerUserToken,
            hideChat = hideChat,
            fulfilledByFaireStatus = fulfilledByFaireStatus,
            forceEnableFaireDirect = forceEnableFaireDirect,
            tokenAlias = tokenAlias,
            state = state,
            description = description,
            instagramHandle = instagramHandle,
            videoUrl = videoUrl,
            creationYear = creationYear,
            // The monolith serves the canonical image for each badge type (BrandWireable.toWire), not the stored one.
            badges = badges.map { it.copy(image = Badges.imageFor(it.type!!)) },
            storyImages = storyImages,
            minimumOrderAmount = null,
            freeShippingReason = null,
            isApparel = null,
            brandReviewsSummary = null,
            ownerFirstName = ownerFirstName,
            shipsFromAddress = shipsFromAddress,
        )
    }
}
