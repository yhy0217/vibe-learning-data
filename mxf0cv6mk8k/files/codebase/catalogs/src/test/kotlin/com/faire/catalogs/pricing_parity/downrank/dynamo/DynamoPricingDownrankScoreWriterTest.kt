package com.faire.catalogs.pricing_parity.downrank.dynamo

import com.faire.api.isIllegalArgumentException
import com.faire.api.isIllegalStateException
import com.faire.api.isInstanceOf
import com.faire.catalogs.pricing_parity.downrank.service.DynamoPricingDownrankScoreWriter
import com.faire.catalogs.pricing_parity.downrank.service.DynamoPricingDownrankWriteException
import com.faire.catalogs.pricing_parity.downrank.service.DynamoPricingDownrankWriteResult
import com.faire.catalogs.pricing_parity.downrank.service.PricingDownrankProductsTableDef
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.core.env.Env
import com.faire.core.env.RealEnv
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.vendor.amazon.dynamodb.DynamoDBItem
import com.faire.vendor.amazon.dynamodb.DynamoDBKey
import com.faire.vendor.amazon.dynamodb.FaireDynamoDBClient
import com.faire.vendor.amazon.dynamodb.FakeFaireDynamoDBClient
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import org.junit.jupiter.params.provider.ValueSource
import software.amazon.awssdk.awscore.exception.AwsErrorDetails
import software.amazon.awssdk.services.dynamodb.model.AttributeValue
import software.amazon.awssdk.services.dynamodb.model.DynamoDbException
import software.amazon.awssdk.services.dynamodb.model.InternalServerErrorException
import software.amazon.awssdk.services.dynamodb.model.ProvisionedThroughputExceededException
import software.amazon.awssdk.services.dynamodb.model.PutRequest
import software.amazon.awssdk.services.dynamodb.model.ResourceNotFoundException
import software.amazon.awssdk.services.dynamodb.model.WriteRequest
import java.util.concurrent.TimeUnit
import java.util.stream.Stream

private val WRITE_TIME = DateTime(2026, 12, 14, 21, 0, 0, DateTimeZone.UTC)
private val WRITE_EPOCH_SECONDS = TimeUnit.MILLISECONDS.toSeconds(WRITE_TIME.millis)

@TagProductArea(ProductArea.PRICING_PARITY)
internal class DynamoPricingDownrankScoreWriterTest {
    private val clock = TestClock(WRITE_TIME)
    private val fakeDynamo = FakeFaireDynamoDBClient()
    private val dynamoClient = FaultInjectingDynamoDBClient(fakeDynamo)
    private val transactor = mockk<Transactor> {
        every { inTransaction() } returns false
    }
    private val env = RealEnv(name = Env.PRODUCTION, infrastructureName = Env.PRODUCTION)
    private val writer = createWriter(env = env)

    private fun createWriter(env: Env = this.env): DynamoPricingDownrankScoreWriter {
        val tableName = PricingDownrankProductsTableDef.entry.getTableName(env)
        fakeDynamo.createTable(tableName, PricingDownrankProductsTableDef.entry.getKeySchema())
        return DynamoPricingDownrankScoreWriter(
            dynamoDBClient = dynamoClient,
            transactor = transactor,
            clock = clock,
            env = env,
        )
    }

    @Test
    fun `writes active downranks with score 99 and 2-day TTL matching Search schema`() {
        val productA = Token.generate<PRODUCT>()
        val productB = Token.generate<PRODUCT>()

        val result = writer.write(
            activeScoresByProductToken = mapOf(productA to 99L, productB to 99L),
            liftedProductTokens = setOf(),
            now = WRITE_TIME,
        )

        assertThat(result).isEqualTo(DynamoPricingDownrankWriteResult(activeWrittenCount = 2, liftedWrittenCount = 0))
        assertThat(listOf(productA, productB)).allSatisfy { productToken ->
            val item = fakeDynamo.getItem(writer.tableName, productKey(productToken))!!
            with(item) {
                assertThat(primaryKey).isEqualTo(DynamoDBKey("product_token" to productToken.id))
                assertThat(getLong("downranking_score")).isEqualTo(99L)
                assertThat(getLong("ttl")).isEqualTo(WRITE_EPOCH_SECONDS + TimeUnit.DAYS.toSeconds(2))
                assertThat(getAttributes().keys).containsExactlyInAnyOrder("downranking_score", "ttl")
            }
        }
        assertThat(dynamoClient.deleteCalls).isEqualTo(0)
    }

    @Test
    fun `lifts downranks by writing score 0 and 7-day TTL without calling DeleteItem`() {
        val productToken = Token.generate<PRODUCT>()
        writer.write(
            activeScoresByProductToken = mapOf(productToken to 99L),
            liftedProductTokens = setOf(),
            now = WRITE_TIME.minusDays(1),
        )

        val result = writer.write(
            activeScoresByProductToken = mapOf(),
            liftedProductTokens = setOf(productToken),
            now = WRITE_TIME,
        )

        assertThat(result).isEqualTo(DynamoPricingDownrankWriteResult(activeWrittenCount = 0, liftedWrittenCount = 1))
        val item = fakeDynamo.getItem(writer.tableName, productKey(productToken))!!
        with(item) {
            assertThat(getLong("downranking_score")).isEqualTo(0L)
            assertThat(getLong("ttl")).isEqualTo(WRITE_EPOCH_SECONDS + TimeUnit.DAYS.toSeconds(7))
            assertThat(getAttributes().keys).containsExactlyInAnyOrder("downranking_score", "ttl")
        }
        assertThat(dynamoClient.deleteCalls).isEqualTo(0)
    }

    @Test
    fun `writes active and lifted products together with distinct scores and TTLs`() {
        val activeProduct = Token.generate<PRODUCT>()
        val liftedProduct = Token.generate<PRODUCT>()

        val result = writer.write(
            activeScoresByProductToken = mapOf(activeProduct to 99L),
            liftedProductTokens = setOf(liftedProduct),
            now = WRITE_TIME,
        )

        with(result) {
            assertThat(activeWrittenCount).isEqualTo(1)
            assertThat(liftedWrittenCount).isEqualTo(1)
            assertThat(totalWrittenCount).isEqualTo(2)
        }
        with(fakeDynamo.getItem(writer.tableName, productKey(activeProduct))!!) {
            assertThat(getLong("downranking_score")).isEqualTo(99L)
            assertThat(getLong("ttl")).isEqualTo(WRITE_EPOCH_SECONDS + TimeUnit.DAYS.toSeconds(2))
        }
        with(fakeDynamo.getItem(writer.tableName, productKey(liftedProduct))!!) {
            assertThat(getLong("downranking_score")).isEqualTo(0L)
            assertThat(getLong("ttl")).isEqualTo(WRITE_EPOCH_SECONDS + TimeUnit.DAYS.toSeconds(7))
        }
    }

    @Test
    fun `empty active and lifted sets return zero without calling DynamoDB`() {
        val result = writer.write(
            activeScoresByProductToken = mapOf(),
            liftedProductTokens = setOf(),
            now = WRITE_TIME,
        )

        assertThat(result).isEqualTo(DynamoPricingDownrankWriteResult(activeWrittenCount = 0, liftedWrittenCount = 0))
        assertThat(dynamoClient.batchPutCallSizes).isEmpty()
    }

    @Test
    fun `refuses to write inside a database transaction`() {
        every { transactor.inTransaction() } returns true

        assertThatThrownBy {
            writer.write(
                activeScoresByProductToken = mapOf(),
                liftedProductTokens = setOf(),
                now = WRITE_TIME,
            )
        }.isIllegalStateException("Cannot write pricing downrank scores to DynamoDB inside a database transaction")
        assertThat(dynamoClient.batchPutCallSizes).isEmpty()
    }

    @Test
    fun `rejects overlapping active and lifted product tokens`() {
        val overlappingProduct = Token.generate<PRODUCT>()

        assertThatThrownBy {
            writer.write(
                activeScoresByProductToken = mapOf(overlappingProduct to 99L),
                liftedProductTokens = setOf(overlappingProduct),
                now = WRITE_TIME,
            )
        }.isIllegalArgumentException(
            "Product tokens cannot be both active and lifted in the same write: [$overlappingProduct]",
        )
        assertThat(dynamoClient.batchPutCallSizes).isEmpty()
    }

    @ParameterizedTest
    @ValueSource(longs = [0L, -1L, 50L, 100L])
    fun `rejects non-99 active downranking scores in M1`(invalidScore: Long) {
        val productToken = Token.generate<PRODUCT>()

        assertThatThrownBy {
            writer.write(
                activeScoresByProductToken = mapOf(productToken to invalidScore),
                liftedProductTokens = setOf(),
                now = WRITE_TIME,
            )
        }.isIllegalArgumentException(
            "Active downranking scores must equal 99 in M1: {$productToken=$invalidScore}",
        )
        assertThat(dynamoClient.batchPutCallSizes).isEmpty()
    }

    @Test
    fun `chunks large writes above 1000 items into 25-item DynamoDB batches`() {
        val activeProducts = List(1_010) { Token.generate<PRODUCT>() }
        val liftedProducts = List(40) { Token.generate<PRODUCT>() }

        val result = writer.write(
            activeScoresByProductToken = activeProducts.associateWith { 99L },
            liftedProductTokens = liftedProducts.toSet(),
            now = WRITE_TIME,
        )

        with(result) {
            assertThat(activeWrittenCount).isEqualTo(1_010)
            assertThat(liftedWrittenCount).isEqualTo(40)
            assertThat(totalWrittenCount).isEqualTo(1_050)
        }
        assertThat(dynamoClient.batchPutCallSizes).hasSize(42)
        assertThat(dynamoClient.batchPutCallSizes).allSatisfy { batchSize ->
            assertThat(batchSize).isEqualTo(25)
        }
        assertThat(fakeDynamo.getTable(writer.tableName)).hasSize(1_050)
    }

    @Test
    fun `retries only unprocessed product tokens from partial failure and succeeds`() {
        val productA = Token.generate<PRODUCT>()
        val productB = Token.generate<PRODUCT>()
        val productC = Token.generate<PRODUCT>()
        dynamoClient.onNextBatchPut { tableName, entries, unprocessedCallback ->
            val persisted = entries.filterKeys { it != productKey(productB) }
            fakeDynamo.batchPutItems(tableName, persisted)
            unprocessedCallback(mapOf(tableName to listOf(putWriteRequest(productB))))
        }

        val result = writer.write(
            activeScoresByProductToken = mapOf(productA to 99L, productB to 99L, productC to 99L),
            liftedProductTokens = setOf(),
            now = WRITE_TIME,
        )

        assertThat(result).isEqualTo(DynamoPricingDownrankWriteResult(activeWrittenCount = 3, liftedWrittenCount = 0))
        assertThat(dynamoClient.batchPutCallSizes).containsExactly(3, 1)
        assertThat(clock.currentTimeMillis() - WRITE_TIME.millis).isEqualTo(200L)
        assertThat(listOf(productA, productB, productC)).allSatisfy { productToken ->
            assertThat(fakeDynamo.getItem(writer.tableName, productKey(productToken))!!.getLong("downranking_score"))
                .isEqualTo(99L)
        }
    }

    @Test
    fun `continues remaining batches and throws with exact failed tokens when unprocessed items exhaust retries`() {
        val batchOneProducts = List(25) { Token.generate<PRODUCT>() }
        val batchTwoProducts = List(5) { Token.generate<PRODUCT>() }
        val stuckProduct = batchOneProducts.first()
        dynamoClient.alwaysFailUnprocessed(setOf(stuckProduct))

        assertThatThrownBy {
            writer.write(
                activeScoresByProductToken = (batchOneProducts + batchTwoProducts).associateWith { 99L },
                liftedProductTokens = setOf(),
                now = WRITE_TIME,
            )
        }
            .isInstanceOf<DynamoPricingDownrankWriteException>()
            .satisfies({ thrown ->
                val error = thrown as DynamoPricingDownrankWriteException
                with(error) {
                    assertThat(tableName).isEqualTo(writer.tableName)
                    assertThat(attemptedCount).isEqualTo(30)
                    assertThat(writtenCount).isEqualTo(29)
                    assertThat(failedProductTokens).containsExactly(stuckProduct)
                    assertThat(cause).isNull()
                }
            })

        assertThat(clock.currentTimeMillis() - WRITE_TIME.millis).isEqualTo(200L + 400L + 800L)
        assertThat(fakeDynamo.getItem(writer.tableName, productKey(stuckProduct))).isNull()
        assertThat(batchTwoProducts).allSatisfy { productToken ->
            assertThat(fakeDynamo.getItem(writer.tableName, productKey(productToken))!!.getLong("downranking_score"))
                .isEqualTo(99L)
        }
    }

    @Test
    fun `treats unattributable unprocessed write requests as full batch failure instead of dropping them`() {
        val productA = Token.generate<PRODUCT>()
        val productB = Token.generate<PRODUCT>()
        val malformedRequest = WriteRequest.builder()
            .putRequest(PutRequest.builder().item(mapOf()).build())
            .build()
        repeat(4) {
            dynamoClient.onNextBatchPut { tableName, _, unprocessedCallback ->
                unprocessedCallback(mapOf(tableName to listOf(malformedRequest)))
            }
        }

        assertThatThrownBy {
            writer.write(
                activeScoresByProductToken = mapOf(productA to 99L, productB to 99L),
                liftedProductTokens = setOf(),
                now = WRITE_TIME,
            )
        }
            .isInstanceOf<DynamoPricingDownrankWriteException>()
            .satisfies({ thrown ->
                val error = thrown as DynamoPricingDownrankWriteException
                with(error) {
                    assertThat(attemptedCount).isEqualTo(2)
                    assertThat(writtenCount).isEqualTo(0)
                    assertThat(failedProductTokens).containsExactlyInAnyOrder(productA, productB)
                }
            })
        assertThat(dynamoClient.batchPutCallSizes).containsExactly(2, 2, 2, 2)
    }

    @Test
    fun `retries transient DynamoDB throttling exceptions with exponential backoff and succeeds`() {
        val productToken = Token.generate<PRODUCT>()
        val throttleException = ProvisionedThroughputExceededException.builder()
            .message("throttled")
            .statusCode(400)
            .awsErrorDetails(
                AwsErrorDetails.builder()
                    .errorCode("ProvisionedThroughputExceededException")
                    .errorMessage("throttled")
                    .build(),
            )
            .build()
        dynamoClient.onNextBatchPut { _, _, _ -> throw throttleException }
        dynamoClient.onNextBatchPut { _, _, _ -> throw throttleException }

        val result = writer.write(
            activeScoresByProductToken = mapOf(productToken to 99L),
            liftedProductTokens = setOf(),
            now = WRITE_TIME,
        )

        assertThat(result).isEqualTo(DynamoPricingDownrankWriteResult(activeWrittenCount = 1, liftedWrittenCount = 0))
        assertThat(dynamoClient.batchPutCallSizes).containsExactly(1, 1, 1)
        assertThat(clock.currentTimeMillis() - WRITE_TIME.millis).isEqualTo(200L + 400L)
        assertThat(fakeDynamo.getItem(writer.tableName, productKey(productToken))!!.getLong("downranking_score"))
            .isEqualTo(99L)
    }

    @Test
    fun `exhausts retries on persistent 5xx errors and still writes subsequent healthy batches`() {
        val batchOneProducts = List(25) { Token.generate<PRODUCT>() }
        val batchTwoProducts = List(4) { Token.generate<PRODUCT>() }
        val serverError = InternalServerErrorException.builder()
            .message("internal error")
            .statusCode(500)
            .build()
        repeat(4) {
            dynamoClient.onNextBatchPut { _, _, _ -> throw serverError }
        }

        assertThatThrownBy {
            writer.write(
                activeScoresByProductToken = (batchOneProducts + batchTwoProducts).associateWith { 99L },
                liftedProductTokens = setOf(),
                now = WRITE_TIME,
            )
        }
            .isInstanceOf<DynamoPricingDownrankWriteException>()
            .satisfies({ thrown ->
                val error = thrown as DynamoPricingDownrankWriteException
                with(error) {
                    assertThat(attemptedCount).isEqualTo(29)
                    assertThat(writtenCount).isEqualTo(4)
                    assertThat(failedProductTokens).containsExactlyInAnyOrderElementsOf(batchOneProducts)
                    assertThat(cause).isSameAs(serverError)
                }
            })

        assertThat(dynamoClient.batchPutCallSizes).containsExactly(25, 25, 25, 25, 4)
        assertThat(clock.currentTimeMillis() - WRITE_TIME.millis).isEqualTo(200L + 400L + 800L)
        assertThat(batchTwoProducts).allSatisfy { productToken ->
            assertThat(fakeDynamo.getItem(writer.tableName, productKey(productToken))!!.getLong("downranking_score"))
                .isEqualTo(99L)
        }
    }

    @Test
    fun `does not retry non-retryable validation errors and still processes remaining batches`() {
        val batchOneProducts = List(25) { Token.generate<PRODUCT>() }
        val batchTwoProducts = List(3) { Token.generate<PRODUCT>() }
        val validationError = DynamoDbException.builder()
            .message("validation failed")
            .statusCode(400)
            .awsErrorDetails(
                AwsErrorDetails.builder()
                    .errorCode("ValidationException")
                    .errorMessage("validation failed")
                    .build(),
            )
            .build()
        dynamoClient.onNextBatchPut { _, _, _ -> throw validationError }

        assertThatThrownBy {
            writer.write(
                activeScoresByProductToken = (batchOneProducts + batchTwoProducts).associateWith { 99L },
                liftedProductTokens = setOf(),
                now = WRITE_TIME,
            )
        }
            .isInstanceOf<DynamoPricingDownrankWriteException>()
            .satisfies({ thrown ->
                val error = thrown as DynamoPricingDownrankWriteException
                with(error) {
                    assertThat(attemptedCount).isEqualTo(28)
                    assertThat(writtenCount).isEqualTo(3)
                    assertThat(failedProductTokens).containsExactlyInAnyOrderElementsOf(batchOneProducts)
                    assertThat(cause).isSameAs(validationError)
                }
            })

        assertThat(dynamoClient.batchPutCallSizes).containsExactly(25, 3)
        assertThat(clock.currentTimeMillis()).isEqualTo(WRITE_TIME.millis)
        assertThat(batchTwoProducts).allSatisfy { productToken ->
            assertThat(fakeDynamo.getItem(writer.tableName, productKey(productToken))!!.getLong("downranking_score"))
                .isEqualTo(99L)
        }
    }

    @Test
    fun `aborts remaining batches without retrying on fatal ResourceNotFoundException`() {
        val batchOneProducts = List(25) { Token.generate<PRODUCT>() }
        val batchTwoProducts = List(5) { Token.generate<PRODUCT>() }
        val missingTableError = ResourceNotFoundException.builder()
            .message("Requested resource not found")
            .statusCode(400)
            .build()
        dynamoClient.onNextBatchPut { _, _, _ -> throw missingTableError }

        assertThatThrownBy {
            writer.write(
                activeScoresByProductToken = (batchOneProducts + batchTwoProducts).associateWith { 99L },
                liftedProductTokens = setOf(),
                now = WRITE_TIME,
            )
        }
            .isInstanceOf<DynamoPricingDownrankWriteException>()
            .satisfies({ thrown ->
                val error = thrown as DynamoPricingDownrankWriteException
                with(error) {
                    assertThat(attemptedCount).isEqualTo(30)
                    assertThat(writtenCount).isEqualTo(0)
                    assertThat(failedProductTokens).containsExactlyInAnyOrderElementsOf(
                        batchOneProducts + batchTwoProducts,
                    )
                    assertThat(cause).isSameAs(missingTableError)
                }
            })

        assertThat(dynamoClient.batchPutCallSizes).containsExactly(25)
        assertThat(clock.currentTimeMillis()).isEqualTo(WRITE_TIME.millis)
    }

    @Test
    fun `aborts remaining batches without retrying on AccessDeniedException`() {
        val batchOneProducts = List(25) { Token.generate<PRODUCT>() }
        val batchTwoProducts = List(2) { Token.generate<PRODUCT>() }
        val accessDeniedError = DynamoDbException.builder()
            .message("Access denied")
            .statusCode(403)
            .awsErrorDetails(
                AwsErrorDetails.builder()
                    .errorCode("AccessDeniedException")
                    .errorMessage("Access denied")
                    .build(),
            )
            .build()
        dynamoClient.onNextBatchPut { _, _, _ -> throw accessDeniedError }

        assertThatThrownBy {
            writer.write(
                activeScoresByProductToken = (batchOneProducts + batchTwoProducts).associateWith { 99L },
                liftedProductTokens = setOf(),
                now = WRITE_TIME,
            )
        }
            .isInstanceOf<DynamoPricingDownrankWriteException>()
            .satisfies({ thrown ->
                val error = thrown as DynamoPricingDownrankWriteException
                with(error) {
                    assertThat(attemptedCount).isEqualTo(27)
                    assertThat(writtenCount).isEqualTo(0)
                    assertThat(failedProductTokens).containsExactlyInAnyOrderElementsOf(
                        batchOneProducts + batchTwoProducts,
                    )
                    assertThat(cause).isSameAs(accessDeniedError)
                }
            })

        assertThat(dynamoClient.batchPutCallSizes).containsExactly(25)
        assertThat(clock.currentTimeMillis()).isEqualTo(WRITE_TIME.millis)
    }

    @ParameterizedTest
    @MethodSource("envTableNames")
    fun `resolves table name per environment matching DataSetDynamoEntry and Search`(
        envName: String,
        infrastructureName: String,
        expectedTableName: String,
    ) {
        val envWriter = createWriter(env = RealEnv(name = envName, infrastructureName = infrastructureName))

        assertThat(envWriter.tableName).isEqualTo(expectedTableName)
    }

    companion object {
        @JvmStatic
        fun envTableNames(): Stream<Arguments> = Stream.of(
            Arguments.of(Env.PRODUCTION, Env.PRODUCTION, "production.shared.pricing_downrank_products"),
            Arguments.of(Env.STAGING2, Env.PRERELEASE, "prerelease.shared.pricing_downrank_products"),
            Arguments.of(Env.PRERELEASE, Env.PRERELEASE, "prerelease.shared.pricing_downrank_products"),
            Arguments.of(Env.SANDBOX, Env.SANDBOX, "sandbox.shared.pricing_downrank_products"),
            Arguments.of(Env.DEVELOPMENT, Env.DEVELOPMENT, "shared.pricing_downrank_products"),
            Arguments.of(Env.TEST, Env.TEST, "shared.pricing_downrank_products"),
        )
    }
}

private fun interface BatchPutHandler {
    fun handle(
        tableName: String,
        entries: Map<DynamoDBKey, Map<String, Any?>>,
        unprocessedCallback: (Map<String, List<WriteRequest>>) -> Unit,
    )
}

private class FaultInjectingDynamoDBClient(
    private val delegate: FakeFaireDynamoDBClient,
) : FaireDynamoDBClient by delegate {
    private val queuedHandlers = ArrayDeque<BatchPutHandler>()
    private var alwaysUnprocessedTokens = setOf<Token<PRODUCT>>()

    val batchPutCallSizes = mutableListOf<Int>()
    var deleteCalls = 0
        private set

    fun onNextBatchPut(handler: BatchPutHandler) {
        queuedHandlers.addLast(handler)
    }

    fun alwaysFailUnprocessed(tokens: Set<Token<PRODUCT>>) {
        alwaysUnprocessedTokens = tokens
    }

    override fun batchPutItems(
        tableName: String,
        entries: Map<DynamoDBKey, Map<String, Any?>>,
        unprocessedCallback: (Map<String, List<WriteRequest>>) -> Unit,
    ) {
        batchPutCallSizes.add(entries.size)
        val queuedHandler = queuedHandlers.removeFirstOrNull()
        if (queuedHandler != null) {
            queuedHandler.handle(tableName, entries, unprocessedCallback)
            return
        }

        if (alwaysUnprocessedTokens.isNotEmpty()) {
            val failingKeys = alwaysUnprocessedTokens.mapToSet { productKey(it) }
            val persisted = entries.filterKeys { it !in failingKeys }
            val unprocessed = entries.keys
                .filter { it in failingKeys }
                .map { key -> putWriteRequest(key.partition.second) }
            if (persisted.isNotEmpty()) {
                delegate.batchPutItems(tableName, persisted, unprocessedCallback)
            }
            if (unprocessed.isNotEmpty()) {
                unprocessedCallback(mapOf(tableName to unprocessed))
            }
            return
        }

        delegate.batchPutItems(tableName, entries, unprocessedCallback)
    }

    override fun deleteItem(tableName: String, key: DynamoDBKey): DynamoDBItem? {
        deleteCalls++
        return delegate.deleteItem(tableName, key)
    }

    override fun batchDeleteItems(
        tableName: String,
        keys: Collection<DynamoDBKey>,
        unprocessedCallback: (Map<String, List<WriteRequest>>) -> Unit,
    ) {
        deleteCalls++
        delegate.batchDeleteItems(tableName, keys, unprocessedCallback)
    }
}

private fun productKey(productToken: Token<PRODUCT>): DynamoDBKey {
    return DynamoDBKey(partition = "product_token" to productToken.id)
}

private fun putWriteRequest(productToken: Token<PRODUCT>): WriteRequest {
    return putWriteRequest(productToken.id)
}

private fun putWriteRequest(productTokenId: String): WriteRequest {
    return WriteRequest.builder()
        .putRequest(
            PutRequest.builder()
                .item(mapOf("product_token" to AttributeValue.builder().s(productTokenId).build()))
                .build(),
        )
        .build()
}
