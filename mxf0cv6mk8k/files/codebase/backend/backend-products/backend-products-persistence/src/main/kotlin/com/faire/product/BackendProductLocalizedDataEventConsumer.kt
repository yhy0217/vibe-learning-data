// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.catalogs.events.replication.EnsureProductReplicationFromCatalogsService
import com.faire.catalogs.products.ProductLocalizedDataEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val CHUNK_SIZE = 100

@TagProductArea(ProductArea.TRANSLATIONS)
@Singleton
internal class BackendProductLocalizedDataEventConsumer @Inject constructor(
    private val ensureProductReplicationFromCatalogsService: EnsureProductReplicationFromCatalogsService,
) : BatchReplicatedEntityEventConsumer<
    DbBackendProduct.DbLocalizedData,
    ProductLocalizedDataEvent,
    BackendProductLocalizedDataEventConsumer.ProductLocalizedDataKey,
    >() {

    override fun toEntityKey(event: ProductLocalizedDataEvent): ProductLocalizedDataKey {
        return ProductLocalizedDataKey(event.parentToken, event.localeKey.toLocaleId())
    }

    override fun shouldConsume(event: ProductLocalizedDataEvent): Boolean = true

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<ProductLocalizedDataKey>,
    ): Map<ProductLocalizedDataKey, DbBackendProduct.DbLocalizedData> {
        return entityKeys.asSequence()
            .chunked(CHUNK_SIZE) { chunk ->
                val productTokens = chunk.map { it.productToken }

                val localeIds = chunk.map { it.localeId }

                session.createYawnCriteria(DbBackendProduct_DbLocalizedDataTable) { localizedData ->
                    val products = join(localizedData.product)
                    addIn(products.token, productTokens)
                    addIn(localizedData.localeId, localeIds)
                }.list()
            }
            .flatten()
            .associateBy {
                ProductLocalizedDataKey(it.product.token, it.localeId)
            }
    }

    override fun beforeUpdate(events: List<ProductLocalizedDataEvent>) {
        // In order to ensure that we can sync the [events], we forcibly synchronize the products. We require this because
        // the join is an `id` join rather than token. Thus, it can't be lazily satisfied.
        val productTokens = events.mapToSet { it.parentToken }
        ensureProductReplicationFromCatalogsService.checkAndAttemptProductsReplication(productTokens)
    }

    internal data class ProductLocalizedDataKey(
        val productToken: Token<PRODUCT>,
        val localeId: String,
    )
}
