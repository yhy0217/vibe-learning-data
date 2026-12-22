package com.faire.product.translation

import app.cash.backfila.client.NoParameters
import com.faire.backfila.client.BackfillConfig
import com.faire.core.common.NotifyAfter
import com.faire.core.localization.LocalizableStringExtractor
import com.faire.core.localization.LocalizationKeyIndexBuilder
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.entity_backfill.YawnBackfill
import com.faire.product.DbBackendProduct
import com.faire.product.DbBackendProductTable
import com.faire.product.ProductQueries
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Builds the localization key index of every published product and writes each batch to
 * [BackendProductLocalizationKeyIndexStore], so batched product reads find the index instead of building it on read.
 * A dry run builds the indexes without writing them.
 */
@Singleton
@TagProductArea(ProductArea.TRANSLATIONS)
@NotifyAfter("2027-03-15")
internal class BackendProductLocalizationKeyIndexBackfill @Inject constructor(
    private val transactor: Transactor,
    private val extractor: LocalizableStringExtractor,
    private val store: BackendProductLocalizationKeyIndexStore,
) : YawnBackfill<DbBackendProduct>() {
    override fun criteria(session: ReadSession): EntityYawnQueryBuilder<DbBackendProduct, *> {
        return session.createYawnCriteria(DbBackendProductTable) { products ->
            addEq(products.states.lifecycleState, PUBLISHED)
        }
    }

    override fun runBatch(keys: List<Id<DbBackendProduct>>, config: BackfillConfig<NoParameters>) {
        val indexes = transactor.callReplicaReadOnly { session ->
            ProductQueries.findByIds(session, keys).associate { product ->
                val entries = product.buildLocalizationKeyIndex(LocalizationKeyIndexBuilder(extractor)).build()
                product.token to store.create(product.token, entries)
            }
        }
        if (config.dryRun) return

        store.putAllBlocking(indexes)
    }

    override fun backfill(session: WriteSession, entity: DbBackendProduct, dryRun: Boolean) {
        error("runBatch indexes the whole batch")
    }
}
