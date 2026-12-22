package com.faire.shop_integration.faire.brand.sync.variant_import

import com.faire.cluster.lock.LockAcquisitionResult
import com.faire.cluster.lock.RefreshableGlobalLock
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.toId
import com.faire.shop_integration.faire.brand.sync.variant_import.BrandPosProductOptionImporter.ImportResult
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

private const val POS_PRODUCT_ID = 42L

@TagProductArea(ProductArea.BRAND_SHOPIFY_VARIANT_IMPORT)
internal class BrandPosProductOptionImportLockerTest {
    private val brandLinkToken = Token.generate<RETAILER_POS_BRAND_LINK>()
    private val posProductId = POS_PRODUCT_ID.toId<DbPosProduct>()

    @Test
    fun `when the lock is held for the whole import, returns the import result`() {
        val lock = FakeRefreshableGlobalLock(LockOutcome.HELD)

        val result = BrandPosProductOptionImportLocker(lock).withLock(brandLinkToken, posProductId) { ImportResult.Imported }

        assertThat(result).isEqualTo(ImportResult.Imported)
        assertThat(lock.requestedLockName).isEqualTo(BrandPosProductOptionImportLock.name(brandLinkToken, posProductId))
        assertThat(lock.requestedLockDuration!!.inWholeSeconds).isLessThanOrEqualTo(5.minutes.inWholeSeconds)
    }

    @Test
    fun `when another import holds the lock, returns lock unavailable without importing`() {
        var importRan = false

        val result = BrandPosProductOptionImportLocker(FakeRefreshableGlobalLock(LockOutcome.NOT_ACQUIRED))
            .withLock(brandLinkToken, posProductId) {
                importRan = true
                ImportResult.Imported
            }

        assertThat(result).isInstanceOf(ImportResult.LockUnavailable::class.java)
        assertThat(importRan).isFalse()
    }

    @Test
    fun `when the lock expires after the import finished, returns lock unavailable`() {
        val result = BrandPosProductOptionImportLocker(FakeRefreshableGlobalLock(LockOutcome.EXPIRED_AFTER_RUN))
            .withLock(brandLinkToken, posProductId) { ImportResult.Imported }

        assertThat(result).isInstanceOf(ImportResult.LockUnavailable::class.java)
    }

    @Test
    fun `when another import takes the lock after the import finished, returns lock unavailable`() {
        val result = BrandPosProductOptionImportLocker(FakeRefreshableGlobalLock(LockOutcome.TAKEN_AFTER_RUN))
            .withLock(brandLinkToken, posProductId) { ImportResult.Imported }

        assertThat(result).isInstanceOf(ImportResult.LockUnavailable::class.java)
    }

    @Test
    fun `when refreshing the lock fails between batches, stops the import and returns lock unavailable`() {
        var batchesSent = 0

        val result = BrandPosProductOptionImportLocker(FakeRefreshableGlobalLock(LockOutcome.REFRESH_FAILS))
            .withLock(brandLinkToken, posProductId) { lockRefresher ->
                batchesSent++
                lockRefresher.refreshLockOrThrow()
                batchesSent++
                ImportResult.Imported
            }

        assertThat(result).isInstanceOf(ImportResult.LockUnavailable::class.java)
        assertThat(batchesSent).isEqualTo(1)
    }

    private enum class LockOutcome {
        HELD,
        NOT_ACQUIRED,
        EXPIRED_AFTER_RUN,
        TAKEN_AFTER_RUN,
        REFRESH_FAILS,
    }

    private class FakeRefreshableGlobalLock(private val outcome: LockOutcome) : RefreshableGlobalLock {
        var requestedLockName: String? = null
        var requestedLockDuration: Duration? = null

        override fun <T> tryAcquire(
            lockName: String,
            lockDuration: Duration,
            runnable: (RefreshableGlobalLock.LockRefresher) -> T,
        ): LockAcquisitionResult<T> {
            requestedLockName = lockName
            requestedLockDuration = lockDuration
            return when (outcome) {
                LockOutcome.HELD -> LockAcquisitionResult.Held(runnable(NoopLockRefresher))
                LockOutcome.NOT_ACQUIRED -> LockAcquisitionResult.NotAcquired()
                LockOutcome.EXPIRED_AFTER_RUN -> {
                    runnable(NoopLockRefresher)
                    LockAcquisitionResult.Expired()
                }
                LockOutcome.TAKEN_AFTER_RUN -> {
                    runnable(NoopLockRefresher)
                    LockAcquisitionResult.Taken()
                }
                LockOutcome.REFRESH_FAILS -> {
                    runCatching { runnable(FailingLockRefresher) }
                    LockAcquisitionResult.Expired()
                }
            }
        }
    }

    private object NoopLockRefresher : RefreshableGlobalLock.LockRefresher {
        override fun refreshLockOrThrow() = Unit
    }

    private object FailingLockRefresher : RefreshableGlobalLock.LockRefresher {
        override fun refreshLockOrThrow() {
            throw IllegalStateException("Lock was taken by another import")
        }
    }
}
