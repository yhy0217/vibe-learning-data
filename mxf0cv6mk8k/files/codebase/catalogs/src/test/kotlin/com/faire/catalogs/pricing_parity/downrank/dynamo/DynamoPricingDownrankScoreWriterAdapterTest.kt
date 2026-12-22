package com.faire.catalogs.pricing_parity.downrank.dynamo

import com.faire.catalogs.pricing_parity.downrank.service.DynamoPricingDownrankScoreWriter
import com.faire.catalogs.pricing_parity.downrank.service.DynamoPricingDownrankScoreWriterAdapter
import com.faire.catalogs.pricing_parity.downrank.service.DynamoPricingDownrankWriteException
import com.faire.catalogs.pricing_parity.downrank.service.PricingDownrankProductsTableDef
import com.faire.catalogs.pricing_parity.downrank.service.PricingDownrankSyncPartialFailureException
import com.faire.catalogs.pricing_parity.downrank.service.PricingDownrankSyncPlan
import com.faire.catalogs.pricing_parity.downrank.service.PricingDownrankSyncResult
import com.faire.catalogs.pricing_parity.downrank.service.PricingDownrankWriteResult
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.env.Env
import com.faire.core.env.RealEnv
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.vendor.amazon.dynamodb.DynamoDBKey
import com.faire.vendor.amazon.dynamodb.FaireDynamoDBClient
import com.faire.vendor.amazon.dynamodb.FakeFaireDynamoDBClient
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import software.amazon.awssdk.services.dynamodb.model.ResourceNotFoundException
import software.amazon.awssdk.services.dynamodb.model.WriteRequest
import java.util.stream.Stream

private val NOW = DateTime.parse("2026-12-14T21:00:00.000Z")

@TagProductArea(ProductArea.PRICING_PARITY)
internal class DynamoPricingDownrankScoreWriterAdapterTest {

    @Test
    fun `adapts exact partial failure including skipped batches and preserves original write exception as cause`() {
        val fakeDynamo = FakeFaireDynamoDBClient()
        val env = RealEnv(name = Env.PRODUCTION, infrastructureName = Env.PRODUCTION)
        val tableName = PricingDownrankProductsTableDef.entry.getTableName(env)
        fakeDynamo.createTable(tableName, PricingDownrankProductsTableDef.entry.getKeySchema())

        var batchCalls = 0
        val fatalCause = ResourceNotFoundException.builder().message("table missing").build()
        val faultClient = object : FaireDynamoDBClient by fakeDynamo {
            override fun batchPutItems(
                tableName: String,
                entries: Map<DynamoDBKey, Map<String, Any?>>,
                unprocessedCallback: (Map<String, List<WriteRequest>>) -> Unit,
            ) {
                batchCalls += 1
                if (batchCalls == 1) {
                    fakeDynamo.batchPutItems(tableName, entries, unprocessedCallback)
                } else {
                    throw fatalCause
                }
            }
        }
        val transactor = mockk<Transactor> {
            every { inTransaction() } returns false
        }
        val dynamoWriter = DynamoPricingDownrankScoreWriter(
            dynamoDBClient = faultClient,
            transactor = transactor,
            clock = TestClock(NOW),
            env = env,
        )
        val adapter = DynamoPricingDownrankScoreWriterAdapter(dynamoWriter)

        val products = (1..60).map { Token.generate<PRODUCT>() }
        val activeScores = products.associateWith { 99L }

        val result = adapter.write(
            activeScoresByProductToken = activeScores,
            liftedProductTokens = setOf(),
            now = NOW,
        )

        val expectedFailed = products.drop(FaireDynamoDBClient.MAX_BATCH_PUT_SIZE).toSet()
        assertThat(result.failedProductTokens).containsExactlyInAnyOrderElementsOf(expectedFailed)
        assertThat(result.cause).isInstanceOf(DynamoPricingDownrankWriteException::class.java)
        val writeException = result.cause as DynamoPricingDownrankWriteException
        assertThat(writeException.tableName).isEqualTo(tableName)
        assertThat(writeException.attemptedCount).isEqualTo(60)
        assertThat(writeException.writtenCount).isEqualTo(25)
        assertThat(writeException.failedProductTokens).containsExactlyInAnyOrderElementsOf(expectedFailed)
        assertThat(writeException.cause).isSameAs(fatalCause)

        val syncFailure = PricingDownrankSyncPartialFailureException(
            PricingDownrankSyncResult(
                plan = PricingDownrankSyncPlan(
                    evaluatedAt = NOW,
                    brandTokens = null,
                    evaluatedSignals = setOf(),
                    activeScoresByProductToken = activeScores,
                    liftedProductTokens = setOf(),
                    addedProductTokens = activeScores.keys,
                    previousActiveProductCount = 0,
                    activeProductCountBySignal = mapOf(),
                    upserts = listOf(),
                    drops = listOf(),
                ),
                writeResult = result,
                writtenActiveScoresByProductToken = activeScores - expectedFailed,
                writtenLiftedProductTokens = setOf(),
                deletedSignalRowCount = 0,
            ),
        )
        assertThat(syncFailure).hasCause(writeException).hasRootCause(fatalCause)
    }

    @Test
    fun `returns empty PricingDownrankWriteResult when dynamo writer succeeds`() {
        val fakeDynamo = FakeFaireDynamoDBClient()
        val env = RealEnv(name = Env.PRODUCTION, infrastructureName = Env.PRODUCTION)
        val tableName = PricingDownrankProductsTableDef.entry.getTableName(env)
        fakeDynamo.createTable(tableName, PricingDownrankProductsTableDef.entry.getKeySchema())
        val transactor = mockk<Transactor> {
            every { inTransaction() } returns false
        }
        val adapter = DynamoPricingDownrankScoreWriterAdapter(
            DynamoPricingDownrankScoreWriter(
                dynamoDBClient = fakeDynamo,
                transactor = transactor,
                clock = TestClock(NOW),
                env = env,
            ),
        )
        val productToken = Token.generate<PRODUCT>()

        val result = adapter.write(
            activeScoresByProductToken = mapOf(productToken to 99L),
            liftedProductTokens = setOf(),
            now = NOW,
        )

        assertThat(result).isEqualTo(PricingDownrankWriteResult())
    }

    @ParameterizedTest
    @MethodSource("inexactFailures")
    fun `propagates DynamoPricingDownrankWriteException directly when failure set is inexact`(
        inexact: DynamoPricingDownrankWriteException,
    ) {
        val stubWriter = mockk<DynamoPricingDownrankScoreWriter>()
        val adapter = DynamoPricingDownrankScoreWriterAdapter(stubWriter)
        every { stubWriter.write(any(), any(), any()) } throws inexact

        assertThatThrownBy {
            adapter.write(
                activeScoresByProductToken = mapOf(INEXACT_PRODUCT_A to 99L),
                liftedProductTokens = setOf(INEXACT_PRODUCT_B),
                now = NOW,
            )
        }.isSameAs(inexact)
    }

    companion object {
        private val INEXACT_PRODUCT_A = Token.generate<PRODUCT>()
        private val INEXACT_PRODUCT_B = Token.generate<PRODUCT>()
        private val INEXACT_UNKNOWN_PRODUCT = Token.generate<PRODUCT>()

        @JvmStatic
        fun inexactFailures(): Stream<Arguments> = Stream.of(
            Arguments.of(
                DynamoPricingDownrankWriteException(
                    tableName = "staging.shared.pricing_downrank_products",
                    attemptedCount = 2,
                    writtenCount = 2,
                    failedProductTokens = setOf(),
                    message = "empty failed tokens",
                ),
            ),
            Arguments.of(
                DynamoPricingDownrankWriteException(
                    tableName = "staging.shared.pricing_downrank_products",
                    attemptedCount = 3,
                    writtenCount = 2,
                    failedProductTokens = setOf(INEXACT_PRODUCT_A),
                    message = "attemptedCount mismatch",
                ),
            ),
            Arguments.of(
                DynamoPricingDownrankWriteException(
                    tableName = "staging.shared.pricing_downrank_products",
                    attemptedCount = 2,
                    writtenCount = 0,
                    failedProductTokens = setOf(INEXACT_PRODUCT_A),
                    message = "writtenCount mismatch",
                ),
            ),
            Arguments.of(
                DynamoPricingDownrankWriteException(
                    tableName = "staging.shared.pricing_downrank_products",
                    attemptedCount = 2,
                    writtenCount = 1,
                    failedProductTokens = setOf(INEXACT_UNKNOWN_PRODUCT),
                    message = "unknown failed token",
                ),
            ),
        )
    }
}
