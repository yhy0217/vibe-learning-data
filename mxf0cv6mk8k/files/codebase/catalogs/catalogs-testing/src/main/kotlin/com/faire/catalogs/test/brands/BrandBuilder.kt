package com.faire.catalogs.test.brands

import com.faire.address.Country
import com.faire.brand.createBrand
import com.faire.brand.createShopPreferences
import com.faire.brands.BrandEvent
import com.faire.common.toJodaCurrencyUnit
import com.faire.core.event.ServiceEventFixture
import com.faire.localization.LocaleKey
import com.faire.proto.currency.CurrencyUnit
import jakarta.inject.Inject
import java.util.UUID

class BrandBuilder @Inject internal constructor(
    private val serviceEventFixture: ServiceEventFixture,
) {
    // This class needs to be used via a provider.
    private var dirtyInstance = false

    private var name = "Some Brand ${UUID.randomUUID()}"
    private var active = true
    private var basedIn: Country? = null
    private var shipsFrom: Country? = null
    private var inferredShipsFrom: Country? = null
    private var shopCurrency: CurrencyUnit = CurrencyUnit.USD
    private var leadTimeDays: Long? = 7
    private var madeInCountry: Country? = null

    fun setName(name: String): BrandBuilder {
        this.name = name
        return this
    }

    fun setActive(active: Boolean): BrandBuilder {
        this.active = active
        return this
    }

    fun setBasedIn(basedIn: Country): BrandBuilder {
        this.basedIn = basedIn
        return this
    }

    fun setShipsFrom(shipsFrom: Country): BrandBuilder {
        this.shipsFrom = shipsFrom
        return this
    }

    fun setInferredShipsFrom(shipsFrom: Country): BrandBuilder {
        this.inferredShipsFrom = shipsFrom
        return this
    }

    fun setShopCurrency(currencyUnit: CurrencyUnit): BrandBuilder {
        this.shopCurrency = currencyUnit
        return this
    }

    fun setLeadTimeDays(days: Long): BrandBuilder {
        this.leadTimeDays = days
        return this
    }

    fun setMadeIn(country: Country): BrandBuilder {
        this.madeInCountry = country
        return this
    }

    fun build(catalogLocaleKey: LocaleKey? = null): BrandEvent {
        check(!dirtyInstance) { "This class needs to be injected via a provider!" }
        dirtyInstance = true

        val brandEvent = serviceEventFixture.createBrand(
            name = name,
            active = active,
            basedInCountry = basedIn,
            shipsFromCountry = shipsFrom,
            inferredShipsFromCountry = inferredShipsFrom,
            leadTimeDays = leadTimeDays,
            madeInCountry = madeInCountry,
            shopCurrency = shopCurrency.toJodaCurrencyUnit(),
            catalogLocaleKey = catalogLocaleKey ?: basedIn?.let { LocaleKey.inferFromCountry(it) },
        )

        // Make sure the brand has some default shop preferences.
        serviceEventFixture.createShopPreferences(brandEvent.token)

        return brandEvent
    }
}
