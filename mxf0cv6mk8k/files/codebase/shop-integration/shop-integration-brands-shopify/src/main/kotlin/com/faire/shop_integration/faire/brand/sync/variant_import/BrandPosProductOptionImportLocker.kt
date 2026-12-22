package com.faire.shop_integration.faire.brand.sync.variant_import

import com.faire.cluster.lock.LockAcquisitionResult
import com.faire.cluster.lock.RefreshableGlobalLock
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.persistence.Id
import com.faire.shop_integration.faire.brand.sync.variant_import.BrandPosProductOptionImporter.ImportResult
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

private val VARIANT_IMPORT_LOCK_DURATION: Duration = 4.minutes

@Singleton
internal class BrandPosProductOptionImportLocker @Inject constructor(
    private val refreshableGlobalLock: RefreshableGlobalLock,
) {
    fun withLock(
        brandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
        posProductId: Id<DbPosProduct>,
        runImport: (RefreshableGlobalLock.LockRefresher) -> ImportResult,
    ): ImportResult {
        val lockName = BrandPosProductOptionImportLock.name(brandLinkToken, posProductId)
        val lockAcquisitionResult = refreshableGlobalLock.tryAcquire(lockName, VARIANT_IMPORT_LOCK_DURATION, runImport)
        return when (lockAcquisitionResult) {
            is LockAcquisitionResult.Held -> lockAcquisitionResult.runnableResult
            is LockAcquisitionResult.NotAcquired -> ImportResult.LockUnavailable("Another variant import holds $lockName")
            is LockAcquisitionResult.Expired, is LockAcquisitionResult.Taken ->
                ImportResult.LockUnavailable("Variant import lost lock $lockName before it finished")
        }
    }
}
