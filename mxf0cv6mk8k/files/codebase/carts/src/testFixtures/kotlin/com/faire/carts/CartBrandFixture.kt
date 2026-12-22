package com.faire.carts

import com.faire.address.Country
import com.faire.carts.v2.CartBrand
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND
import com.faire.core.money.moneyOf
import com.faire.proto.data.Brand
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.proto.data.Image
import com.faire.proto.geo.RetailerRegion
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.shipments.data.ShippingCostAddressData
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime

internal object CartBrandFixture {
    fun create(
        token: Token<BRAND> = Token.generate<BRAND>(),
        name: String = "Test Brand",
        vacationStartDate: DateTime? = null,
        vacationEndDate: DateTime? = null,
        lowerBoundLeadTimeDays: Long? = null,
        upperBoundLeadTimeDays: Long? = null,
        shipsFromAddress: ShippingCostAddressData? = null,
        fulfilledByFaireStatus: FulfilledByFaireStatusType = FulfilledByFaireStatusType.NOT_ENROLLED,
        isActive: Boolean = true,
    ): CartBrand {
        return CartBrand(
            token = token,
            name = name,
            isOnVacation = false,
            firstOrderMinimumAmountCents = null,
            reorderMinimumAmountCents = null,
            minimums = listOf(
                Brand.Minimum(
                    country = "USA",
                    retailerRegion = RetailerRegion(
                        country = ISO3166Alpha3.USA,
                    ),
                    firstOrderMinimum = moneyOf(100_00L, "USD"),
                    reorderMinimum = moneyOf(100_00L, "USD"),
                ),
            ),
            defaultShippingCountry = shipsFromAddress?.country,
            defaultShippingState = shipsFromAddress?.state,
            shipsFromAddress = shipsFromAddress,
            basedIn = Country.USA,
            shipsFrom = Country.USA,
            inferredShipsFrom = Country.USA,
            basedInState = null,
            businessIdentifiers = listOf(),
            leadTimeDays = null,
            lowerBoundLeadTimeDays = lowerBoundLeadTimeDays,
            upperBoundLeadTimeDays = upperBoundLeadTimeDays,
            profileImage = Image(
                token = Token.generate<TokenType.IMAGE>().id,
                url = "https://example.com/image.jpg",
                width = 100,
                height = 100,
                type = null,
                tags = listOf(),
                sequence = null,
                altText = null,
            ),
            vacationStartDate = vacationStartDate,
            vacationEndDate = vacationEndDate,
            allowsScheduledOrders = false,
            shopCurrency = CurrencyUnit.USD,
            forbidsSocialMediaOnlyRetailers = false,
            forbidsOnlineOnlyRetailers = false,
            forbidsBusinessUseBuyers = false,
            restrictedGeos = listOf(),
            forbiddenStates = listOf(),
            isCurrentlyTopShop = false,
            firstActiveAt = null,
            numberOfStockists = null,
            fulfilledByFaireStatus = fulfilledByFaireStatus,
            isActive = isActive,
        )
    }
}
