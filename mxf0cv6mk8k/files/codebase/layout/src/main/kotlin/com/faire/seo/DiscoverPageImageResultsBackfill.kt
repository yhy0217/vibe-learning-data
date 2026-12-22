package com.faire.seo

import app.cash.backfila.client.BackfillConfig
import app.cash.backfila.client.NoParameters
import com.faire.backfila.client.S3FileLinesBackfill
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.seo.providers.DiscoverPageImageDynamoDbProvider
import com.faire.seo.providers.DiscoverPageImageDynamoDbProvider.DiscoverPageImage
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.SEO)

@TagProductArea(ProductArea.SEO)
@Singleton
internal class DiscoverPageImageResultsBackfill @Inject constructor(
    private val discoverPageImageDynamoDbProvider: DiscoverPageImageDynamoDbProvider,
) : S3FileLinesBackfill() {

    override val staticPrefix = "discover_page_image_generation_results.tsv"

    override fun runOne(record: String, config: BackfillConfig<NoParameters>) {
        val line = record.trim()

        if (config.dryRun) {
            logger.info("Dry run: would insert record", mapOf("line" to line))
            return
        }

        if (line.isEmpty()) {
            return
        }

        // Skip the header row
        if (line.startsWith("term\t")) {
            return
        }

        val parts = line.split("\t")
        if (parts.size != 5) {
            logger.warn(
                "Invalid line format, expected 5 columns",
                mapOf("line" to line, "columnCount" to parts.size),
            )
            return
        }

        // Use indexed access instead of destructuring to satisfy detekt
        val term = parts[0]
        val altText = parts[1]
        val backgroundColour = parts[2]
        val imageUrl = parts[3]
        val textColour = parts[4]

        logger.info("Inserting record", mapOf("term" to term))

        discoverPageImageDynamoDbProvider.putItem(
            term,
            DiscoverPageImage(
                imageUrl = imageUrl,
                backgroundImageColour = backgroundColour,
                mainTextColour = textColour,
                altText = altText,
            ),
        )

        discoverPageImageDynamoDbProvider.refresh(term)
    }
}
