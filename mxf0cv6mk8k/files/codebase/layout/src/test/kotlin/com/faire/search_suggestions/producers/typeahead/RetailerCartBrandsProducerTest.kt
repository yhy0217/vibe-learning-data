package com.faire.search_suggestions.producers.typeahead

import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.executors.FaireExecutors
import com.faire.core.executors.ResizeableExecutorService
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.layout.LayoutSearchSuggestionSettings.SEARCH_SUGGESTIONS_BRAND_METADATA_260831
import com.faire.proto.layout.LayoutBrand
import com.faire.search.SearchCoreSettings.TYPEAHEAD_HETEROGENEOUS_RANKING_261116
import com.faire.search.brands.BrandsInActiveCartFetcher
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

@TagProductArea(ProductArea.SEARCH_SUGGESTIONS)
internal class RetailerCartBrandsProducerTest {

    private val brandsInActiveCartFetcher = mockk<BrandsInActiveCartFetcher>()
    private val settings = mockk<Settings>(relaxed = true)
    private val threadPool = Executors.newFixedThreadPool(2)

    // Delegating submit to a real pool gets the fetch off the calling thread, which is what makes
    // the timeout reachable at all.
    private val pool = mockk<ResizeableExecutorService> {
        every { submit(any<Callable<Any>>()) } answers { threadPool.submit(firstArg<Callable<Any>>()) }
    }
    private val faireExecutors = mockk<FaireExecutors> {
        every { newFixedThreadPool(any(), any(), any(), any(), any(), any()) } returns pool
    }
    private val producer = RetailerCartBrandsProducer(brandsInActiveCartFetcher, settings, faireExecutors)

    private val sessionData = mockk<SessionData>(relaxed = true)

    private val brand1 = "b_brand1".toToken<BRAND>()
    private val brand2 = "b_brand2".toToken<BRAND>()
    private val brands = mapOf(
        brand1 to LayoutBrand(token = "b_brand1", name = "Brand 1"),
        brand2 to LayoutBrand(token = "b_brand2", name = "Brand 2"),
    )

    @BeforeEach
    fun setUp() {
        every {
            settings.get(any<RetailerSessionData>(), TYPEAHEAD_HETEROGENEOUS_RANKING_261116)
        } returns false
    }

    @Test
    fun `returns empty when session data is null`() {
        val result = producer.produce(sessionData = null, brands = brands)

        assertThat(result.brandTokens).isEmpty()
    }

    @Test
    fun `returns empty when setting is disabled`() {
        every {
            settings.get(any<RetailerSessionData>(), SEARCH_SUGGESTIONS_BRAND_METADATA_260831)
        } returns false

        val result = producer.produce(sessionData = sessionData, brands = brands)

        assertThat(result.brandTokens).isEmpty()
    }

    @Test
    fun `returns empty when brands map is empty`() {
        every {
            settings.get(any<RetailerSessionData>(), SEARCH_SUGGESTIONS_BRAND_METADATA_260831)
        } returns true

        val result = producer.produce(sessionData = sessionData, brands = mapOf())

        assertThat(result.brandTokens).isEmpty()
    }

    @Test
    fun `returns cart brands intersected with input brands`() {
        every {
            settings.get(any<RetailerSessionData>(), SEARCH_SUGGESTIONS_BRAND_METADATA_260831)
        } returns true
        every { brandsInActiveCartFetcher.getBrandTokens(any()) } returns setOf(brand1, "b_other".toToken())

        val result = producer.produce(sessionData = sessionData, brands = brands)

        assertThat(result.brandTokens).containsExactly(brand1)
    }

    @Test
    fun `returns empty when fetcher is slow and times out`() {
        every {
            settings.get(any<RetailerSessionData>(), SEARCH_SUGGESTIONS_BRAND_METADATA_260831)
        } returns true
        every { brandsInActiveCartFetcher.getBrandTokens(any()) } answers {
            Thread.sleep(200)
            setOf(brand1)
        }

        val result = producer.produce(sessionData = sessionData, brands = brands)

        assertThat(result.brandTokens).isEmpty()
    }

    @AfterEach
    fun tearDown() {
        threadPool.shutdownNow()
    }

    @Test
    fun `sheds immediately when the pool rejects the fetch`() {
        every {
            settings.get(any<RetailerSessionData>(), SEARCH_SUGGESTIONS_BRAND_METADATA_260831)
        } returns true
        // A saturated pool aborts on submit, which must not leave the request waiting out the timeout.
        every { pool.submit(any<Callable<Any>>()) } throws RejectedExecutionException("saturated")

        val result = producer.produce(sessionData = sessionData, brands = brands)

        assertThat(result.brandTokens).isEmpty()
    }

    @Test
    fun `interrupts the fetch it gave up waiting on`() {
        every {
            settings.get(any<RetailerSessionData>(), SEARCH_SUGGESTIONS_BRAND_METADATA_260831)
        } returns true
        val interrupted = AtomicBoolean(false)
        val finished = CountDownLatch(1)
        every { brandsInActiveCartFetcher.getBrandTokens(any()) } answers {
            try {
                Thread.sleep(5_000)
            } catch (e: InterruptedException) {
                interrupted.set(true)
            }
            finished.countDown()
            setOf(brand1)
        }

        producer.produce(sessionData = sessionData, brands = brands)

        // Without the cancel the sleep runs to completion and holds a pool thread for 5s.
        assertThat(finished.await(2, TimeUnit.SECONDS)).isTrue()
        assertThat(interrupted).isTrue()
    }
}
