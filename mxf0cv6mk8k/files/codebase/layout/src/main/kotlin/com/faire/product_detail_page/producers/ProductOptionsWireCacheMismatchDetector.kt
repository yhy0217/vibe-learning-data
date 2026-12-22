package com.faire.product_detail_page.producers

import com.faire.layout.persistence.DbProductOption
import com.faire.product_detail_page.producers.ProductOptionsWireCacheMismatchDetector.MismatchReason
import com.faire.product_detail_page.producers.ProductOptionsWireCacheMismatchDetector.OptionSnapshot
import com.faire.proto.data.LayoutProductOption
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption

/**
 * Compares cached [LayoutProductOption] protos against snapshots of already-loaded CockroachDB option scalar
 * columns so happy-path reads issue no extra database queries.
 */
internal object ProductOptionsWireCacheMismatchDetector {
    enum class MismatchReason {
        OPTION_SET_DIFFERS,
        OPTION_VERSION_BEHIND,
        FIELD_DIFFERS_SAME_VERSION,
    }

    data class OptionSnapshot(
        val token: String,
        val version: Long,
        val state: Product.State,
        val lifecycleState: Product.LifecycleState,
        val brandAvailability: Product.BrandAvailability?,
        val orderabilityType: ProductOption.OrderabilityType?,
        val soldInPrePacks: Boolean?,
        val expectedShipDateMillis: Long?,
        val expectedShipWindowDays: Long?,
        val backorderedUntilDateMillis: Long?,
        val stopSellingAtMillis: Long?,
    )

    fun findMismatch(
        cachedOptions: List<LayoutProductOption>,
        dbOptions: List<OptionSnapshot>,
    ): MismatchReason? {
        if (cachedOptions.size != dbOptions.size) return MismatchReason.OPTION_SET_DIFFERS
        if (cachedOptions.isEmpty()) return null

        val cachedByToken = mutableMapOf<String, LayoutProductOption>()
        for (option in cachedOptions) {
            val token = option.token ?: return MismatchReason.OPTION_SET_DIFFERS
            if (cachedByToken.put(token, option) != null) return MismatchReason.OPTION_SET_DIFFERS
        }

        return dbOptions.firstNotNullOfOrNull { dbOption ->
            val cachedOption = cachedByToken[dbOption.token] ?: return@firstNotNullOfOrNull MismatchReason.OPTION_SET_DIFFERS
            findOptionMismatch(cachedOption, dbOption)
        }
    }

    private fun findOptionMismatch(
        cachedOption: LayoutProductOption,
        dbOption: OptionSnapshot,
    ): MismatchReason? {
        val cachedVersion = cachedOption.version
        if (cachedVersion != null && cachedVersion > dbOption.version) {
            return null
        }
        if (cachedVersion != dbOption.version) {
            return MismatchReason.OPTION_VERSION_BEHIND
        }

        val fieldDiffers = hasAvailabilityMismatch(cachedOption, dbOption) ||
            hasScheduleMismatch(cachedOption, dbOption)
        return if (fieldDiffers) MismatchReason.FIELD_DIFFERS_SAME_VERSION else null
    }

    private fun hasAvailabilityMismatch(
        cachedOption: LayoutProductOption,
        dbOption: OptionSnapshot,
    ): Boolean {
        return cachedOption.state != dbOption.state ||
            cachedOption.lifecycleState != dbOption.lifecycleState ||
            cachedOption.brandAvailability != dbOption.brandAvailability ||
            cachedOption.orderabilityType != dbOption.orderabilityType ||
            cachedOption.soldInPrePacks != dbOption.soldInPrePacks
    }

    private fun hasScheduleMismatch(
        cachedOption: LayoutProductOption,
        dbOption: OptionSnapshot,
    ): Boolean {
        return cachedOption.expectedShipDate != dbOption.expectedShipDateMillis ||
            cachedOption.expectedShipWindowDays != dbOption.expectedShipWindowDays ||
            cachedOption.backorderedUntilDate != dbOption.backorderedUntilDateMillis ||
            cachedOption.stopSellingAt != dbOption.stopSellingAtMillis
    }
}

internal fun List<DbProductOption>.findWireCacheMismatch(
    cachedOptions: List<LayoutProductOption>,
): MismatchReason? {
    if (cachedOptions.size != size) return MismatchReason.OPTION_SET_DIFFERS
    if (isEmpty()) return null

    return ProductOptionsWireCacheMismatchDetector.findMismatch(
        cachedOptions = cachedOptions,
        dbOptions = map { it.toOptionSnapshot() },
    )
}

private fun DbProductOption.toOptionSnapshot(): OptionSnapshot {
    return OptionSnapshot(
        token = token.id,
        version = version,
        state = state,
        lifecycleState = lifecycleState,
        brandAvailability = brandAvailability,
        orderabilityType = orderabilityType,
        soldInPrePacks = soldInPrePacks,
        expectedShipDateMillis = expectedShipDate?.millis,
        expectedShipWindowDays = expectedShipWindowDays?.toLong(),
        backorderedUntilDateMillis = backorderedUntilDate?.millis,
        stopSellingAtMillis = stopSellingAt?.millis,
    )
}
