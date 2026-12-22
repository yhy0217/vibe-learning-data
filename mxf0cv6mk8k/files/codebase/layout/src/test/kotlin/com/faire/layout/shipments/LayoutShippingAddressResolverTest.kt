package com.faire.layout.shipments

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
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
import com.faire.shipments.data.fromAddress
import com.faire.shipping.proto.ShippingCostEstimateAddress
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.awaitility.Awaitility
import org.junit.jupiter.api.Test
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit.SECONDS
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

private val retailer = Retailer(token = Token.generate<RETAILER>().id, country = "USA")
private val shippingAddress = Address(country = "CAN", postalCode = "M5V 2T6")
private val updatedAddress = shippingAddress.copy(postalCode = "M5V 2T7")

@TagProductArea(ProductArea.SHIPPING)
internal class LayoutShippingAddressResolverTest {
    private val cacheProvider = FakeActionScopedCacheProvider()
    private val replicaReads = AtomicInteger()
    private val replicaResult = AtomicReference<() -> Address?>({ shippingAddress })
    private val transactor = mockk<Transactor> {
        every { callReplicaReadOnly<Address?>(any()) } answers {
            replicaReads.incrementAndGet()
            replicaResult.get().invoke()
        }
    }
    private val resolver = LayoutShippingAddressResolver(transactor, cacheProvider)

    @Test
    fun `direct and free shipping loader calls share one replica read`() {
        val brandToken = Token.generate<BRAND>()
        val threshold = FaireMoney(amountCents = 10000L, currency = "CAD")
        val brandTokens = setOf(brandToken)
        val loader = LayoutFreeShippingServiceDataLoader(
            shippingAddressResolver = resolver,
            brandShippingZoneFetcher = mockk {
                every {
                    fetchBrandShippingZones(brandTokens, ShippingCostEstimateAddress.fromAddress(shippingAddress))
                } returns mapOf(
                    brandToken to BrandShippingZone(
                        freeShippingInformation = BrandShippingZone.FreeShippingInformation(minOrderAmount = threshold),
                    ),
                )
            },
            insiderBenefitService = mockk(),
            currentSessionInfoProvider = mockk(),
            invariantFactory = mockk {
                every { create(any<Logger>()) } returns Invariant.createStandalone(Logger.getLogger(ProductArea.SHIPPING))
            },
        )

        resolver.withMemoizedDefaultAddresses {
            assertThat(resolver.resolveAddress(retailer)).isEqualTo(shippingAddress)
            assertThat(loader.getFreeShippingThresholdMinAmount(retailer, brandTokens))
                .containsExactlyEntriesOf(mapOf(brandToken to threshold))
        }

        assertThat(replicaReads.get()).isEqualTo(1)
    }

    @Test
    fun `separate actions and non opted in calls see fresh data`() {
        resolver.withMemoizedDefaultAddresses {
            assertThat(resolver.resolveAddress(retailer)).isEqualTo(shippingAddress)
        }
        replicaResult.set { updatedAddress }
        assertThat(resolver.resolveAddress(retailer)).isEqualTo(updatedAddress)
        replicaResult.set { shippingAddress }
        assertThat(resolver.resolveAddress(retailer)).isEqualTo(shippingAddress)

        cacheProvider.startNewAction()
        replicaResult.set { updatedAddress }
        resolver.withMemoizedDefaultAddresses {
            assertThat(resolver.resolveAddress(retailer)).isEqualTo(updatedAddress)
        }
        assertThat(replicaReads.get()).isEqualTo(4)
    }

    @Test
    fun `missing replica address is memoized by retailer but country fallback is per call`() {
        replicaResult.set { null }
        resolver.withMemoizedDefaultAddresses {
            assertThat(resolver.resolveAddress(retailer)).isEqualTo(Address(country = retailer.country))
            assertThat(resolver.resolveAddress(retailer.copy(country = "CAN"))).isEqualTo(Address(country = "CAN"))
            assertThat(resolver.resolveAddress(retailer.copy(token = null))).isEqualTo(Address(country = retailer.country))
            replicaResult.set { shippingAddress }
            val anotherRetailer = retailer.copy(token = Token.generate<RETAILER>().id)
            assertThat(resolver.resolveAddress(anotherRetailer)).isEqualTo(shippingAddress)
        }
        assertThat(replicaReads.get()).isEqualTo(2)
    }

    @Test
    fun `last used address never uses the memoized default address`() {
        resolver.withMemoizedDefaultAddresses {
            assertThat(resolver.resolveAddress(retailer)).isEqualTo(shippingAddress)
            replicaResult.set { updatedAddress }
            assertThat(resolver.getLastUsedShippingAddress(retailer)).isEqualTo(updatedAddress)
            assertThat(resolver.resolveAddress(retailer)).isEqualTo(shippingAddress)
        }
        assertThat(replicaReads.get()).isEqualTo(2)
    }

    @Test
    fun `failed replica reads propagate unchanged and are retried in the same action`() {
        val failure = IllegalStateException("replica unavailable")
        replicaResult.set { throw failure }
        resolver.withMemoizedDefaultAddresses {
            assertThatThrownBy { resolver.resolveAddress(retailer) }.isSameAs(failure)
            replicaResult.set { shippingAddress }
            assertThat(resolver.resolveAddress(retailer)).isEqualTo(shippingAddress)
            assertThat(resolver.resolveAddress(retailer)).isEqualTo(shippingAddress)
        }
        assertThat(replicaReads.get()).isEqualTo(2)
    }

    @Test
    fun `concurrent callers of the same key share one in flight read`() {
        val readStarted = CountDownLatch(1)
        val releaseRead = CountDownLatch(1)
        val secondCaller = CompletableFuture<Thread>()
        replicaResult.set {
            readStarted.countDown()
            check(releaseRead.await(5, SECONDS))
            shippingAddress
        }
        val executor = Executors.newFixedThreadPool(2)
        try {
            resolver.withMemoizedDefaultAddresses {
                val first = executor.submit<Address> { resolver.resolveAddress(retailer) }
                assertThat(readStarted.await(5, SECONDS)).isTrue()
                val second = executor.submit<Address> {
                    secondCaller.complete(Thread.currentThread())
                    resolver.resolveAddress(retailer)
                }
                val secondThread = secondCaller.get(5, SECONDS)
                Awaitility.await().atMost(5, SECONDS).until {
                    secondThread.state == Thread.State.BLOCKED || replicaReads.get() > 1
                }
                assertThat(replicaReads.get()).isEqualTo(1)
                releaseRead.countDown()
                assertThat(first.get(5, SECONDS)).isEqualTo(shippingAddress)
                assertThat(second.get(5, SECONDS)).isEqualTo(shippingAddress)
            }
        } finally {
            releaseRead.countDown()
            executor.shutdownNow()
        }
        assertThat(replicaReads.get()).isEqualTo(1)
    }
}
