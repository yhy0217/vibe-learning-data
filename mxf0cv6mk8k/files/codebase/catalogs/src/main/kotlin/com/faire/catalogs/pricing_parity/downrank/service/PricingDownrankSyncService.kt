package com.faire.catalogs.pricing_parity.downrank.service

import com.faire.catalogs.persistence.pricing_parity.downrank.entities.DbPricingDownrankProductSignal
import com.faire.catalogs.persistence.pricing_parity.downrank.entities.PricingDownrankScores
import com.faire.catalogs.persistence.pricing_parity.downrank.entities.PricingDownrankSignal
import com.faire.catalogs.persistence.pricing_parity.downrank.queries.PricingDownrankProductSignalQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

private const val ID_LOOKUP_CHUNK_SIZE = 500

/** Result of applying a [PricingDownrankSyncPlan] across catalogs persistence and the derived sink. */
data class PricingDownrankSyncResult(
    val plan: PricingDownrankSyncPlan,
    val writeResult: PricingDownrankWriteResult,
    val writtenActiveScoresByProductToken: Map<Token<PRODUCT>, Long>,
    val writtenLiftedProductTokens: Set<Token<PRODUCT>>,
    val deletedSignalRowCount: Int,
)

/**
 * Thrown when [PricingDownrankScoreWriter.write] reports one or more failed product writes so
 * partial sink failures never silently succeed. When applying a plan, succeeded lift deletions
 * have already been committed and failed lifts remain persisted in catalogs for safe retry.
 */
class PricingDownrankSyncPartialFailureException(
    val result: PricingDownrankSyncResult,
) : RuntimeException(
    buildString {
        append(
            "Pricing downrank sync failed to write ${result.writeResult.failedProductTokens.size} " +
                "product(s) to derived sink",
        )
        val causeMessage = result.writeResult.cause?.message
        if (!causeMessage.isNullOrBlank()) {
            append(": ")
            append(causeMessage)
        }
    },
    result.writeResult.cause,
) {
    val failedProductTokens: Set<Token<PRODUCT>>
        get() = result.writeResult.failedProductTokens
}

/**
 * Combines pluggable [PricingDownrankSignalSource]s into catalogs' authoritative per-signal state
 * and writes combined max scores (plus `score = 0` lifts) to a [PricingDownrankScoreWriter]
 * outside any database transaction.
 *
 * Uses a two-phase DB protocol around the external sink write so retries are safe under partial
 * active writes, partial lifts, and stale plans:
 * 1. Upsert active signal rows on primary (preserving `first_flagged_at`), verify drops against
 *    primary `(id, version)`, and derive all planned sink writes from the remaining primary signals.
 * 2. Write active (`1..99`) and lifted (`0`) product scores to the sink outside any transaction.
 * 3. Delete verified drops for successful writes, then make one corrective write for lifts whose
 *    products still have primary signals. The corrective write is not fenced against later writes.
 */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
class PricingDownrankSyncService @Inject internal constructor(
    private val transactor: Transactor,
    private val signalFactory: DbPricingDownrankProductSignal.Factory,
) {

    fun computePlan(
        session: ReadSession,
        sources: Collection<PricingDownrankSignalSource>,
        now: DateTime,
        brandTokens: Set<Token<BRAND>>? = null,
    ): PricingDownrankSyncPlan {
        require(sources.isNotEmpty()) {
            "At least one PricingDownrankSignalSource is required"
        }

        val incomingBySignal = linkedMapOf<PricingDownrankSignal, List<PricingDownrankSignalCandidate>>()
        for (source in sources) {
            require(source.signal !in incomingBySignal) {
                "Duplicate PricingDownrankSignalSource registered for signal ${source.signal.id}"
            }
            if (brandTokens != null && brandTokens.isEmpty()) {
                incomingBySignal[source.signal] = listOf()
            } else {
                incomingBySignal[source.signal] = source.fetchFlaggedProducts(
                    session = session,
                    now = now,
                    brandTokens = brandTokens,
                )
            }
        }

        val existingRows = when {
            brandTokens == null -> PricingDownrankProductSignalQueries.findAll(session)
            brandTokens.isEmpty() -> listOf()
            else -> PricingDownrankProductSignalQueries.findByBrandTokens(session, brandTokens)
        }.map { dbSignal ->
            ExistingDownrankSignalSnapshot(
                id = dbSignal.id,
                version = dbSignal.version,
                productToken = dbSignal.productToken,
                brandToken = dbSignal.brandToken,
                signal = dbSignal.downrankSignal,
                score = dbSignal.score,
                firstFlaggedAt = dbSignal.firstFlaggedAt,
            )
        }

        return PricingDownrankSyncPlanner.plan(
            existingRows = existingRows,
            incomingBySignal = incomingBySignal,
            now = now,
            brandTokens = brandTokens,
        )
    }

    fun applyPlan(
        plan: PricingDownrankSyncPlan,
        writer: PricingDownrankScoreWriter,
    ): PricingDownrankSyncResult {
        if (!plan.hasDynamoWrites && plan.upserts.isEmpty() && plan.drops.isEmpty()) {
            return PricingDownrankSyncResult(
                plan = plan,
                writeResult = PricingDownrankWriteResult(),
                writtenActiveScoresByProductToken = mapOf(),
                writtenLiftedProductTokens = setOf(),
                deletedSignalRowCount = 0,
            )
        }

        val prepared = prepareSinkWriteOnPrimary(plan)

        val initialWrite = writeScores(
            writer = writer,
            now = plan.evaluatedAt,
            activeScores = prepared.activeScoresByProductToken,
            liftedProducts = prepared.liftedProductTokens,
        )
        val dropsToDelete = prepared.validDrops.filter { it.productToken !in initialWrite.failedProductTokens }
        val deletedCount = if (dropsToDelete.isEmpty()) {
            0
        } else {
            deleteVerifiedDrops(dropsToDelete)
        }
        val repairScores = findActiveScoresOnPrimary(prepared.liftedProductTokens - initialWrite.failedProductTokens)
        val repairWrite = writeScores(writer, plan.evaluatedAt, repairScores, setOf())
        val writeResult = PricingDownrankWriteResult(
            failedProductTokens = initialWrite.failedProductTokens + repairWrite.failedProductTokens,
            cause = initialWrite.cause ?: repairWrite.cause,
        )

        val result = PricingDownrankSyncResult(
            plan = plan,
            writeResult = writeResult,
            writtenActiveScoresByProductToken =
            (prepared.activeScoresByProductToken + repairScores) - writeResult.failedProductTokens,
            writtenLiftedProductTokens = prepared.liftedProductTokens - repairScores.keys - writeResult.failedProductTokens,
            deletedSignalRowCount = deletedCount,
        )
        return result.requireCompleteWrite()
    }

    internal fun refreshCurrentScores(
        plan: PricingDownrankSyncPlan,
        writer: PricingDownrankScoreWriter,
    ): PricingDownrankSyncResult {
        val activeScores = transactor.callPrimaryReadOnly { session ->
            PricingDownrankProductSignalQueries.findAll(session)
                .groupingBy { it.productToken }
                .fold(0L) { highest, row -> maxOf(highest, row.score) }
        }
        val writeResult = writeScores(writer, plan.evaluatedAt, activeScores, setOf())
        return PricingDownrankSyncResult(
            plan = plan,
            writeResult = writeResult,
            writtenActiveScoresByProductToken = activeScores - writeResult.failedProductTokens,
            writtenLiftedProductTokens = setOf(),
            deletedSignalRowCount = 0,
        ).requireCompleteWrite()
    }

    private fun PricingDownrankSyncResult.requireCompleteWrite(): PricingDownrankSyncResult {
        if (writeResult.hasFailures) throw PricingDownrankSyncPartialFailureException(this)
        return this
    }

    private fun prepareSinkWriteOnPrimary(plan: PricingDownrankSyncPlan): PreparedSinkWrite {
        return transactor.callPrimary { session ->
            val affectedProducts = buildSet {
                addAll(plan.activeScoresByProductToken.keys)
                plan.upserts.forEach { add(it.productToken) }
                plan.drops.forEach { add(it.productToken) }
            }
            val primaryRowsByProduct = PricingDownrankProductSignalQueries
                .findByProductTokens(session, affectedProducts)
                .groupBy { it.productToken }
                .mapValues { (_, rows) -> rows.associateBy { it.downrankSignal }.toMutableMap() }
                .toMutableMap()

            for (upsert in plan.upserts) {
                val productSignals = primaryRowsByProduct.getOrPut(upsert.productToken) { mutableMapOf() }
                val dbExisting = productSignals[upsert.signal]
                if (dbExisting == null) {
                    val dbCreated = signalFactory.create(
                        session = session,
                        productToken = upsert.productToken,
                        brandToken = upsert.brandToken,
                        downrankSignal = upsert.signal,
                        score = upsert.score,
                        firstFlaggedAt = upsert.firstFlaggedAt,
                    )
                    productSignals[upsert.signal] = dbCreated
                } else if (dbExisting.updateScoreAndBrand(score = upsert.score, brandToken = upsert.brandToken)) {
                    session.update(dbExisting)
                }
            }

            val validDrops = mutableListOf<DownrankSignalDrop>()
            val validDropKeys = mutableSetOf<Pair<Token<PRODUCT>, PricingDownrankSignal>>()
            val productsWithValidDrops = mutableSetOf<Token<PRODUCT>>()
            for (drop in plan.drops) {
                val dbExisting = primaryRowsByProduct[drop.productToken]?.get(drop.signal)
                if (dbExisting != null && dbExisting.id == drop.id && dbExisting.version == drop.version) {
                    validDrops += drop
                    validDropKeys += drop.productToken to drop.signal
                    productsWithValidDrops += drop.productToken
                }
            }

            val effectiveActiveScores = mutableMapOf<Token<PRODUCT>, Long>()
            val effectiveLiftedProducts = mutableSetOf<Token<PRODUCT>>()

            for (productToken in affectedProducts) {
                val remainingSignals = primaryRowsByProduct[productToken]
                    ?.values
                    ?.filter { (productToken to it.downrankSignal) !in validDropKeys }
                    .orEmpty()
                if (remainingSignals.isNotEmpty()) {
                    effectiveActiveScores[productToken] = remainingSignals.maxOf { it.score }
                } else if (productToken in productsWithValidDrops) {
                    effectiveLiftedProducts.add(productToken)
                }
            }

            PreparedSinkWrite(
                activeScoresByProductToken = effectiveActiveScores.toMap(),
                liftedProductTokens = effectiveLiftedProducts.toSet(),
                validDrops = validDrops,
            )
        }
    }

    private fun deleteVerifiedDrops(dropsToDelete: List<DownrankSignalDrop>): Int {
        return transactor.callPrimary { session ->
            val dbRowsById = dropsToDelete
                .asSequence()
                .map { it.id }
                .distinct()
                .chunked(ID_LOOKUP_CHUNK_SIZE)
                .flatMap { chunk -> PricingDownrankProductSignalQueries.findByIds(session, chunk).asSequence() }
                .associateBy { it.id }

            var deletedCount = 0
            for (drop in dropsToDelete) {
                val dbRow = dbRowsById[drop.id]
                if (dbRow != null && dbRow.version == drop.version) {
                    session.delete(dbRow)
                    deletedCount += 1
                }
            }
            deletedCount
        }
    }

    private fun findActiveScoresOnPrimary(productTokens: Set<Token<PRODUCT>>): Map<Token<PRODUCT>, Long> {
        if (productTokens.isEmpty()) return mapOf()
        return transactor.callPrimaryReadOnly { session ->
            PricingDownrankProductSignalQueries.findByProductTokens(session, productTokens)
                .groupBy { it.productToken }
                .mapValues { (_, rows) -> rows.maxOf { it.score } }
        }
    }

    private fun writeScores(
        writer: PricingDownrankScoreWriter,
        now: DateTime,
        activeScores: Map<Token<PRODUCT>, Long>,
        liftedProducts: Set<Token<PRODUCT>>,
    ): PricingDownrankWriteResult {
        if (activeScores.isEmpty() && liftedProducts.isEmpty()) return PricingDownrankWriteResult()
        val overlap = activeScores.keys.intersect(liftedProducts)
        check(overlap.isEmpty()) {
            "Products cannot be both active and lifted in the same sync write: $overlap"
        }
        for ((productToken, score) in activeScores) {
            check(score in PricingDownrankScores.MIN_ACTIVE_SCORE..PricingDownrankScores.MAX_ACTIVE_SCORE) {
                "Invalid combined active score $score for product $productToken"
            }
        }
        return writer.write(activeScores, liftedProducts, now)
    }
}

private data class PreparedSinkWrite(
    val activeScoresByProductToken: Map<Token<PRODUCT>, Long>,
    val liftedProductTokens: Set<Token<PRODUCT>>,
    val validDrops: List<DownrankSignalDrop>,
)
