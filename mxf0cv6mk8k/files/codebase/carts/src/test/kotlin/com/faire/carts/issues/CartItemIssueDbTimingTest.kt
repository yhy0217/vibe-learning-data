package com.faire.carts.issues

import com.faire.carts.metrics.CartItemIssueDbCostStage
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.queryinterceptor.QueryInterceptor
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.lang.reflect.Proxy
import java.sql.Statement

@TagProductArea(ProductArea.CART)
internal class CartItemIssueDbTimingTest {
    private var nowNanos = 0L
    private val fakeClock = object : Clock() {
        override fun nanoTime(): Long = nowNanos
    }
    private val timing = CartItemIssueDbTiming(fakeClock)
    private val dummyStatement = Proxy.newProxyInstance(
        Statement::class.java.classLoader,
        arrayOf(Statement::class.java),
    ) { _, _, _ -> null } as Statement

    @Test
    fun `recording failure does not replace a successful result`() {
        val result = timing.measure(record = { _, _ -> error("metric failed") }) { "result" }

        assertThat(result).isEqualTo("result")
    }

    @Test
    fun `recording failure does not mask an operation failure`() {
        val operationFailure = IllegalStateException("operation failed")

        assertThatThrownBy {
            timing.measure(record = { _, _ -> error("metric failed") }) { throw operationFailure }
        }.isSameAs(operationFailure)
    }

    @Test
    fun `measureSubStage splits query and wall time by sub-stage and preserves outer total`() {
        var outerQueryNanos = -1L
        var outerTransactionNanos = -1L
        var recordedSubStages: Map<CartItemIssueDbCostStage, Long> = mapOf()

        val result = timing.measure(
            record = { queryNanos, transactionNanos ->
                outerQueryNanos = queryNanos
                outerTransactionNanos = transactionNanos
            },
            recordSubStages = { recordedSubStages = it },
        ) {
            timing.measureSubStage(
                CartItemIssueDbCostStage.RECALCULATION_LOAD_QUERY,
                CartItemIssueDbCostStage.RECALCULATION_LOAD_WALL,
            ) {
                simulateQuery(durationNanos = 100L)
                nowNanos += 20L
            }

            timing.measureSubStage(
                CartItemIssueDbCostStage.RECALCULATION_RESTRICTIONS_QUERY,
                CartItemIssueDbCostStage.RECALCULATION_RESTRICTIONS_WALL,
            ) {
                simulateQuery(durationNanos = 300L)
                nowNanos += 50L
            }

            timing.measureSubStage(
                CartItemIssueDbCostStage.RECALCULATION_RESTRICTIONS_QUERY,
                CartItemIssueDbCostStage.RECALCULATION_RESTRICTIONS_WALL,
            ) {
                simulateQuery(durationNanos = 200L)
                nowNanos += 10L
            }

            timing.measureSubStage(
                CartItemIssueDbCostStage.RECALCULATION_STOCK_PRICE_QUERY,
                CartItemIssueDbCostStage.RECALCULATION_STOCK_PRICE_WALL,
            ) {
                simulateQuery(durationNanos = 150L)
                nowNanos += 30L
            }

            timing.measureSubStage(
                CartItemIssueDbCostStage.RECALCULATION_OTHER_VALIDATORS_QUERY,
                CartItemIssueDbCostStage.RECALCULATION_OTHER_VALIDATORS_WALL,
            ) {
                simulateQuery(durationNanos = 60L)
                nowNanos += 15L
            }

            timing.measureSubStage(
                CartItemIssueDbCostStage.RECALCULATION_PERSISTENCE_QUERY,
                CartItemIssueDbCostStage.RECALCULATION_PERSISTENCE_WALL,
            ) {
                simulateQuery(durationNanos = 400L)
                nowNanos += 40L
            }

            simulateQuery(durationNanos = 50L)
            "done"
        }

        assertThat(result).isEqualTo("done")
        assertThat(outerQueryNanos).isEqualTo(1_260L)
        assertThat(outerTransactionNanos).isEqualTo(1_425L)
        assertThat(recordedSubStages).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                CartItemIssueDbCostStage.RECALCULATION_LOAD_QUERY to 100L,
                CartItemIssueDbCostStage.RECALCULATION_LOAD_WALL to 120L,
                CartItemIssueDbCostStage.RECALCULATION_RESTRICTIONS_QUERY to 500L,
                CartItemIssueDbCostStage.RECALCULATION_RESTRICTIONS_WALL to 560L,
                CartItemIssueDbCostStage.RECALCULATION_STOCK_PRICE_QUERY to 150L,
                CartItemIssueDbCostStage.RECALCULATION_STOCK_PRICE_WALL to 180L,
                CartItemIssueDbCostStage.RECALCULATION_OTHER_VALIDATORS_QUERY to 60L,
                CartItemIssueDbCostStage.RECALCULATION_OTHER_VALIDATORS_WALL to 75L,
                CartItemIssueDbCostStage.RECALCULATION_PERSISTENCE_QUERY to 400L,
                CartItemIssueDbCostStage.RECALCULATION_PERSISTENCE_WALL to 440L,
            ),
        )
    }

    @Test
    fun `nested sub-stage time is carved out of its enclosing sub-stage`() {
        var outerQueryNanos = -1L
        var outerTransactionNanos = -1L
        var recordedSubStages: Map<CartItemIssueDbCostStage, Long> = mapOf()

        timing.measure(
            record = { queryNanos, transactionNanos ->
                outerQueryNanos = queryNanos
                outerTransactionNanos = transactionNanos
            },
            recordSubStages = { recordedSubStages = it },
        ) {
            timing.measureSubStage(
                CartItemIssueDbCostStage.RECALCULATION_LOAD_QUERY,
                CartItemIssueDbCostStage.RECALCULATION_LOAD_WALL,
            ) {
                simulateQuery(durationNanos = 100L)
                nowNanos += 20L
                timing.measureSubStage(
                    CartItemIssueDbCostStage.RECALCULATION_STOCK_PRICE_QUERY,
                    CartItemIssueDbCostStage.RECALCULATION_STOCK_PRICE_WALL,
                ) {
                    simulateQuery(durationNanos = 300L)
                    nowNanos += 30L
                }
                simulateQuery(durationNanos = 50L)
            }
        }

        assertThat(outerQueryNanos).isEqualTo(450L)
        assertThat(outerTransactionNanos).isEqualTo(500L)
        assertThat(recordedSubStages).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                CartItemIssueDbCostStage.RECALCULATION_LOAD_QUERY to 150L,
                CartItemIssueDbCostStage.RECALCULATION_LOAD_WALL to 170L,
                CartItemIssueDbCostStage.RECALCULATION_STOCK_PRICE_QUERY to 300L,
                CartItemIssueDbCostStage.RECALCULATION_STOCK_PRICE_WALL to 330L,
            ),
        )
    }

    @Test
    fun `measureSubStage is a no-op outside a sub-stage-enabled measurement`() {
        val unmeasured = timing.measureSubStage(
            CartItemIssueDbCostStage.RECALCULATION_RESTRICTIONS_QUERY,
            CartItemIssueDbCostStage.RECALCULATION_RESTRICTIONS_WALL,
        ) {
            simulateQuery(durationNanos = 100L)
            "ok"
        }
        assertThat(unmeasured).isEqualTo("ok")

        var outerQueryNanos = -1L
        timing.measure(record = { queryNanos, _ -> outerQueryNanos = queryNanos }) {
            timing.measureSubStage(
                CartItemIssueDbCostStage.RECALCULATION_RESTRICTIONS_QUERY,
                CartItemIssueDbCostStage.RECALCULATION_RESTRICTIONS_WALL,
            ) {
                simulateQuery(durationNanos = 250L)
            }
        }
        assertThat(outerQueryNanos).isEqualTo(250L)
    }

    @Test
    fun `nested measure propagates query time to outer measurement`() {
        var outerQueryNanos = -1L
        var innerQueryNanos = -1L

        timing.measure(record = { queryNanos, _ -> outerQueryNanos = queryNanos }) {
            simulateQuery(durationNanos = 75L)
            timing.measure(record = { queryNanos, _ -> innerQueryNanos = queryNanos }) {
                simulateQuery(durationNanos = 125L)
            }
        }

        assertThat(innerQueryNanos).isEqualTo(125L)
        assertThat(outerQueryNanos).isEqualTo(200L)
    }

    private fun simulateQuery(durationNanos: Long) {
        timing.beforeQueryRun(
            QueryInterceptor.BeforeQueryRunParam(
                sql = "SELECT 1",
                originalSql = "SELECT 1",
                statement = dummyStatement,
            ),
        )
        nowNanos += durationNanos
        timing.afterQueryRun(
            QueryInterceptor.AfterQueryRunParam(
                sql = "SELECT 1",
                originalSql = "SELECT 1",
                getResults = { listOf() },
                batchSize = null,
                succeeded = true,
                rowsAffected = null,
            ),
        )
    }
}
