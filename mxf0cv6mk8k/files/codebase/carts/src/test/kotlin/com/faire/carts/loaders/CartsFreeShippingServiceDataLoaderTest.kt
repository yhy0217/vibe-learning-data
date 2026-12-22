package com.faire.carts.loaders

import com.faire.carts.CartSetting.ENABLE_CARTS_SHIP_TO_ADDRESS_RESOLVER_260828
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.data.Address
import com.faire.proto.data.Brand
import com.faire.proto.data.BrandShippingZone
import com.faire.proto.data.Retailer
import com.faire.proto.retailers.free_shipping.DetailedFreeShippingReason
import com.faire.proto.retailers.free_shipping.InsiderBrandBenefits
import com.faire.retailers.insider.CoreInsiderBenefitService
import com.faire.retailers.insider.CoreInsiderBenefitService.InsiderBenefitsFetcherBrand
import com.faire.settings.Settings
import com.faire.shipments.CartsShipToAddressResolver
import com.faire.shipments.cost_prediction.BrandShippingZoneFetcher
import com.faire.shipments.data.fromAddress
import com.faire.shipping.proto.ShippingCostEstimateAddress
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import com.faire.proto.data.FreeShippingInformation.FreeShippingReason as ServiceFreeShippingReason

@TagProductArea(ProductArea.CART)
internal class CartsFreeShippingServiceDataLoaderTest {
    private val brandShippingZoneFetcher = mockk<BrandShippingZoneFetcher>()
    private val insiderBenefitService = mockk<CoreInsiderBenefitService>()
    private val transactor = mockk<Transactor>()
    private val session = mockk<ReadSession>(relaxed = true)
    private val cartsShipToAddressResolver = mockk<CartsShipToAddressResolver>()
    private val settings = mockk<Settings>()
    private val dataLoader = CartsFreeShippingServiceDataLoader(
        brandShippingZoneFetcher,
        insiderBenefitService,
        transactor,
        cartsShipToAddressResolver,
        settings,
    )

    private val retailerToken = "r_retailer1".toToken<RETAILER>()
    private val brandToken1 = "b_brand1".toToken<BRAND>()
    private val brandToken2 = "b_brand2".toToken<BRAND>()

    private val retailer = Retailer(
        token = retailerToken.toString(),
        country = "USA",
        currency = "USD",
        address = Address(country = "USA"),
    )

    private val brand1 = Brand(token = brandToken1.toString())
    private val brand2 = Brand(token = brandToken2.toString())

    @BeforeEach
    fun setUp() {
        every { settings.get(retailerToken, ENABLE_CARTS_SHIP_TO_ADDRESS_RESOLVER_260828) } returns false
        every { transactor.callReplicaReadOnly<Address?>(any()) } answers {
            firstArg<(ReadSession) -> Address?>().invoke(session)
        }
    }

    @Test
    fun `getFreeShippingThresholdMinAmount returns threshold amounts from shipping zones`() {
        val threshold = moneyOf(100_00L, CurrencyUnit.USD)
        every {
            brandShippingZoneFetcher.fetchBrandShippingZones(
                brandTokens = setOf(brandToken1, brandToken2),
                shippingAddress = any<ShippingCostEstimateAddress>(),
            )
        } returns mapOf(
            brandToken1 to BrandShippingZone(
                freeShippingInformation = BrandShippingZone.FreeShippingInformation(minOrderAmount = threshold),
            ),
            brandToken2 to BrandShippingZone(),
        )

        val result = dataLoader.getFreeShippingThresholdMinAmount(retailer, setOf(brandToken1, brandToken2))

        assertThat(result).containsEntry(brandToken1, threshold)
        assertThat(result).containsEntry(brandToken2, null)
    }

    @Test
    fun `getFreeShippingThresholdMinAmount uses defaultShippingAddress when available`() {
        val retailerWithDefaultAddress = retailer.copy(
            defaultShippingAddress = Address(country = "CAN"),
        )
        every {
            brandShippingZoneFetcher.fetchBrandShippingZones(
                brandTokens = setOf(brandToken1),
                shippingAddress = ShippingCostEstimateAddress.fromAddress(Address(country = "CAN")),
            )
        } returns mapOf()

        val result = dataLoader.getFreeShippingThresholdMinAmount(retailerWithDefaultAddress, setOf(brandToken1))

        assertThat(result).isEmpty()
    }

    @Test
    fun `getFreeShippingThresholdMinAmount ignores CartsShipToAddressResolver when the setting is disabled`() {
        every { settings.get(retailerToken, ENABLE_CARTS_SHIP_TO_ADDRESS_RESOLVER_260828) } returns false
        every { cartsShipToAddressResolver.getDefaultShipToAddress(session, retailerToken) } returns
            Address(country = "GBR")
        every {
            brandShippingZoneFetcher.fetchBrandShippingZones(
                brandTokens = setOf(brandToken1),
                shippingAddress = ShippingCostEstimateAddress.fromAddress(Address(country = "USA")),
            )
        } returns mapOf()

        val result = dataLoader.getFreeShippingThresholdMinAmount(retailer, setOf(brandToken1))

        assertThat(result).isEmpty()
    }

    @Test
    fun `getFreeShippingThresholdMinAmount uses CartsShipToAddressResolver when the setting is enabled`() {
        every { settings.get(retailerToken, ENABLE_CARTS_SHIP_TO_ADDRESS_RESOLVER_260828) } returns true
        every { cartsShipToAddressResolver.getDefaultShipToAddress(session, retailerToken) } returns
            Address(country = "GBR")
        every {
            brandShippingZoneFetcher.fetchBrandShippingZones(
                brandTokens = setOf(brandToken1),
                shippingAddress = ShippingCostEstimateAddress.fromAddress(Address(country = "GBR")),
            )
        } returns mapOf()

        val result = dataLoader.getFreeShippingThresholdMinAmount(retailer, setOf(brandToken1))

        assertThat(result).isEmpty()
    }

    @Test
    fun `getFreeShippingThresholdMinAmount falls back to country when the resolver finds nothing`() {
        every { settings.get(retailerToken, ENABLE_CARTS_SHIP_TO_ADDRESS_RESOLVER_260828) } returns true
        every { cartsShipToAddressResolver.getDefaultShipToAddress(session, retailerToken) } returns null
        every {
            brandShippingZoneFetcher.fetchBrandShippingZones(
                brandTokens = setOf(brandToken1),
                shippingAddress = ShippingCostEstimateAddress.fromAddress(Address(country = "USA")),
            )
        } returns mapOf()

        val result = dataLoader.getFreeShippingThresholdMinAmount(retailer, setOf(brandToken1))

        assertThat(result).isEmpty()
    }

    @Test
    fun `getFreeShippingThresholdMinAmount uses the legacy chain when the retailer has no token`() {
        val retailerWithoutToken = retailer.copy(token = null)
        every {
            brandShippingZoneFetcher.fetchBrandShippingZones(
                brandTokens = setOf(brandToken1),
                shippingAddress = ShippingCostEstimateAddress.fromAddress(Address(country = "USA")),
            )
        } returns mapOf()

        val result = dataLoader.getFreeShippingThresholdMinAmount(retailerWithoutToken, setOf(brandToken1))

        assertThat(result).isEmpty()
    }

    @Test
    fun `getBrandInsiderBenefits delegates to insiderBenefitService`() {
        val expectedBenefits = mapOf(
            brandToken1 to InsiderBrandBenefits(
                detailedFreeShippingReason = DetailedFreeShippingReason(
                    reason = ServiceFreeShippingReason.INSIDER_MEMBERSHIP_XB_SHIPPING,
                ),
            ),
        )

        every {
            insiderBenefitService.getBenefitsByBrandExtended(
                retailer = retailer,
                brands = any<List<InsiderBenefitsFetcherBrand>>(),
                considerEligibleAsActive = false,
            )
        } returns expectedBenefits

        val result = dataLoader.getBrandInsiderBenefits(retailer, setOf(brand1, brand2))

        assertThat(result).isEqualTo(expectedBenefits)
    }

    @Test
    fun `getBrandInsiderBenefits handles empty brand set`() {
        every {
            insiderBenefitService.getBenefitsByBrandExtended(
                retailer = retailer,
                brands = listOf(),
                considerEligibleAsActive = false,
            )
        } returns mapOf()

        val result = dataLoader.getBrandInsiderBenefits(retailer, setOf())

        assertThat(result).isEmpty()
    }
}
