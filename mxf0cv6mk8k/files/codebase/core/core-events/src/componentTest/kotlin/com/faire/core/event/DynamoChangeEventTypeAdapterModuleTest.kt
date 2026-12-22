package com.faire.core.event

import com.amazonaws.services.dynamodbv2.model.AttributeValue
import com.amazonaws.services.dynamodbv2.model.StreamRecord
import com.faire.common.fromJson
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.test.FaireTestRule
import com.faire.vendor.amazon.dynamodb.DynamoDBChangeEvent
import com.google.gson.Gson
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.EVENTS)
internal class DynamoChangeEventTypeAdapterModuleTest {
    @get:Rule
    var rule: FaireTestRule = FaireTestRule.Builder()
        .extraModules(
            DynamoChangeEventTypeAdapterModule,
        )
        .build()

    @Inject
    private lateinit var gson: Gson

    @Test
    fun `read and write events`() {
        val event = TestDynamoEvent()
        event.eventName = DynamoDBChangeEvent.EventName.INSERT.name
        event.dynamodb = StreamRecord().apply {
            keys = mapOf(
                "partition" to AttributeValue("partition_value"),
            )

            newImage = mapOf(
                "name" to AttributeValue("Frodo"),
            )
        }

        val serialized = gson.toJson(event)
        val deserialized = gson.fromJson<TestDynamoEvent>(serialized)

        assertThat(deserialized).isEqualTo(event)
    }

    @EventStreamName("dynamo-event-tests")
    @ExternalEventStream
    private class TestDynamoEvent : DynamoDBChangeEvent()
}
