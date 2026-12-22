package com.faire.layout.search

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.layout.LayoutComponentTestModule
import com.faire.layout.search.SearchMissionEmailCandidatesDynamoDataProvider.SearchMissionEmailCandidate
import com.faire.layout.search.SearchMissionEmailCandidatesDynamoDataProvider.SearchMissionEmailCandidate.Status
import com.faire.vendor.amazon.dynamodb.DynamoDBConditionalCheckFailedException
import com.faire.vendor.amazon.dynamodb.DynamoDBKey
import com.faire.vendor.amazon.dynamodb.FaireDynamoDBClient
import com.faire.vendor.amazon.dynamodb.FakeAmazonDynamoDbModule
import com.faire.vendor.amazon.dynamodb.FakeFaireDynamoDBClient
import com.google.inject.util.Modules
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

private const val MISSION_TOKEN = "mission_1"
private const val OTHER_MISSION_TOKEN = "mission_2"
private const val THIRD_MISSION_TOKEN = "mission_3"

@MiskTest(startService = false)
@TagProductArea(ProductArea.SEARCH)
internal class SearchMissionEmailCandidatesDynamoDataProviderTest {
    @MiskTestModule
    val module = Modules.override(
        object : KAbstractModule() {
            override fun configure() {
                install(LayoutComponentTestModule(installSettingsModules = true))
                install(FakeAmazonDynamoDbModule())
            }
        },
    ).with(
        object : KAbstractModule() {
            override fun configure() {
                bind<FaireDynamoDBClient>().to<ConditionalPutRecordingDynamoDBClient>()
            }
        },
    )

    @Inject
    private lateinit var dataProvider: SearchMissionEmailCandidatesDynamoDataProvider

    @Inject
    private lateinit var faireDynamoDBClient: FakeFaireDynamoDBClient

    @Inject
    private lateinit var conditionalPutClient: ConditionalPutRecordingDynamoDBClient

    private val retailerToken = Token.generate<RETAILER>()

    @BeforeEach
    fun setUp() {
        faireDynamoDBClient.createTable(dataProvider.getTableName(), dataProvider.table.getKeySchema())
        conditionalPutClient.conditionalPuts.clear()
        conditionalPutClient.failConditionalPuts = false
    }

    @Test
    fun `putIfAbsent writes a candidate that did not exist`() {
        val candidate = candidate(
            retailerToken = retailerToken,
            missionToken = MISSION_TOKEN,
            status = Status.SENT,
            sentAt = Instant.ofEpochMilli(1_800_000_000_000L),
        )

        assertThat(dataProvider.get(retailerToken, MISSION_TOKEN)).isNull()
        assertThat(dataProvider.putIfAbsent(candidate)).isTrue()
        assertThat(dataProvider.get(retailerToken, MISSION_TOKEN)).isEqualTo(candidate)
    }

    @Test
    fun `putIfAbsent only writes when the mission token does not exist yet`() {
        dataProvider.putIfAbsent(candidate(retailerToken = retailerToken, missionToken = MISSION_TOKEN))

        assertThat(conditionalPutClient.conditionalPuts).containsExactly(
            ConditionalPut(
                conditionExpression = "attribute_not_exists(mission_token)",
                nameMap = null,
                valueMap = null,
            ),
        )
    }

    @Test
    fun `putIfAbsent returns false when the condition fails`() {
        conditionalPutClient.failConditionalPuts = true

        assertThat(dataProvider.putIfAbsent(candidate(retailerToken = retailerToken, missionToken = MISSION_TOKEN)))
            .isFalse()
    }

    @Test
    fun `putIfAbsent truncates product tokens beyond the max`() {
        val productTokens = (1..15).map { "p_$it" }
        val candidate = candidate(retailerToken = retailerToken, missionToken = MISSION_TOKEN)
            .copy(productTokens = productTokens)

        assertThat(dataProvider.putIfAbsent(candidate)).isTrue()
        assertThat(dataProvider.get(retailerToken, MISSION_TOKEN)?.productTokens)
            .isEqualTo(productTokens.take(12))
    }

    @Test
    fun `getExistingMissionTokens returns only the requested retailer's mission tokens`() {
        val otherRetailerToken = Token.generate<RETAILER>()
        dataProvider.putIfAbsent(candidate(retailerToken = retailerToken, missionToken = MISSION_TOKEN))
        dataProvider.putIfAbsent(candidate(retailerToken = retailerToken, missionToken = OTHER_MISSION_TOKEN))
        dataProvider.putIfAbsent(candidate(retailerToken = otherRetailerToken, missionToken = THIRD_MISSION_TOKEN))

        assertThat(dataProvider.getExistingMissionTokens(retailerToken))
            .containsExactlyInAnyOrder(MISSION_TOKEN, OTHER_MISSION_TOKEN)
    }

    @Test
    fun `updateStatusIfPending marks a PENDING candidate SENT and keeps it for 30 days after the send`() {
        val original = candidate(retailerToken = retailerToken, missionToken = MISSION_TOKEN)
        val sentAt = Instant.ofEpochMilli(1_800_000_000_000L)
        dataProvider.putIfAbsent(original)

        dataProvider.updateStatusIfPending(original, Status.SENT, sentAt)

        assertThat(dataProvider.get(retailerToken, MISSION_TOKEN)).isEqualTo(
            original.copy(status = Status.SENT, sentAt = sentAt, expirationAfter = sentAt.plus(Duration.ofDays(30))),
        )
    }

    @Test
    fun `updateStatusIfPending keeps the original expiration when the candidate is SKIPPED`() {
        val original = candidate(retailerToken = retailerToken, missionToken = MISSION_TOKEN)
        dataProvider.putIfAbsent(original)

        dataProvider.updateStatusIfPending(original, Status.SKIPPED, null)

        assertThat(dataProvider.get(retailerToken, MISSION_TOKEN)).isEqualTo(original.copy(status = Status.SKIPPED))
    }

    @Test
    fun `updateStatusIfPending only writes when the stored status is PENDING`() {
        val original = candidate(retailerToken = retailerToken, missionToken = MISSION_TOKEN)
        dataProvider.updateStatusIfPending(original, Status.SKIPPED, null)

        assertThat(conditionalPutClient.conditionalPuts).containsExactly(
            ConditionalPut(
                conditionExpression = "#status = :pending",
                nameMap = mapOf("#status" to "status"),
                valueMap = mapOf(":pending" to "PENDING"),
            ),
        )
    }

    @Test
    fun `updateStatusIfPending propagates a failed condition`() {
        val original = candidate(retailerToken = retailerToken, missionToken = MISSION_TOKEN)
        conditionalPutClient.failConditionalPuts = true

        assertThatThrownBy { dataProvider.updateStatusIfPending(original, Status.SKIPPED, null) }
            .isInstanceOf(DynamoDBConditionalCheckFailedException::class.java)
    }

    @Test
    fun `getCandidates returns only the requested retailer's candidates`() {
        val otherRetailerToken = Token.generate<RETAILER>()
        val first = candidate(retailerToken = retailerToken, missionToken = MISSION_TOKEN)
        val second = candidate(retailerToken = retailerToken, missionToken = OTHER_MISSION_TOKEN)
        dataProvider.putIfAbsent(first)
        dataProvider.putIfAbsent(second)
        dataProvider.putIfAbsent(candidate(retailerToken = otherRetailerToken, missionToken = THIRD_MISSION_TOKEN))

        assertThat(dataProvider.getCandidates(retailerToken)).containsExactlyInAnyOrder(first, second)
    }

    @Test
    fun `releaseClaim puts a claimed candidate back to PENDING`() {
        val original = candidate(retailerToken = retailerToken, missionToken = MISSION_TOKEN)
        val sentAt = Instant.ofEpochMilli(1_800_000_000_000L)
        dataProvider.putIfAbsent(original)
        dataProvider.updateStatusIfPending(original, Status.SENT, sentAt)

        dataProvider.releaseClaim(original, sentAt)

        assertThat(dataProvider.get(retailerToken, MISSION_TOKEN)).isEqualTo(original)
    }

    @Test
    fun `releaseClaim only writes when the stored sentAt is the releasing run's`() {
        val original = candidate(retailerToken = retailerToken, missionToken = MISSION_TOKEN)
        val sentAt = Instant.ofEpochMilli(1_800_000_000_000L)

        dataProvider.releaseClaim(original, sentAt)

        assertThat(conditionalPutClient.conditionalPuts).containsExactly(
            ConditionalPut(
                conditionExpression = "#sentAt = :sentAt",
                nameMap = mapOf("#sentAt" to "sent_at"),
                valueMap = mapOf(":sentAt" to 1_800_000_000_000L),
            ),
        )
    }

    @Test
    fun `releaseClaim propagates a failed condition`() {
        conditionalPutClient.failConditionalPuts = true

        assertThatThrownBy {
            dataProvider.releaseClaim(
                candidate(retailerToken = retailerToken, missionToken = MISSION_TOKEN),
                Instant.ofEpochMilli(1_800_000_000_000L),
            )
        }.isInstanceOf(DynamoDBConditionalCheckFailedException::class.java)
    }

    private fun candidate(
        retailerToken: Token<RETAILER>,
        missionToken: String,
        status: Status = Status.PENDING,
        sentAt: Instant? = null,
    ): SearchMissionEmailCandidate {
        return SearchMissionEmailCandidate(
            retailerToken = retailerToken,
            missionToken = missionToken,
            missionSummary = "Summer candles",
            basisQueries = listOf("candles", "summer decor"),
            newQueries = listOf("citronella candles"),
            productTokens = listOf("p_1", "p_2", "p_3"),
            computedAt = Instant.ofEpochMilli(1_799_000_000_000L),
            status = status,
            sentAt = sentAt,
            expirationAfter = Instant.ofEpochSecond(1_801_000_000L),
        )
    }
}

private data class ConditionalPut(
    val conditionExpression: String,
    val nameMap: Map<String, String>?,
    val valueMap: Map<String, Any>?,
)

@Singleton
private class ConditionalPutRecordingDynamoDBClient @Inject constructor(
    private val delegate: FakeFaireDynamoDBClient,
) : FaireDynamoDBClient by delegate {
    val conditionalPuts = mutableListOf<ConditionalPut>()
    var failConditionalPuts = false

    override fun putItem(
        tableName: String,
        key: DynamoDBKey,
        attributes: Map<String, Any?>,
        conditionExpression: String,
        nameMap: Map<String, String>?,
        valueMap: Map<String, Any>?,
    ) {
        conditionalPuts += ConditionalPut(conditionExpression, nameMap, valueMap)
        if (failConditionalPuts) {
            throw DynamoDBConditionalCheckFailedException(
                "The conditional request failed",
                RuntimeException("conditional check failed"),
            )
        }
        delegate.putItem(tableName, key, attributes)
    }
}
