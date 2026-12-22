package com.faire.backfila.client.throttle

import com.faire.core.env.Env
import com.faire.core.env.FakeEnv
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.vendor.amazon.dynamodb.FaireDynamoDBClient
import com.faire.vendor.amazon.dynamodb.FakeFaireDynamoDBClient
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BACKFILA)
internal class DynamoThrottleStateStoreTest {
    private val dynamo = FakeFaireDynamoDBClient().apply {
        createTable(DynamoThrottleStateStore.TABLE.tableName, DynamoThrottleStateStore.TABLE.getKeySchema())
    }
    private val store = store(dynamo)

    @Test
    fun `round trips a health sample`() {
        val sampled = SharedHealth(DatabaseHealth.DEGRADED, sampledAtMillis = 1_000, sample = "Value(lag=PT3M)")
        store.writeHealth("binlog_lag:replica", sampled)

        assertThat(store.readHealth("binlog_lag:replica")).isEqualTo(sampled)
        assertThat(store.readHealth("binlog_lag:other")).isNull()
    }

    @Test
    fun `an older health sample does not replace a newer one`() {
        val newer = SharedHealth(DatabaseHealth.UNHEALTHY, sampledAtMillis = 2_000, sample = "Missing")
        store.writeHealth("binlog_lag:replica", newer)
        store.writeHealth("binlog_lag:replica", newer.copy(health = DatabaseHealth.HEALTHY, sampledAtMillis = 1_000))

        assertThat(store.readHealth("binlog_lag:replica")).isEqualTo(newer)
    }

    private fun store(dynamoClient: FaireDynamoDBClient) = DynamoThrottleStateStore(
        dynamoClient = dynamoClient,
        clock = TestClock(),
        env = FakeEnv(name = Env.TEST),
    )
}
