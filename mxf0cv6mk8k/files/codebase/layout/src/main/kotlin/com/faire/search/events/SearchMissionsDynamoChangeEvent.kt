package com.faire.search.events

import com.faire.core.event.EventStreamName
import com.faire.core.event.ExternalEventStream
import com.faire.vendor.amazon.dynamodb.DynamoDBChangeEvent

@EventStreamName("search_missions_changes")
@ExternalEventStream
internal class SearchMissionsDynamoChangeEvent : DynamoDBChangeEvent()
