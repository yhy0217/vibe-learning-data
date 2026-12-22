package com.faire.layout.shipments

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.cache.FakeActionScopedCacheProvider
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.invariant.Invariant
import com.faire.persistence.Transactor
import com.faire.proto.data.Address
import com.faire.proto.data.BrandShippingZone
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Retailer
import com.faire.proto.data.StateOrProvince.USA_CA
import com.faire.proto.data.StateOrProvince.USA_NY
import com.faire.proto.iso3166.ISO3166Alpha3.CAN
import com.faire.shipments.data.fromAddress
import com.faire.shipping.proto.ShippingCostEstimateAddress
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

@TagProductArea(ProductArea.SHIPPING)
internal class LayoutBrandShippingZoneFetcherTest {
    private val cacheProvider = FakeActionScopedCacheProvider()
    private val brand = Token.generate<BRAND>()
    private val otherBrand = Token.generate<BRAND>()
    private val brands = setOf(brand)
    private val address = Address(country = "USA", stateOrProvince = USA_CA, postalCode = "94105")
    private val estimateAddress = ShippingCostEstimateAddress.fromAddress(address)
    private val threshold = FaireMoney(amountCents = 10000L, currency = "USD")
    private val zone = BrandShippingZone(
        freeShippingInformation = BrandShippingZone.FreeShippingInformation(minOrderAmount = threshold),
    )
    private var replicaReads = 0
    private var replicaResult: () -> Map<Token<BRAND>, BrandShippingZone> = { mapOf(brand to zone) }
    private val fetcher = LayoutBrandShippingZoneFetcher(
        transactor = mockk<Transactor> {
            every { callReplicaReadOnly<Map<Token<BRAND>, BrandShippingZone>>(any()) } answers {
                replicaReads++
                replicaResult()
            }
        },
        wireAdapter = mockk(),
        supportedShippingRegionFetcher = mockk(),
        actionScopedCacheProvider = cacheProvider,
    )

    @ParameterizedTest
    @ValueSource(ints = [1, 2])
    fun `direct promo lookup and subsequent free shipping loads share one replica read`(loaderCalls: Int) {
        val invariant = Invariant.createStandalone(Logger.getLogger(ProductArea.SHIPPING))
        val loader = LayoutFreeShippingServiceDataLoader(
            shippingAddressResolver = mockk { every { resolveAddress(any()) } returns address },
            brandShippingZoneFetcher = fetcher,
            insiderBenefitService = mockk(),
            currentSessionInfoProvider = mockk(),
            invariantFactory = mockk<Invariant.Factory> {
                every { create(any<Logger>()) } returns invariant
            },
        )
        val retailer = Retailer(country = address.country)

        fetcher.withMemoizedShippingZones {
            assertThat(fetcher.getGuaranteedFreeShippingZoneMinAmount(brand, address)).isEqualTo(threshold)
            val thresholds = List(loaderCalls) { loader.getFreeShippingThresholdMinAmount(retailer, brands) }
            assertThat(thresholds).allSatisfy {
                assertThat(it).containsExactlyEntriesOf(mapOf(brand to threshold))
            }
        }

        assertThat(replicaReads).isEqualTo(1)
    }

    @Test
    fun `exact brand set and destination region key includes nullable state but ignores postal code`() {
        fetcher.withMemoizedShippingZones {
            assertThat(fetcher.fetchBrandShippingZones(brands, estimateAddress)).containsEntry(brand, zone)
            replicaResult = { mapOf() }
            assertThat(fetcher.fetchBrandShippingZones(brands, estimateAddress.copy(postalCode = "94107")))
                .containsEntry(brand, zone)
            assertThat(fetcher.fetchBrandShippingZones(brands, estimateAddress.copy(country = null))).isEmpty()
            assertThat(replicaReads).isEqualTo(1)

            assertThat(fetcher.fetchBrandShippingZones(brands, estimateAddress.copy(country = CAN))).isEmpty()
            assertThat(fetcher.fetchBrandShippingZones(brands, estimateAddress.copy(stateOrProvince = USA_NY)))
                .isEmpty()
            assertThat(fetcher.fetchBrandShippingZones(brands, estimateAddress.copy(stateOrProvince = null))).isEmpty()
            assertThat(fetcher.fetchBrandShippingZones(setOf(otherBrand), estimateAddress)).isEmpty()
            assertThat(fetcher.fetchBrandShippingZones(setOf(brand, otherBrand), estimateAddress)).isEmpty()
            assertThat(replicaReads).isEqualTo(6)

            assertThat(fetcher.fetchBrandShippingZones(setOf(otherBrand, brand), estimateAddress)).isEmpty()
            assertThat(replicaReads).isEqualTo(6)
        }
    }

    @Test
    fun `separate scopes and calls without opt in see fresh reads`() {
        fetcher.withMemoizedShippingZones {
            assertThat(fetcher.fetchBrandShippingZones(brands, estimateAddress)).containsEntry(brand, zone)
        }
        replicaResult = { mapOf() }
        assertThat(fetcher.fetchBrandShippingZones(brands, estimateAddress)).isEmpty()
        replicaResult = { mapOf(brand to zone) }
        assertThat(fetcher.fetchBrandShippingZones(brands, estimateAddress)).containsEntry(brand, zone)

        cacheProvider.startNewAction()
        replicaResult = { mapOf() }
        fetcher.withMemoizedShippingZones {
            assertThat(fetcher.fetchBrandShippingZones(brands, estimateAddress)).isEmpty()
            assertThat(fetcher.fetchBrandShippingZones(brands, estimateAddress)).isEmpty()
        }
        assertThat(replicaReads).isEqualTo(4)
    }

    @Test
    fun `failed reads propagate and can be retried in the same scope`() {
        val failure = IllegalStateException("replica unavailable")
        replicaResult = { throw failure }
        fetcher.withMemoizedShippingZones {
            assertThatThrownBy { fetcher.fetchBrandShippingZones(brands, estimateAddress) }.isSameAs(failure)
            replicaResult = { mapOf(brand to zone) }
            assertThat(fetcher.fetchBrandShippingZones(brands, estimateAddress)).containsEntry(brand, zone)
            assertThat(fetcher.fetchBrandShippingZones(brands, estimateAddress)).containsEntry(brand, zone)
        }
        assertThat(replicaReads).isEqualTo(2)
    }
}
