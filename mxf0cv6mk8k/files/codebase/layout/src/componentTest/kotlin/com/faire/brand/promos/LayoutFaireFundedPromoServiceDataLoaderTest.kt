package com.faire.brand.promos

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.WireCache
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.layout.persistence.DbBrand
import com.faire.layout.sessions.CurrentSessionInfo
import com.faire.layout.sessions.RetailerSessionInfo
import com.faire.misk.logging.MinimalTestLoggingModule
import com.faire.proto.layout.LayoutBrand
import io.mockk.every
import io.mockk.mockk
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PROMOS)
@MiskTest(startService = false)
internal class LayoutFaireFundedPromoServiceDataLoaderTest {
    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(MinimalTestLoggingModule)
        }
    }

    private val currentSessionInfoProvider = mockk<ActionScopedOptional<CurrentSessionInfo>>()
    private val wireCache = mockk<WireCache>()

    private val dataLoader: FaireFundedPromoService.DataLoader by lazy {
        LayoutFaireFundedPromoServiceDataLoader(
            currentSessionInfoProvider = currentSessionInfoProvider,
            wireCache = wireCache,
        )
    }

    @Test
    fun `getCurrentSessionRetailer returns a FaireFundedPromoRetailer built from the in-scope retailer session`() {
        val retailerToken = Token.generate<RETAILER>()
        val lastOrderAt = DateTime(2024, 1, 1, 0, 0)
        every { currentSessionInfoProvider.getIfInScope() } returns retailerSessionInfo(
            retailerToken = retailerToken,
            country = Country.USA,
            lastOrderAt = lastOrderAt,
            hasActiveMembership = true,
        )

        val retailer = dataLoader.getCurrentSessionRetailer()

        with(retailer!!) {
            assertThat(this.retailerToken).isEqualTo(retailerToken)
            assertThat(this.lastOrderAt).isEqualTo(lastOrderAt)
            assertThat(this.country).isEqualTo(Country.USA)
            assertThat(this.hasActiveMembership).isTrue()
        }
    }

    @Test
    fun `getCurrentSessionRetailer returns null when the in-scope session is not a retailer session`() {
        every { currentSessionInfoProvider.getIfInScope() } returns null

        assertThat(dataLoader.getCurrentSessionRetailer()).isNull()
    }

    @Test
    fun `getBrands returns FaireFundedPromoBrand entries for every requested brand`() {
        val brand1Token = Token.generate<BRAND>()
        val brand2Token = Token.generate<BRAND>()
        val brand1FirstActiveAt = DateTime(2024, 1, 1, 0, 0)
        val layoutBrand1 = LayoutBrand(
            token = brand1Token.id,
            firstActiveAt = brand1FirstActiveAt.millis,
            numberOfStockists = 10,
            shipsFromCountry = Country.USA.iso3166alpha3.name,
            basedInCountry = Country.CAN.iso3166alpha3.name,
        )
        val layoutBrand2 = LayoutBrand(
            token = brand2Token.id,
            numberOfStockists = 0,
        )
        every {
            wireCache.getEntitiesBatchedString(
                DbBrand.WIRE_CACHE_NAME,
                DbBrand::class.java,
                LayoutBrand.ADAPTER,
                listOf(brand1Token.id, brand2Token.id),
            )
        } returns mapOf(brand1Token.id to layoutBrand1, brand2Token.id to layoutBrand2)

        val brands = dataLoader.getBrands(setOf(brand1Token, brand2Token))

        val faireFundedPromoBrand1 = brands.single { it.brandToken == brand1Token }
        val faireFundedPromoBrand2 = brands.single { it.brandToken == brand2Token }
        with(faireFundedPromoBrand1) {
            assertThat(this.firstActiveAt).isEqualTo(brand1FirstActiveAt)
            assertThat(numberOfStockists).isEqualTo(10)
            assertThat(shipsFromCountry).isEqualTo(Country.USA)
            assertThat(basedIn).isEqualTo(Country.CAN)
        }
        with(faireFundedPromoBrand2) {
            assertThat(this.firstActiveAt).isNull()
            assertThat(numberOfStockists).isEqualTo(0)
            assertThat(shipsFromCountry).isNull()
            assertThat(basedIn).isNull()
        }
    }

    private fun retailerSessionInfo(
        retailerToken: Token<RETAILER>,
        country: Country,
        lastOrderAt: DateTime?,
        hasActiveMembership: Boolean,
    ): CurrentSessionInfo = RetailerSessionInfo(
        retailerToken = retailerToken,
        name = "Test Retailer",
        country = country,
        bestAddressCountry = null,
        bestAddressState = null,
        bestAddressPostalCode = null,
        shippingCountry = null,
        firstOrderAt = null,
        lastOrderAt = lastOrderAt,
        firstOrderFreeShippingEnabled = null,
        stateForInsider = null,
        latestMembershipVersion = null,
        latestMembershipState = null,
        latestMembershipFreeShippingAll = false,
        hasActiveMembership = hasActiveMembership,
        identityConfirmed = false,
        emailAddress = null,
        currency = CurrencyUnit.USD,
        retailerCreatedAt = null,
        blacklisted = false,
        isOnlineOnly = false,
        isSocialSeller = false,
        ownerUserToken = null,
        activeCartToken = null,
        bestAddressLatLong = null,
        isReseller = null,
        businessType = null,
        bankrupted = null,
        blockedFromExclusivity = null,
        bestAddressH3Index = null,
        shippingStateOrProvince = null,
        shippingCity = null,
    )
}
