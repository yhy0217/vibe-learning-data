package com.faire.catalogs.pricing_parity.ingestion.service
import com.faire.core.event.EventStreamName
import com.faire.core.event.ExternalEventStream
import com.faire.vendor.amazon.dynamodb.DynamoDBChangeEvent

@EventStreamName("product_option_msrp_violations")
@ExternalEventStream
class MsrpViolationDynamoDBChangeEvent : DynamoDBChangeEvent()
