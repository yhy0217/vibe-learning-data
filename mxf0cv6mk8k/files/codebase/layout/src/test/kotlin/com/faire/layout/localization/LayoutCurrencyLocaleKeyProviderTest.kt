package com.faire.layout.localization

import com.faire.address.Country
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.UserSessionLocation
import com.faire.localization.CurrencyLocaleKey
import com.faire.localization.LocaleKey
import com.faire.proto.languages.Language
import com.faire.proto.layout.LayoutRetailer
import io.mockk.every
import io.mockk.mockk
import misk.scope.ActionScoped
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.LOCALIZATION)
internal class LayoutCurrencyLocaleKeyProviderTest {
    @Test
    fun `uses the retailer country rather than the best address country`() {
        val provider = createProvider(
            layoutRetailer = LayoutRetailer(
                countryCode = Country.USA.name,
                bestAddressCountryCode = Country.CAN.name,
            ),
        )

        assertThat(provider.get()).isEqualTo(
            CurrencyLocaleKey.getCurrencyLocaleKeyFor(Country.USA, Language.ENG),
        )
    }

    @Test
    fun `falls back to the session location when no retailer is in scope`() {
        val provider = createProvider(
            layoutRetailer = null,
            sessionLocation = UserSessionLocation(country = Country.GBR),
        )

        assertThat(provider.get()).isEqualTo(
            CurrencyLocaleKey.getCurrencyLocaleKeyFor(Country.GBR, Language.ENG),
        )
    }
}

private fun createProvider(
    layoutRetailer: LayoutRetailer?,
    sessionLocation: UserSessionLocation = UserSessionLocation(),
): LayoutCurrencyLocaleKeyProvider {
    val layoutRetailerProvider = mockk<ActionScopedOptional<LayoutRetailer>>()
    every { layoutRetailerProvider.getIfInScope() } returns layoutRetailer
    val requestInformationProvider = mockk<ActionScopedOptional<RequestInformation>>()
    every { requestInformationProvider.getIfInScope() } returns null

    return LayoutCurrencyLocaleKeyProvider(
        actionScopedLocaleKey = FixedActionScoped(LocaleKey.ENGLISH),
        layoutRetailerProvider = layoutRetailerProvider,
        userSessionLocationProvider = FixedActionScoped(sessionLocation),
        requestInformationProvider = requestInformationProvider,
    )
}

private class FixedActionScoped<T : Any>(
    private val value: T,
) : ActionScoped<T> {
    override fun get(): T = value
}
