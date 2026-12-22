package com.faire.retailers.events

import com.amazonaws.services.dynamodbv2.model.AttributeValue
import com.amazonaws.services.dynamodbv2.model.StreamRecord
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea.RETAILER_STYLE_QUIZ
import com.faire.retailers.LayoutOnlineGstClassificationDataProvider
import com.faire.retailers.NuxRetailerOnlineGstClassificationChangeEvent
import com.faire.retailers.RetailerGoogleStoreTypeCache
import com.faire.vendor.amazon.dynamodb.DynamoDBChangeEvent
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val RETAILER_TOKEN_COLUMN = "retailer_token"
private const val GOOGLE_STORE_TYPE_COLUMN = "google_store_type"

@TagProductArea(RETAILER_STYLE_QUIZ)
internal class LayoutOnlineGstClassificationProjectionConsumerTest {
    private val puts = mutableListOf<Pair<Token<RETAILER>, String>>()
    private val deletes = mutableListOf<Token<RETAILER>>()
    private val invalidatedBatches = mutableListOf<Set<Token<RETAILER>>>()

    private val dataProvider = mockk<LayoutOnlineGstClassificationDataProvider>()
    private val cache = mockk<RetailerGoogleStoreTypeCache>()

    private val consumer = LayoutOnlineGstClassificationProjectionConsumer(
        layoutOnlineGstClassificationDataProvider = dataProvider,
        retailerGoogleStoreTypeCache = cache,
    )

    init {
        every { dataProvider.put(any(), any()) } answers {
            puts += firstArg<Token<RETAILER>>() to secondArg<String>()
        }
        every { dataProvider.delete(any()) } answers {
            deletes += firstArg<Token<RETAILER>>()
        }
        every { cache.invalidateAll(any()) } answers {
            invalidatedBatches += firstArg<Collection<Token<RETAILER>>>().toSet()
        }
    }

    @Test
    fun `INSERT with a canonical google_store_type writes the projection row and invalidates the cache`() {
        val token = Token.generate<RETAILER>()

        consumer.consumeBatch(
            listOf(event(DynamoDBChangeEvent.EventName.INSERT, token, googleStoreType = "candy store")),
        )

        assertThat(puts).containsExactly(token to "candy store")
        assertThat(deletes).isEmpty()
        assertThat(invalidatedBatches).containsExactly(setOf(token))
    }

    @Test
    fun `MODIFY with a canonical google_store_type upserts the projection row and invalidates the cache`() {
        val token = Token.generate<RETAILER>()

        consumer.consumeBatch(
            listOf(event(DynamoDBChangeEvent.EventName.MODIFY, token, googleStoreType = "florist")),
        )

        assertThat(puts).containsExactly(token to "florist")
        assertThat(deletes).isEmpty()
        assertThat(invalidatedBatches).containsExactly(setOf(token))
    }

    @Test
    fun `INSERT with no canonical google_store_type skips the projection write but still invalidates the cache`() {
        // NO_MAPPING outcome: classifier wrote a row but `google_store_type` is null. We don't
        // touch the projection (no stale row to clean up), but we DO want to invalidate any
        // cached `null` from before the source row existed so subsequent reads re-fetch.
        val token = Token.generate<RETAILER>()

        consumer.consumeBatch(
            listOf(event(DynamoDBChangeEvent.EventName.INSERT, token, googleStoreType = null)),
        )

        assertThat(puts).isEmpty()
        assertThat(deletes).isEmpty()
        assertThat(invalidatedBatches).containsExactly(setOf(token))
    }

    @Test
    fun `REMOVE deletes the projection row and invalidates the cache`() {
        val token = Token.generate<RETAILER>()

        consumer.consumeBatch(
            listOf(event(DynamoDBChangeEvent.EventName.REMOVE, token, googleStoreType = null)),
        )

        assertThat(deletes).containsExactly(token)
        assertThat(puts).isEmpty()
        assertThat(invalidatedBatches).containsExactly(setOf(token))
    }

    @Test
    fun `processes every event in a batch and invalidates all affected retailer tokens with a single cache call`() {
        val tokenA = Token.generate<RETAILER>()
        val tokenB = Token.generate<RETAILER>()
        val tokenC = Token.generate<RETAILER>()

        consumer.consumeBatch(
            listOf(
                event(DynamoDBChangeEvent.EventName.INSERT, tokenA, googleStoreType = "candy store"),
                event(DynamoDBChangeEvent.EventName.MODIFY, tokenB, googleStoreType = null),
                event(DynamoDBChangeEvent.EventName.REMOVE, tokenC, googleStoreType = null),
            ),
        )

        assertThat(puts).containsExactly(tokenA to "candy store")
        assertThat(deletes).containsExactly(tokenC)
        assertThat(invalidatedBatches).containsExactly(setOf(tokenA, tokenB, tokenC))
    }

    @Test
    fun `skips events missing retailer_token without throwing or invalidating`() {
        val malformed = NuxRetailerOnlineGstClassificationChangeEvent().apply {
            eventName = DynamoDBChangeEvent.EventName.INSERT.name
            dynamodb = StreamRecord().apply { keys = mutableMapOf() }
        }

        consumer.consumeBatch(listOf(malformed))

        assertThat(puts).isEmpty()
        assertThat(deletes).isEmpty()
        assertThat(invalidatedBatches).isEmpty()
    }

    @Test
    fun `continues processing other events when one is malformed`() {
        val token = Token.generate<RETAILER>()
        val malformed = NuxRetailerOnlineGstClassificationChangeEvent().apply {
            eventName = DynamoDBChangeEvent.EventName.INSERT.name
            dynamodb = StreamRecord().apply { keys = mutableMapOf() }
        }

        consumer.consumeBatch(
            listOf(malformed, event(DynamoDBChangeEvent.EventName.INSERT, token, googleStoreType = "florist")),
        )

        assertThat(puts).containsExactly(token to "florist")
        assertThat(deletes).isEmpty()
        assertThat(invalidatedBatches).containsExactly(setOf(token))
    }

    private fun event(
        eventName: DynamoDBChangeEvent.EventName,
        retailerToken: Token<RETAILER>,
        googleStoreType: String?,
    ): NuxRetailerOnlineGstClassificationChangeEvent {
        return NuxRetailerOnlineGstClassificationChangeEvent().apply {
            this.eventName = eventName.name
            this.dynamodb = StreamRecord().apply {
                this.keys = mutableMapOf(
                    RETAILER_TOKEN_COLUMN to AttributeValue().withS(retailerToken.id),
                )
                this.newImage = if (googleStoreType == null) {
                    mutableMapOf()
                } else {
                    mutableMapOf(GOOGLE_STORE_TYPE_COLUMN to AttributeValue().withS(googleStoreType))
                }
            }
        }
    }
}
