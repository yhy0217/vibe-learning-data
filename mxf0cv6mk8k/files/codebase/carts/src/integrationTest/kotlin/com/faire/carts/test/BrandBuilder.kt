package com.faire.carts.test

import com.faire.address.Country
import com.faire.address.LegacyStateOrProvince
import com.faire.brands.BrandEvent
import com.faire.carts.TestSetupHelper
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import jakarta.inject.Inject
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime

internal class BrandBuilder @Inject internal constructor(
    private val testSetupHelper: TestSetupHelper,
) {
    private val token: Token<BRAND> = Token.generate()
    private val forbiddenStates = mutableListOf<LegacyStateOrProvince>()
    private var name: String = "test brand"
    private var active: Boolean = true
    private var leadTimeDays: Long? = null
    private var lowerBoundLeadTimeDays: Long? = null
    private var upperBoundLeadTimeDays: Long? = null
    private var vacationStartAt: DateTime? = null
    private var vacationEndAt: DateTime? = null
    private var firstOrderMinimumAmountCents: Long = 100_00L
    private var reorderMinimumAmountCents: Long = 50_00L
    private var allowsScheduledOrders: Boolean = true
    private var shipsFromCountry: Country? = null
    private var basedInCountry: Country? = null
    private var forbidsOnlineOnlyRetailers: Boolean? = null
    private var currency = CurrencyUnit.USD

    fun addForbiddenState(state: LegacyStateOrProvince): BrandBuilder {
        this.forbiddenStates.add(state)
        return this
    }

    fun setName(name: String): BrandBuilder {
        this.name = name
        return this
    }

    fun setActive(active: Boolean): BrandBuilder {
        this.active = active
        return this
    }

    fun setLeadTimeDays(leadTimeDays: Long?): BrandBuilder {
        this.leadTimeDays = leadTimeDays
        return this
    }

    fun setLowerBoundsLeadTimeDays(lowerBound: Long?): BrandBuilder {
        this.lowerBoundLeadTimeDays = lowerBound
        return this
    }

    fun setUpperBoundsLeadTimeDays(upperBound: Long?): BrandBuilder {
        this.upperBoundLeadTimeDays = upperBound
        return this
    }

    fun setVacationStartDate(startDate: DateTime?): BrandBuilder {
        this.vacationStartAt = startDate
        return this
    }

    fun setVacationEndDate(endDate: DateTime?): BrandBuilder {
        this.vacationEndAt = endDate
        return this
    }

    fun setAllowsScheduledOrders(allow: Boolean): BrandBuilder {
        this.allowsScheduledOrders = allow
        return this
    }

    fun setFirstOrderMinimumAmountCents(firstOrderMinimumAmountCents: Long): BrandBuilder {
        this.firstOrderMinimumAmountCents = firstOrderMinimumAmountCents
        return this
    }

    fun setReorderMinimumAmountCents(reorderMinimumAmountCents: Long): BrandBuilder {
        this.reorderMinimumAmountCents = reorderMinimumAmountCents
        return this
    }

    fun setShipsFrom(isoCode: String): BrandBuilder {
        this.shipsFromCountry = Country.Companion.fromIsoCode(isoCode)
        return this
    }

    fun setBasedIn(isoCode: String): BrandBuilder {
        this.basedInCountry = Country.Companion.fromIsoCode(isoCode)
        return this
    }

    fun setBasedIn(country: Country): BrandBuilder {
        this.basedInCountry = country
        return this
    }

    fun setForbidsOnlineOnlyRetailers(forbids: Boolean?): BrandBuilder {
        this.forbidsOnlineOnlyRetailers = forbids
        return this
    }

    fun setCurrency(currency: CurrencyUnit): BrandBuilder {
        this.currency = currency
        return this
    }

    fun build(): BrandEvent {
        return testSetupHelper.createBrand(
            token = token,
            forbiddenStates = forbiddenStates.map { it.name },
            name = name,
            active = active,
            leadTimeDays = leadTimeDays,
            lowerBoundLeadTimeDays = lowerBoundLeadTimeDays,
            upperBoundLeadTimeDays = upperBoundLeadTimeDays,
            vacationStartAt = vacationStartAt,
            vacationEndAt = vacationEndAt,
            firstOrderMinimumAmountCents = firstOrderMinimumAmountCents,
            allowScheduledOrders = allowsScheduledOrders,
            shipsFromCountry = shipsFromCountry,
            basedInCountry = basedInCountry,
            forbidsOnlineOnlyRetailers = forbidsOnlineOnlyRetailers,
            reorderMinimumAmountCents = reorderMinimumAmountCents,
            shopCurrency = currency,
        )
    }
}
