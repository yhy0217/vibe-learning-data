package com.faire.layout.shipments

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.ShippingOriginManagedBy
import com.faire.persistence.Transactor
import com.faire.shipments.BrandShippingOriginEvent
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import com.faire.shipments.ShippingOriginManagedBy as EventShippingOriginManagedBy

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class LayoutShipFromCountryResolverTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var shipFromCountryResolver: LayoutShipFromCountryResolver

    @Test
    fun `returns the default origin country even when it differs from the brand ships-from country`() {
        val brand = testSetupHelper.createBrand(
            shipsFromCountry = Country.USA,
            basedInCountry = Country.USA,
        )
        publishDefaultOrigin(brandToken = brand.token, shipFromCountry = Country.CAN)

        assertThat(resolve(brand.token)).isEqualTo(Country.CAN)
    }

    @Test
    fun `falls back to the raw brand ships-from country when there is no origin`() {
        val brand = testSetupHelper.createBrand(
            shipsFromCountry = Country.CAN,
            basedInCountry = Country.USA,
        )

        assertThat(resolve(brand.token)).isEqualTo(Country.CAN)
    }

    @Test
    fun `uses the raw provided ships-from country rather than the inferred value`() {
        val brand = testSetupHelper.createBrand(
            shipsFromCountry = null,
            inferredShipsFromCountry = Country.USA,
            basedInCountry = Country.CAN,
        )

        assertThat(resolve(brand.token)).isEqualTo(Country.CAN)
    }

    @Test
    fun `falls back to the based-in country when there is no origin or ships-from country`() {
        val brand = testSetupHelper.createBrand(
            shipsFromCountry = null,
            basedInCountry = Country.CAN,
        )

        assertThat(resolve(brand.token)).isEqualTo(Country.CAN)
    }

    @Test
    fun `returns null when nothing in the fallback chain resolves`() {
        val brand = testSetupHelper.createBrand(
            basedInState = null,
            basedInCountry = null,
            shipsFromCountry = null,
        )

        assertThat(resolve(brand.token)).isNull()
    }

    @Test
    fun `falls through to brand country when sole default does not match preferredManagedBy`() {
        val brand = testSetupHelper.createBrand(
            shipsFromCountry = Country.CAN,
            basedInCountry = Country.USA,
        )
        publishDefaultOrigin(
            brandToken = brand.token,
            shipFromCountry = Country.USA,
            managedBy = EventShippingOriginManagedBy.FAIRE,
        )

        assertThat(resolve(brand.token)).isEqualTo(Country.CAN)
    }

    @Test
    fun `prefers the origin matching preferredManagedBy when multiple defaults exist`() {
        val brand = testSetupHelper.createBrand()
        publishDefaultOrigin(brandToken = brand.token, shipFromCountry = Country.CAN)
        publishDefaultOrigin(
            brandToken = brand.token,
            shipFromCountry = Country.USA,
            managedBy = EventShippingOriginManagedBy.FAIRE,
        )

        assertThat(resolve(brand.token)).isEqualTo(Country.CAN)
        assertThat(resolve(brand.token, ShippingOriginManagedBy.FAIRE)).isEqualTo(Country.USA)
    }

    private fun resolve(
        brandToken: Token<BRAND>,
        preferredManagedBy: ShippingOriginManagedBy = ShippingOriginManagedBy.BRAND,
    ): Country? =
        transactor.callPrimaryReadOnly { session ->
            shipFromCountryResolver.getShipFromCountry(session, brandToken, preferredManagedBy)
        }

    private fun publishDefaultOrigin(
        brandToken: Token<BRAND>,
        shipFromCountry: Country,
        managedBy: EventShippingOriginManagedBy = EventShippingOriginManagedBy.BRAND,
    ): BrandShippingOriginEvent {
        val event = BrandShippingOriginEvent(
            token = Token.generate(),
            version = 0,
            brandToken = brandToken,
            isDefault = true,
            managedByEnum = managedBy,
            shipFromCountry = shipFromCountry,
            createdAt = clock.currentDateTime(),
        )
        eventBus.simulatePublish(event)
        return event
    }
}
