package com.faire.catalogs.pricing_parity.ingestion.events

import com.faire.catalogs.pricing_parity.ingestion.service.MsrpViolationDynamoDBChangeEvent
import com.faire.catalogs.pricing_parity.ingestion.service.MsrpViolationEventParser
import com.faire.catalogs.pricing_parity.ingestion.service.MsrpViolationParseResult
import com.faire.catalogs.pricing_parity.ingestion.service.MsrpViolationSkipReason.DELIVERED_AS_BRAND_BATCH
import com.faire.catalogs.pricing_parity.mispricing.service.MsrpMispricingIssueService
import com.faire.catalogs.settings.MsrpViolationIngestionSettings.MSRP_VIOLATION_BRAND_BATCH_MODE
import com.faire.core.event.BatchEventConsumer
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.pricing_parity.msrp_violation_ingestion.MsrpViolationBrandBatchMode
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PRICING_PARITY)

@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpViolationChangeEventConsumer @Inject constructor(
    private val settings: Settings,
    private val msrpMispricingIssueService: MsrpMispricingIssueService,
) : BatchEventConsumer<MsrpViolationDynamoDBChangeEvent> {

    override fun consumeBatch(events: List<MsrpViolationDynamoDBChangeEvent>) {
        val mode = settings.get(MSRP_VIOLATION_BRAND_BATCH_MODE)
        for (event in events) {
            consumeSingleEvent(event, mode)
        }
    }

    private fun consumeSingleEvent(
        event: MsrpViolationDynamoDBChangeEvent,
        mode: MsrpViolationBrandBatchMode,
    ) {
        logger.info(
            "Consuming MSRP violation change event",
            mapOf("event" to event),
        )

        when (val result = MsrpViolationEventParser.parse(event)) {
            is MsrpViolationParseResult.Skipped -> {
                logger.info(
                    "Skipping MSRP violation change event",
                    mapOf(
                        "reason" to result.reason,
                        "field" to (result.field ?: "null"),
                    ),
                )
            }
            is MsrpViolationParseResult.Parsed -> {
                if (mode == MsrpViolationBrandBatchMode.MSRP_VIOLATION_BRAND_BATCH_MODE_ON) {
                    logger.info(
                        "Skipping MSRP violation change event",
                        mapOf(
                            "reason" to DELIVERED_AS_BRAND_BATCH,
                            "source" to result.violation.source,
                            "issueType" to result.violation.issueType,
                        ),
                    )
                    return
                }
                msrpMispricingIssueService.create(result.violation)
            }
        }
    }
}
