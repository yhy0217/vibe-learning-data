package com.faire.catalogs.localization.backfill

import app.cash.backfila.client.NoParameters
import com.faire.backfila.client.Backfill
import com.faire.backfila.client.BackfillConfig
import com.faire.backfila.client.PartitionProvider
import com.faire.backfila.client.UnshardedPartitionProvider
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.TypedCriteria
import com.faire.persistence.asTypedCriteria
import com.faire.translator.client.ForTranslationBackfill
import com.faire.translator.client.TranslationClient
import com.faire.translator.client.WriteTranslationForLocaleRequestData
import com.faire.translator.client.WriteTranslationStatus
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder

internal abstract class CatalogEntityUserTranslationsToDynamoBackfill<T : DbEntity>(
    private val transactor: Transactor,
    @ForTranslationBackfill private val translationClient: TranslationClient,
) : Backfill<T, Id<T>, NoParameters>() {
    override fun partitionProvider(): PartitionProvider = UnshardedPartitionProvider(transactor, useReplica = true)

    override fun backfillCriteria(
        session: ReadSession,
        config: BackfillConfig<NoParameters>,
    ): TypedCriteria<T> = criteria(session).asTypedCriteria()

    protected abstract fun criteria(session: ReadSession): EntityYawnQueryBuilder<T, *>

    protected abstract fun buildRequests(
        session: ReadSession,
        entity: T,
    ): List<WriteTranslationForLocaleRequestData>

    override fun runBatch(keys: List<Id<T>>, config: BackfillConfig<NoParameters>) {
        if (config.dryRun) return

        val requestsByEntity = transactor.callPrimaryReadOnly { session ->
            keys.map { id ->
                buildRequests(
                    session = session,
                    entity = session.load(entityClass(config), id),
                )
            }
        }

        for (requests in requestsByEntity) { writeRequests(requests) }
    }

    private fun writeRequests(requests: List<WriteTranslationForLocaleRequestData>) {
        if (requests.isEmpty()) return

        // REJECTED_STALE_VERSION is expected: a newer source-entity version already won the write, so
        // the Dynamo row is already correct and the rejection is benign. Only FAILED signals a transient
        // Dynamo error worth failing the batch (Backfila will retry it).
        val failures = translationClient.writeTranslationForLocale(requests)
            .filter { it.requestStatus == WriteTranslationStatus.FAILED }
        require(failures.isEmpty()) {
            "DynamoDB backfill write failed: $failures"
        }
    }
}
