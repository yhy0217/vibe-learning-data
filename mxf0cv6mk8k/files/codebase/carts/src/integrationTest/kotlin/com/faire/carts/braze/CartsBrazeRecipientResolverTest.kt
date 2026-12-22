package com.faire.carts.braze

import com.faire.address.Country
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.retailers.RetailerUserTester
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.comms_planner.braze.eventsender.BrazeRecipientResolver
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.CurrencyLocaleKey
import com.faire.localization.LocaleKey
import com.faire.proto.languages.Language
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class CartsBrazeRecipientResolverTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var resolver: BrazeRecipientResolver

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Test
    fun `resolves the retailer owner with a currency locale for the retailer country`() {
        val retailer = retailerUserTesterFactory.create(
            country = Country.CAN,
            currency = CurrencyUnit.CAD,
            localeKey = LocaleKey.FRENCH,
        )

        val recipient = resolver.resolveForRetailer(retailer.retailerToken)

        assertThat(recipient).isEqualTo(
            BrazeRecipientResolver.RecipientData(
                userToken = retailer.userToken,
                localeKey = LocaleKey.FRENCH,
                currencyLocaleKey = CurrencyLocaleKey.getCurrencyLocaleKeyFor(Country.CAN, Language.FRA),
            ),
        )
    }

    @Test
    fun `returns null for a retailer without an owner`() {
        val retailerToken = Token.generate<RETAILER>()
        testSetupHelper.createRetailer(token = retailerToken, ownerUserToken = null)

        assertThat(resolver.resolveForRetailer(retailerToken)).isNull()
    }

    @Test
    fun `resolves a retailer sub-user with a currency locale for the user's locale country`() {
        val owner = retailerUserTesterFactory.create(country = Country.USA)
        val subUser = retailerUserTesterFactory.createSubUser(
            localeKey = LocaleKey.FRENCH,
            retailerToken = owner.retailerToken,
            cartToken = owner.cartToken,
        )

        val recipient = resolver.resolveForRetailerUser(owner.retailerToken, subUser.userToken)

        assertThat(recipient).isEqualTo(
            BrazeRecipientResolver.RecipientData(
                userToken = subUser.userToken,
                localeKey = LocaleKey.FRENCH,
                currencyLocaleKey = CurrencyLocaleKey.getCurrencyLocaleKeyFor(Country.FRA, Language.FRA),
            ),
        )
    }
}
