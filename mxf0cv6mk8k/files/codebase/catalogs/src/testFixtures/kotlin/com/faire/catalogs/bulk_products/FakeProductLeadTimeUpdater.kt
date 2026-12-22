package com.faire.catalogs.bulk_products

import com.faire.catalogs.products.api.ProductLeadTimeUpdater
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.proto.data.ProductLeadTimeConfig
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

@Singleton
internal class FakeProductLeadTimeUpdater @Inject constructor() : ProductLeadTimeUpdater {
    data class LeadTimeUpdate(val productToken: Token<PRODUCT>, val leadTimeConfig: ProductLeadTimeConfig?)

    data class ProductLeadTime(
        val lowerBoundLeadTimeDays: Long?,
        val upperBoundLeadTimeDays: Long?,
        val deleted: Boolean,
    )

    private val updates = CopyOnWriteArrayList<LeadTimeUpdate>()
    private val leadTimesByProduct = ConcurrentHashMap<Token<PRODUCT>, ProductLeadTime>()
    private var exceptionProvider: (() -> Throwable)? = null

    override fun updateProductLeadTime(productToken: Token<PRODUCT>, leadTimeConfig: ProductLeadTimeConfig?) {
        updates.add(LeadTimeUpdate(productToken, leadTimeConfig))
        val provider = exceptionProvider
        if (provider != null) throw provider()
        val existing = leadTimesByProduct[productToken]
        if (leadTimeConfig == null) {
            if (existing != null) leadTimesByProduct[productToken] = existing.copy(deleted = true)
        } else {
            leadTimesByProduct[productToken] = ProductLeadTime(
                lowerBoundLeadTimeDays = leadTimeConfig.lowerBoundLeadTimeDays,
                upperBoundLeadTimeDays = leadTimeConfig.upperBoundLeadTimeDays,
                deleted = false,
            )
        }
    }

    fun seed(productToken: Token<PRODUCT>, lowerBoundLeadTimeDays: Long, upperBoundLeadTimeDays: Long) {
        leadTimesByProduct[productToken] = ProductLeadTime(
            lowerBoundLeadTimeDays = lowerBoundLeadTimeDays,
            upperBoundLeadTimeDays = upperBoundLeadTimeDays,
            deleted = false,
        )
    }

    fun throwException(provider: () -> Throwable) {
        exceptionProvider = provider
    }

    fun productLeadTimeOrNull(productToken: Token<PRODUCT>): ProductLeadTime? = leadTimesByProduct[productToken]

    fun reset() {
        updates.clear()
        leadTimesByProduct.clear()
        exceptionProvider = null
    }

    fun takeUpdates(): List<LeadTimeUpdate> {
        val taken = updates.toList()
        updates.clear()
        return taken
    }
}
