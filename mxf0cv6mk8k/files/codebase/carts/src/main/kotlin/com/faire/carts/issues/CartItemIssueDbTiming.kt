package com.faire.carts.issues

import com.faire.carts.metrics.CartItemIssueDbCostStage
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.queryinterceptor.QueryInterceptor
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.util.EnumMap

private val currentMeasurement = ThreadLocal<Measurement>()
private val slowLogger = SlowLogger(Logger.getLogger(ProductArea.CART))

private class Measurement(
    val subStageNanos: MutableMap<CartItemIssueDbCostStage, Long>? = null,
) {
    var statementStartedAt: Long? = null
    var statementNanos: Long = 0
    var nestedSubStageQueryNanos: Long = 0
    var nestedSubStageWallNanos: Long = 0
}

@Singleton
internal class CartItemIssueDbTiming @Inject constructor(private val clock: Clock) : QueryInterceptor {
    override fun beforeQueryRun(beforeQueryRunParam: QueryInterceptor.BeforeQueryRunParam) {
        currentMeasurement.get()?.statementStartedAt = clock.nanoTime()
    }

    override fun afterQueryRun(afterQueryRunParam: QueryInterceptor.AfterQueryRunParam) {
        val measurement = currentMeasurement.get() ?: return
        val startedAt = measurement.statementStartedAt ?: return
        measurement.statementNanos += clock.nanoTime() - startedAt
        measurement.statementStartedAt = null
    }

    fun <T> measure(record: (queryNanos: Long, transactionNanos: Long) -> Unit, operation: () -> T): T {
        return measureInternal(record = record, recordSubStages = null, operation = operation)
    }

    fun <T> measure(
        record: (queryNanos: Long, transactionNanos: Long) -> Unit,
        recordSubStages: (Map<CartItemIssueDbCostStage, Long>) -> Unit,
        operation: () -> T,
    ): T {
        return measureInternal(record = record, recordSubStages = recordSubStages, operation = operation)
    }

    private fun <T> measureInternal(
        record: (queryNanos: Long, transactionNanos: Long) -> Unit,
        recordSubStages: ((Map<CartItemIssueDbCostStage, Long>) -> Unit)?,
        operation: () -> T,
    ): T {
        val previous = currentMeasurement.get()
        val subStageNanos = if (recordSubStages != null) {
            EnumMap<CartItemIssueDbCostStage, Long>(CartItemIssueDbCostStage::class.java)
        } else {
            null
        }
        val measurement = Measurement(subStageNanos)
        currentMeasurement.set(measurement)
        val startedAt = clock.nanoTime()
        try {
            return operation()
        } finally {
            val elapsed = clock.nanoTime() - startedAt
            if (previous == null) {
                currentMeasurement.remove()
            } else {
                previous.statementNanos += measurement.statementNanos
                currentMeasurement.set(previous)
            }
            try {
                record(measurement.statementNanos, elapsed)
                if (recordSubStages != null && subStageNanos != null) {
                    recordSubStages(subStageNanos)
                }
            } catch (e: Exception) {
                if (e is InterruptedException) Thread.currentThread().interrupt()
                slowLogger.warn("cart-item-issue-db-timing", e) { "Could not record cart item issue DB timing" }
            }
        }
    }

    fun <T> measureSubStage(
        queryStage: CartItemIssueDbCostStage,
        wallStage: CartItemIssueDbCostStage,
        operation: () -> T,
    ): T {
        val parent = currentMeasurement.get() ?: return operation()
        val subStageNanos = parent.subStageNanos ?: return operation()
        val measurement = Measurement(subStageNanos)
        currentMeasurement.set(measurement)
        val startedAt = clock.nanoTime()
        try {
            return operation()
        } finally {
            val elapsed = clock.nanoTime() - startedAt
            currentMeasurement.set(parent)
            parent.statementNanos += measurement.statementNanos
            parent.nestedSubStageQueryNanos += measurement.statementNanos
            parent.nestedSubStageWallNanos += elapsed
            subStageNanos.addNanos(queryStage, measurement.statementNanos - measurement.nestedSubStageQueryNanos)
            subStageNanos.addNanos(wallStage, elapsed - measurement.nestedSubStageWallNanos)
        }
    }
}

private fun MutableMap<CartItemIssueDbCostStage, Long>.addNanos(stage: CartItemIssueDbCostStage, nanos: Long) {
    this[stage] = (this[stage] ?: 0L) + nanos
}
