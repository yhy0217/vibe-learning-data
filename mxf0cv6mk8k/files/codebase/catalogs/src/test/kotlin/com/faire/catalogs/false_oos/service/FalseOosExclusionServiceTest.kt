package com.faire.catalogs.false_oos.service

import com.faire.catalogs.false_oos.persistence.cache.FalseOosBannerCache
import com.faire.catalogs.false_oos.persistence.entities.DbFalseOosProductOptionExclusion
import com.faire.catalogs.false_oos.persistence.entities.FalseOosExclusionReason
import com.faire.catalogs.false_oos.persistence.queries.BrandProductOptionExclusionKey
import com.faire.catalogs.false_oos.persistence.queries.FalseOosProductOptionExclusionQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.KSessionCall
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration

@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
internal class FalseOosExclusionServiceTest {
    private val savedRows: MutableList<DbFalseOosProductOptionExclusion> = mutableListOf()
    private val updatedRows: MutableList<DbFalseOosProductOptionExclusion> = mutableListOf()
    private val deletedRows: MutableList<DbFalseOosProductOptionExclusion> = mutableListOf()
    private val writeSession = mockk<WriteSession>(relaxed = true)
    private val readSession = mockk<ReadSession>(relaxed = true)
    private val transactor = mockk<Transactor>()

    private var seededExisting: DbFalseOosProductOptionExclusion? = null
    private var seededFirstExcludedAt: DateTime? = null
    private var seededByKeys: Map<BrandProductOptionExclusionKey, DbFalseOosProductOptionExclusion> = mapOf()

    private val bannerCache = FakeBannerCache()
    private val detectionService = FakeDetectionService()
    private val now: DateTime = DateTime.parse("2026-04-29T21:00:00.000Z")
    private val clock = TestClock(now)

    private val brandToken = Token.generate<BRAND>()
    private val productOptionToken = Token.generate<PRODUCT_OPTION>()

    private lateinit var service: FalseOosExclusionService

    @BeforeEach
    fun setUp() {
        every { transactor.callPrimary<Any?>(any(), any()) } answers {
            secondArg<KSessionCall<Any?>>()(writeSession)
        }
        every { transactor.callReplicaReadOnly<Any?>(any()) } answers {
            firstArg<(ReadSession) -> Any?>()(readSession)
        }
        every { writeSession.save(any<DbFalseOosProductOptionExclusion>()) } answers {
            val entity = firstArg<DbFalseOosProductOptionExclusion>()
            savedRows += entity
            entity
        }
        every { writeSession.update(any<DbFalseOosProductOptionExclusion>()) } answers {
            val entity = firstArg<DbFalseOosProductOptionExclusion>()
            updatedRows += entity
            entity
        }
        every { writeSession.delete(any<DbFalseOosProductOptionExclusion>()) } answers {
            deletedRows += firstArg<DbFalseOosProductOptionExclusion>()
            Unit
        }
        mockkObject(FalseOosProductOptionExclusionQueries)
        every {
            FalseOosProductOptionExclusionQueries.singleOrNull(any(), any(), any())
        } answers { seededExisting }
        every {
            FalseOosProductOptionExclusionQueries.firstExcludedAt(any(), any(), any())
        } answers { seededFirstExcludedAt }
        every {
            FalseOosProductOptionExclusionQueries.findByKeys(any(), any())
        } answers {
            val requested = secondArg<Collection<BrandProductOptionExclusionKey>>()
            requested.mapNotNull { seededByKeys[it] }
        }

        service = FalseOosExclusionService(
            transactor = transactor,
            bannerCache = bannerCache.instance,
            detectionService = detectionService.instance,
            clock = clock,
        )
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(FalseOosProductOptionExclusionQueries)
    }

    @Test
    fun `upsertExclusion with no prior history sets firstExcludedAt to NOW and lastExcludedAt to NOW + 30d`() {
        service.upsertExclusion(
            brandToken = brandToken,
            productOptionToken = productOptionToken,
            reason = FalseOosExclusionReason.OUT_OF_STOCK,
            reasonText = null,
        )

        val saved = savedRows.single()
        assertThat(saved.firstExcludedAt).isEqualTo(now)
        assertThat(saved.lastExcludedAt).isEqualTo(now.plusDays(30))
        assertThat(saved.brandToken).isEqualTo(brandToken)
        assertThat(saved.productOptionToken).isEqualTo(productOptionToken)
        assertThat(saved.reason).isEqualTo(FalseOosExclusionReason.OUT_OF_STOCK)
        assertThat(saved.exclusionHistory.entries).hasSize(1)
        assertThat(updatedRows).isEmpty()
    }

    @Test
    fun `third upsertExclusion appends history and bumps lastExcludedAt to NOW + 90d`() {
        seededExisting = realExclusionWithHistorySize(writeSession, historySize = 2)

        service.upsertExclusion(
            brandToken = brandToken,
            productOptionToken = productOptionToken,
            reason = FalseOosExclusionReason.DISCONTINUED,
            reasonText = null,
        )

        val updated = updatedRows.single()
        assertThat(updated.lastExcludedAt).isEqualTo(now.plusDays(90))
        assertThat(updated.exclusionHistory.entries).hasSize(3)
        assertThat(savedRows).isEmpty()
    }

    @Test
    fun `second upsertExclusion keeps lastExcludedAt at NOW + 30d`() {
        seededExisting = realExclusionWithHistorySize(writeSession, historySize = 1)

        service.upsertExclusion(
            brandToken = brandToken,
            productOptionToken = productOptionToken,
            reason = FalseOosExclusionReason.OUT_OF_STOCK,
            reasonText = null,
        )

        assertThat(updatedRows.single().lastExcludedAt).isEqualTo(now.plusDays(30))
    }

    @Test
    fun `upsertExclusion beyond 3 entries keeps cadence at NOW + 90d and appends rather than replaces`() {
        seededExisting = realExclusionWithHistorySize(writeSession, historySize = 7)

        service.upsertExclusion(
            brandToken = brandToken,
            productOptionToken = productOptionToken,
            reason = FalseOosExclusionReason.OTHER,
            reasonText = "brand-typed reason",
        )

        val updated = updatedRows.single()
        assertThat(updated.lastExcludedAt).isEqualTo(now.plusDays(90))
        assertThat(updated.reason).isEqualTo(FalseOosExclusionReason.OTHER)
        assertThat(updated.reasonText).isEqualTo("brand-typed reason")
        assertThat(updated.exclusionHistory.entries).hasSize(8)
    }

    @Test
    fun `isPermanentlySuppressed returns true when firstExcludedAt is more than 1 year ago`() {
        clock.advance(Duration.ofDays(366))
        seededFirstExcludedAt = now

        assertThat(service.isPermanentlySuppressed(brandToken, productOptionToken)).isTrue()
    }

    @Test
    fun `isPermanentlySuppressed returns true at exactly the 1 year boundary`() {
        clock.advanceYears(1)
        seededFirstExcludedAt = now

        assertThat(service.isPermanentlySuppressed(brandToken, productOptionToken)).isTrue()
    }

    @Test
    fun `isPermanentlySuppressed returns false when firstExcludedAt is less than 1 year ago`() {
        clock.advance(Duration.ofDays(364))
        seededFirstExcludedAt = now

        assertThat(service.isPermanentlySuppressed(brandToken, productOptionToken)).isFalse()
    }

    @Test
    fun `isPermanentlySuppressed returns false when no exclusion row exists`() {
        seededFirstExcludedAt = null

        assertThat(service.isPermanentlySuppressed(brandToken, productOptionToken)).isFalse()
    }

    @Test
    fun `upsertExclusion invalidates the banner Redis cache for the brand`() {
        service.upsertExclusion(
            brandToken = brandToken,
            productOptionToken = productOptionToken,
            reason = FalseOosExclusionReason.OUT_OF_STOCK,
            reasonText = null,
        )

        assertThat(bannerCache.invalidatedBrandTokens).containsExactly(brandToken)
        assertThat(bannerCache.invalidatedAllBatches).isEmpty()
    }

    @Test
    fun `upsertExclusion also invalidates the detection result cache for the brand`() {
        service.upsertExclusion(
            brandToken = brandToken,
            productOptionToken = productOptionToken,
            reason = FalseOosExclusionReason.OUT_OF_STOCK,
            reasonText = null,
        )

        assertThat(detectionService.invalidatedBrandTokens).containsExactly(brandToken)
    }

    @Test
    fun `deleteExclusions removes rows and invalidates banner cache for every distinct brand`() {
        val brandToken2 = Token.generate<BRAND>()
        val productOptionToken2 = Token.generate<PRODUCT_OPTION>()
        val keys = listOf(
            BrandProductOptionExclusionKey(brandToken, productOptionToken),
            BrandProductOptionExclusionKey(brandToken, productOptionToken2),
            BrandProductOptionExclusionKey(brandToken2, productOptionToken2),
        )
        seededByKeys = keys.associateWith { mockk<DbFalseOosProductOptionExclusion>(relaxed = true) }

        val deleted = service.deleteExclusions(keys)

        assertThat(deleted).isEqualTo(3)
        assertThat(deletedRows).containsExactlyInAnyOrderElementsOf(seededByKeys.values)
        assertThat(bannerCache.invalidatedBrandTokens).isEmpty()
        assertThat(bannerCache.invalidatedAllBatches).hasSize(1)
        assertThat(bannerCache.invalidatedAllBatches.single().toSet())
            .isEqualTo(setOf(brandToken, brandToken2))
        assertThat(detectionService.invalidatedBrandTokens.toSet())
            .isEqualTo(setOf(brandToken, brandToken2))
    }

    @Test
    fun `delete with empty keys is a no-op`() {
        val deleted = service.deleteExclusions(listOf())

        assertThat(deleted).isEqualTo(0)
        assertThat(deletedRows).isEmpty()
        assertThat(bannerCache.invalidatedBrandTokens).isEmpty()
        assertThat(bannerCache.invalidatedAllBatches).isEmpty()
        assertThat(detectionService.invalidatedBrandTokens).isEmpty()
    }

    @Test
    fun `upsertExclusions invalidates caches once per distinct brand, not once per entry`() {
        val brandToken2 = Token.generate<BRAND>()
        val productOptionToken2 = Token.generate<PRODUCT_OPTION>()
        val productOptionToken3 = Token.generate<PRODUCT_OPTION>()
        val entries = listOf(
            FalseOosExclusionService.ExclusionEntry(brandToken, productOptionToken, FalseOosExclusionReason.OUT_OF_STOCK, null),
            FalseOosExclusionService.ExclusionEntry(brandToken, productOptionToken2, FalseOosExclusionReason.OUT_OF_STOCK, null),
            FalseOosExclusionService.ExclusionEntry(brandToken2, productOptionToken3, FalseOosExclusionReason.OUT_OF_STOCK, null),
        )

        val upserted = service.upsertExclusions(entries)

        assertThat(upserted).isEqualTo(3)
        // Two distinct brands across three entries — caches must invalidate twice (once each), not
        // three times. Batched via invalidateAll, matching the deleteExclusions pattern.
        assertThat(bannerCache.invalidatedBrandTokens).isEmpty()
        assertThat(bannerCache.invalidatedAllBatches).hasSize(1)
        assertThat(bannerCache.invalidatedAllBatches.single().toSet())
            .isEqualTo(setOf(brandToken, brandToken2))
        assertThat(detectionService.invalidatedBrandTokens.toSet())
            .isEqualTo(setOf(brandToken, brandToken2))
    }

    @Test
    fun `upsertExclusions with empty entries is a no-op`() {
        val upserted = service.upsertExclusions(listOf())

        assertThat(upserted).isEqualTo(0)
        assertThat(bannerCache.invalidatedBrandTokens).isEmpty()
        assertThat(bannerCache.invalidatedAllBatches).isEmpty()
        assertThat(detectionService.invalidatedBrandTokens).isEmpty()
    }

    /**
     * Creates a real [DbFalseOosProductOptionExclusion] seeded with the requested history size.
     * Uses reflection on the protected `exclusionHistory` field so the test can drive the
     * tiered-cadence branch without coupling to a public mutation API.
     *
     * Takes a [session] only to satisfy `MustHaveTypedSessionWithDbEntity`; the helper builds the
     * entity in memory and does not actually touch the session.
     */
    private fun realExclusionWithHistorySize(
        session: WriteSession,
        historySize: Int,
    ): DbFalseOosProductOptionExclusion {
        check(session === writeSession)
        val history = (0 until historySize).map { index ->
            DbFalseOosProductOptionExclusion.ExclusionHistoryEntry(
                excludedAt = now.minusDays(index + 1),
                reason = FalseOosExclusionReason.OUT_OF_STOCK,
                reasonText = null,
            )
        }
        val entity = DbFalseOosProductOptionExclusion.create(
            brandToken = brandToken,
            productOptionToken = productOptionToken,
            now = now.minusDays(historySize),
            reason = FalseOosExclusionReason.OUT_OF_STOCK,
            reasonText = null,
            lastExcludedAt = now,
        )
        val field = DbFalseOosProductOptionExclusion::class.java.getDeclaredField("exclusionHistory")
        field.isAccessible = true
        field.set(entity, DbFalseOosProductOptionExclusion.ExclusionHistory(history))
        return entity
    }

    /**
     * Records the brand tokens passed to `invalidate(brandToken)` and `invalidateAll(brandTokens)`.
     */
    private class FakeBannerCache {
        val instance: FalseOosBannerCache = mockk(relaxed = true)

        val invalidatedBrandTokens: MutableList<Token<BRAND>> = mutableListOf()
        val invalidatedAllBatches: MutableList<Collection<Token<BRAND>>> = mutableListOf()

        init {
            every { instance.invalidate(any()) } answers {
                invalidatedBrandTokens += arg<Token<BRAND>>(0)
            }
            every { instance.invalidateAll(any()) } answers {
                invalidatedAllBatches += arg<Collection<Token<BRAND>>>(0)
            }
        }
    }

    /**
     * Records brand tokens passed to `FalseOosDetectionService.invalidate(brandToken)`.
     */
    private class FakeDetectionService {
        val instance: FalseOosDetectionService = mockk(relaxed = true)

        val invalidatedBrandTokens: MutableList<Token<BRAND>> = mutableListOf()

        init {
            every { instance.invalidate(any()) } answers {
                invalidatedBrandTokens += arg<Token<BRAND>>(0)
            }
        }
    }
}
