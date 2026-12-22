package com.faire.carts.v2

import com.faire.address.Country
import com.faire.address.LegacyStateOrProvince
import com.faire.carts.cache.getBrands
import com.faire.carts.persistence.CrdbConstants
import com.faire.carts.persistence.DbBrandTable
import com.faire.carts.proto.CartBrandCacheable
import com.faire.common.DateTimes
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toJodaCurrencyUnit
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.WireCache
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.shipments.data.ShippingCostAddressData
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

@Singleton
internal class CartsCartBrandLoader @Inject constructor(
    private val transactor: Transactor,
    private val clock: Clock,
    private val wireAdapter: WireAdapter,
    private val wireCache: WireCache,
) : CartBrandLoader {
    override fun loadCartBrands(
        brandTokens: Collection<Token<BRAND>>,
        allowStale: Boolean,
    ): Map<Token<BRAND>, CartBrand> {
        val now = clock.currentDateTime()

        return if (allowStale) {
            wireCache.getBrands(brandTokens).mapValues { it.value.toCartBrand(now) }
        } else {
            transactor.callReplicaReadOnly { session ->
                brandTokens
                    .chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
                    .flatMap { chunk ->
                        val dbBrands = session.createYawnCriteria(DbBrandTable) { brands ->
                            addIn(brands.token, chunk)
                        }.list()

                        wireAdapter.toWire(dbBrands).map { it.toCartBrand(now) }
                    }
                    .associateBy { it.token }
            }
        }
    }
}

internal fun CartBrandCacheable.toCartBrand(now: DateTime): CartBrand {
    return CartBrand(
        token = token!!.toToken(),
        name = name!!,
        isOnVacation = isOnVacation(now.millis),
        firstOrderMinimumAmountCents = firstOrderMinimumAmount?.amountCents,
        reorderMinimumAmountCents = reorderMinimumAmount?.amountCents,
        minimums = minimums,
        defaultShippingCountry = Country.fromIsoCode(defaultShippingCountry),
        defaultShippingState = defaultShippingState,
        shipsFromAddress = shipsFromAddress?.let { ShippingCostAddressData.fromAddress(it) },
        basedIn = Country.fromIsoCode(basedIn),
        shipsFrom = Country.fromIsoCode(shipsFrom),
        inferredShipsFrom = Country.fromIsoCode(inferredShipsFrom),
        basedInState = LegacyStateOrProvince.from(basedInState),
        businessIdentifiers = businessIdentifiers,
        leadTimeDays = leadTimeDays,
        lowerBoundLeadTimeDays = lowerBoundLeadTimeDays,
        upperBoundLeadTimeDays = upperBoundLeadTimeDays,
        profileImage = profileImage,
        vacationStartDate = vacationStartDate?.let { DateTimes.fromMillis(it) },
        vacationEndDate = vacationEndDate?.let { DateTimes.fromMillis(it) },
        allowsScheduledOrders = allowsScheduledOrders == true,
        shopCurrency = shopCurrency!!.toJodaCurrencyUnit(),
        forbidsSocialMediaOnlyRetailers = forbidsSocialMediaOnlyRetailers == true,
        forbidsOnlineOnlyRetailers = forbidsOnlineOnlyRetailers == true,
        forbidsBusinessUseBuyers = forbidsBusinessUseBuyers == true,
        restrictedGeos = restrictedGeos,
        forbiddenStates = forbiddenStates,
        isCurrentlyTopShop = isCurrentlyTopShop == true,
        firstActiveAt = firstActiveAt?.let { DateTimes.fromMillis(it) },
        numberOfStockists = numberOfStockists,
        fulfilledByFaireStatus = fulfilledByFaireStatus!!,
        isActive = active != false,
    )
}

fun CartBrandCacheable.isOnVacation(now: Long): Boolean {
    return this.vacationStartDate != null && this.vacationEndDate != null
        && now > this.vacationStartDate!! && now < this.vacationEndDate!!
}
