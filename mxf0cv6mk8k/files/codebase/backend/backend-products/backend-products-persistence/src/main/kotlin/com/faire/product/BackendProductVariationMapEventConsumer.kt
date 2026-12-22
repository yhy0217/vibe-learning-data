// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.catalogs.events.replication.EnsureProductReplicationFromCatalogsService
import com.faire.catalogs.products.ProductVariationMapEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CATALOGS_MIGRATION)
internal class BackendProductVariationMapEventConsumer @Inject constructor(
    private val jobPublisher: JobPublisher,
    private val ensureProductReplicationFromCatalogsService: EnsureProductReplicationFromCatalogsService,
) : BatchReplicatedEntityEventConsumer<
    DbBackendProductVariationMap,
    ProductVariationMapEvent,
    Token<PRODUCT>,
    >() {
    override fun toEntityKey(event: ProductVariationMapEvent): Token<PRODUCT> = event.productToken

    override fun groupBatches(
        events: Map<Token<PRODUCT>, ProductVariationMapEvent>,
    ): Iterable<Map<Token<PRODUCT>, ProductVariationMapEvent>> = groupOneEntityPerTransaction(events)

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, DbBackendProductVariationMap> {
        return entityKeys
            .flatMap { chunk ->
                session.createYawnCriteria(DbBackendProductVariationMapTable) { variationMaps ->
                    addIn(variationMaps.productToken, chunk)
                }.list()
            }
            .associateBy { it.productToken }
    }

    override fun beforeUpdate(events: List<ProductVariationMapEvent>) {
        // In order to ensure that we can sync the [events], we forcibly synchronize the products. We require this because
        // the join is an `id` join rather than token. Thus, it can't be lazily satisfied.
        val productTokens = events.mapToSet { it.productToken }
        ensureProductReplicationFromCatalogsService.checkAndAttemptProductsReplication(productTokens)
    }

    override fun updateEntities(events: Map<Token<PRODUCT>, ProductVariationMapEvent>) {
        super.updateEntities(events)

        val fetchVariationMapLocalizedDataJobs = events.values.map { event ->
            BackendFetchVariationMapLocalizedDataJob(event.productToken, event.version)
        }

        jobPublisher.publishInBatch(fetchVariationMapLocalizedDataJobs)
    }
}
