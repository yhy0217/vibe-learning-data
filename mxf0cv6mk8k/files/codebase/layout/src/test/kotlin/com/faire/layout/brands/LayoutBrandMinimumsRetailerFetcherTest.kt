package com.faire.layout.brands

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.layout.persistence.OrderMinimumOverrideQueries
import com.faire.orders.brand_orders.CoreBrandOrderSetting.ORDER_MINIMUM_OVERRIDE_WINDOW_DAYS
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.data.Retailer
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val RETAILER_TOKEN = Token.generate<RETAILER>()
private val OVERRIDDEN_BRAND = Token.generate<BRAND>()
private val PLAIN_BRAND = Token.generate<BRAND>()
private val NOW = DateTime(2026, 8, 24, 12, 0)
private const val WINDOW_DAYS = 30

@TagProductArea(ProductArea.BRAND_CORE)
internal class LayoutBrandMinimumsRetailerFetcherTest {

    private val clock = mockk<Clock>()
    private val settings = mockk<Settings>()
    private val transactor = mockk<Transactor>()
    private val session = mockk<ReadSession>()

    private val fetcher = LayoutBrandMinimumsRetailerFetcher(clock, settings, transactor)

    private val retailer = Retailer(token = RETAILER_TOKEN.id, country = "USA")

    @BeforeEach
    fun setUp() {
        mockkObject(OrderMinimumOverrideQueries)
        every { clock.currentDateTime() } returns NOW
        every { settings.get(ORDER_MINIMUM_OVERRIDE_WINDOW_DAYS) } returns WINDOW_DAYS
        every { transactor.callReplicaReadOnly<Any>(any()) } answers {
            val block = firstArg<(ReadSession) -> Any>()
            block(session)
        }
        // Stubbed against the exact expected cutoff, so a fetcher that drops the window or computes the wrong
        // one leaves this call unstubbed and fails rather than silently reading every override ever replicated.
        every {
            OrderMinimumOverrideQueries.getOverriddenBrandTokens(
                session = session,
                retailerToken = RETAILER_TOKEN,
                createdAfter = NOW.minusDays(WINDOW_DAYS),
            )
        } returns setOf(OVERRIDDEN_BRAND)
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(OrderMinimumOverrideQueries)
    }

    @Test
    fun `carries an override for a brand the retailer has one for`() {
        val result = fetcher.get(retailer, listOf(OVERRIDDEN_BRAND))

        assertThat(result.orderMinimumOverrides.map { it.brandToken }).containsExactly(OVERRIDDEN_BRAND.id)
    }

    @Test
    fun `carries no override for a brand the retailer has none for`() {
        val result = fetcher.get(retailer, listOf(PLAIN_BRAND))

        assertThat(result.orderMinimumOverrides).isEmpty()
    }

    @Test
    fun `keeps only the overridden brands when asked about a mix`() {
        val result = fetcher.get(retailer, listOf(OVERRIDDEN_BRAND, PLAIN_BRAND))

        assertThat(result.orderMinimumOverrides.map { it.brandToken }).containsExactly(OVERRIDDEN_BRAND.id)
    }

    // An override the window has expired must not zero the minimum. The replica never deletes, so the query is the
    // only thing enforcing that; here it returns nothing to stand in for a row that fell outside the cutoff.
    @Test
    fun `carries no override once the window has passed it`() {
        every {
            OrderMinimumOverrideQueries.getOverriddenBrandTokens(
                session = session,
                retailerToken = RETAILER_TOKEN,
                createdAfter = NOW.minusDays(WINDOW_DAYS),
            )
        } returns setOf()

        val result = fetcher.get(retailer, listOf(OVERRIDDEN_BRAND))

        assertThat(result.orderMinimumOverrides).isEmpty()
    }

    // The replica read is the expensive part, so an empty brand set must not open a transaction at all.
    @Test
    fun `does not open a transaction when there are no brands to check`() {
        val fetcherWithoutTransactor = LayoutBrandMinimumsRetailerFetcher(clock, settings, mockk())

        val result = fetcherWithoutTransactor.get(retailer, listOf())

        assertThat(result.orderMinimumOverrides).isEmpty()
    }
}
