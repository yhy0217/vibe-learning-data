package com.faire.carts

import com.faire.address.Country
import com.faire.carts.persistence.DbRetailer
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.retailers.RetailerEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

@Singleton
class RetailerDbSeeder @Inject internal constructor(
    private val transactor: Transactor,
    private val clock: Clock,
) {
    fun seed(country: Country, currency: CurrencyUnit): Token<RETAILER> {
        val event = RetailerEvent(
            id = 1L,
            token = Token.generate(),
            version = 0L,
            name = "Retailer",
            identityConfirmed = true,
            createdAt = clock.currentDateTime(),
            updatedAt = clock.currentDateTime(),
            blacklisted = false,
            ownerTokens = listOf(),
            isOnlineOnly = false,
            isSocialSeller = false,
            country = country,
            bestAddressState = null,
            bestAddressCountry = country,
            bestAddressPostalCode = null,
            bestAddressH3Index = null,
            insiderExperimentState = null,
            lastOrderAt = null,
            latestMembership = null,
            cartToken = null,
            currency = currency.code,
        )
        transactor.callPrimary { session -> session.save(DbRetailer().apply { sync(event) }) }
        return event.token
    }
}
