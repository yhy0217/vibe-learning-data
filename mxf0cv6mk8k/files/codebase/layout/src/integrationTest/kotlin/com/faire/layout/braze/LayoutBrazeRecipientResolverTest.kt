package com.faire.layout.braze

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.comms_planner.braze.eventsender.BrazeRecipientResolver
import com.faire.comms_planner.braze.eventsender.BrazeRecipientResolver.RecipientData
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea.LAYOUT_SERVICE
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.localization.CurrencyLocaleKey
import com.faire.localization.LocaleKey
import com.faire.proto.languages.Language
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(LAYOUT_SERVICE)
internal class LayoutBrazeRecipientResolverTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var resolver: BrazeRecipientResolver

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Test
    fun `resolveForRetailer returns the owner with their locale and the retailer country for currency`() {
        val retailerToken = Token.generate<RETAILER>()
        val localeKey = LocaleKey(country = null, language = Language.FRA)
        val owner = testSetupHelper.createUser(retailerToken = retailerToken, localeKey = localeKey)
        testSetupHelper.createRetailer(
            token = retailerToken,
            ownerTokens = listOf(owner.token),
            country = Country.FRA,
        )

        assertThat(resolver.resolveForRetailer(retailerToken)).isEqualTo(
            RecipientData(
                userToken = owner.token,
                localeKey = localeKey,
                currencyLocaleKey = CurrencyLocaleKey(country = Country.FRA, language = Language.FRA),
            ),
        )
    }

    @Test
    fun `resolveForRetailer returns null when the retailer, owner, or owner user is missing`() {
        val ownerlessRetailerToken = Token.generate<RETAILER>()
        testSetupHelper.createRetailer(token = ownerlessRetailerToken)
        val unreplicatedOwnerRetailerToken = Token.generate<RETAILER>()
        testSetupHelper.createRetailer(token = unreplicatedOwnerRetailerToken, ownerTokens = listOf(Token.generate()))

        assertThat(resolver.resolveForRetailer(ownerlessRetailerToken)).isNull()
        assertThat(resolver.resolveForRetailer(unreplicatedOwnerRetailerToken)).isNull()
        assertThat(resolver.resolveForRetailer(Token.generate())).isNull()
    }
}
