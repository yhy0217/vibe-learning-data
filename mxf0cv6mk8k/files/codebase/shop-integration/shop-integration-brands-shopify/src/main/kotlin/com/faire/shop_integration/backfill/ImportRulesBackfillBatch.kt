package com.faire.shop_integration.backfill

import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.backfill.ImportRulesBackfillRowMetric.Backfill
import com.faire.shop_integration.backfill.ImportRulesBackfillRowMetric.Outcome

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_PREFERENCES)

internal object ImportRulesBackfillBatch {
    fun process(records: List<String>, backfill: Backfill, dryRun: Boolean, processRow: (String) -> Outcome) {
        val outcomes = records
            .filter { it.isNotBlank() && !ImportRulesCsvReader.isHeaderLine(it) }
            .map { record ->
                val outcome = processRow(record)
                ImportRulesBackfillRowMetric.increment(backfill, outcome, dryRun)
                outcome
            }
        if (outcomes.isEmpty()) return

        logger.info(
            "Import rules backfill processed a batch",
            mapOf("backfill" to backfill.name, "dryRun" to dryRun.toString()) +
                outcomes.groupingBy { it.name }.eachCount().mapValues { it.value.toString() },
        )
    }
}
