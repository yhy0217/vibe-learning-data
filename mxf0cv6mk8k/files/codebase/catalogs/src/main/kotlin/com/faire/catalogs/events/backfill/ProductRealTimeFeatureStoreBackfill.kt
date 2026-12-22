package com.faire.catalogs.events.backfill

import app.cash.backfila.client.NoParameters
import com.faire.backfila.client.BackfillConfig
import com.faire.backfila.client.MovedFrom
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductTable
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.WireAdapter
import com.faire.core.common.NotifyAfter
import com.faire.core.env.ServiceName
import com.faire.core.event.DirectEventPublisher
import com.faire.core.event.ForBackfillOnly
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.entity_backfill.YawnExposedEntityBackfill
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Loads products into inference's DynamoDB and Redis real-time feature stores by sending their product events to
 * every inference product consumer except the Scylla one, so Scylla isn't rewritten.
 */
@MovedFrom("com.faire.catalogs.events.ProductRealTimeFeatureStoreBackfill")
@Singleton
@TagProductArea(ProductArea.INFERENCE_SERVICE)
@NotifyAfter("2027-02-19")
internal class ProductRealTimeFeatureStoreBackfill @Inject constructor(
    private val transactor: Transactor,
    private val clock: Clock,
    private val wireAdapter: WireAdapter,
    @ForBackfillOnly private val directEventPublisher: DirectEventPublisher,
) : YawnExposedEntityBackfill<DbCatalogProduct, PRODUCT>() {
    override fun criteria(session: ReadSession): EntityYawnQueryBuilder<DbCatalogProduct, *> {
        return session.createYawnCriteria(DbCatalogProductTable)
    }

    override fun runBatch(keys: List<Token<PRODUCT>>, config: BackfillConfig<NoParameters>) {
        val events = transactor.callReplicaReadOnly { session ->
            session.createYawnCriteria(DbCatalogProductTable) { products -> addIn(products.token, keys) }
                .list()
                .map { it.getEvent(wireAdapter) }
        }
        if (config.dryRun || events.isEmpty()) return

        directEventPublisher.publishBatch(
            targetServiceName = ServiceName("inference"),
            events = events,
            publishedAt = clock.currentDateTime(),
            excludedConsumerNames = setOf("com.faire.inference.real_time_features.consumer.ProductEventConsumer"),
        )
    }

    override fun backfill(session: WriteSession, entity: DbCatalogProduct, dryRun: Boolean) {
        error("runBatch publishes the whole batch")
    }
}
