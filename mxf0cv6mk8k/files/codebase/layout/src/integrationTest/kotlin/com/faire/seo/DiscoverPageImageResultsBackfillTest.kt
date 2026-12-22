package com.faire.seo

import app.cash.backfila.embedded.Backfila
import com.faire.backfila.client.runBackfill
import com.faire.core.env.Env
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.vendor.amazon.s3.S3Buckets
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.layout.TestLayoutAppModule
import com.faire.seo.providers.DiscoverPageImageDynamoDbProvider
import com.faire.seo.providers.DiscoverPageImageDynamoDbProvider.DiscoverPageImage
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
import com.faire.vendor.amazon.dynamodb.DynamoDBTableFactory
import com.faire.vendor.amazon.dynamodb.recreateTableFor
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SEO)
internal class DiscoverPageImageResultsBackfillTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var s3Client: S3Client

    @Inject
    private lateinit var env: Env

    @Inject
    private lateinit var discoverPageImageDynamoDbProvider: DiscoverPageImageDynamoDbProvider

    @Inject
    private lateinit var dynamoDBTableFactory: DynamoDBTableFactory

    @BeforeEach
    fun setUp() {
        dynamoDBTableFactory.recreateTableFor(discoverPageImageDynamoDbProvider)
    }

    @Test
    fun `backfill reads TSV file and inserts records into DynamoDB`() {
        givenS3FileWithTsvContent(
            """
            term	alt_text	background_colour	image_url	text_colour
            candles	Beautiful candles	#FFFFFF	https://cdn.example.com/candles.png	#000000
            ceramics	Handmade ceramics	#F0F0F0	https://cdn.example.com/ceramics.png	#333333
            """.trimIndent(),
        )

        whenBackfillRuns()

        thenDynamoDbContains(
            "candles" to DiscoverPageImage(
                imageUrl = "https://cdn.example.com/candles.png",
                backgroundImageColour = "#FFFFFF",
                mainTextColour = "#000000",
                altText = "Beautiful candles",
            ),
            "ceramics" to DiscoverPageImage(
                imageUrl = "https://cdn.example.com/ceramics.png",
                backgroundImageColour = "#F0F0F0",
                mainTextColour = "#333333",
                altText = "Handmade ceramics",
            ),
        )
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `backfill in dry run mode does not insert records`() {
        givenS3FileWithTsvContent(
            """
            term	alt_text	background_colour	image_url	text_colour
            candles	Beautiful candles	#FFFFFF	https://cdn.example.com/candles.png	#000000
            """.trimIndent(),
        )

        whenBackfillRuns(dryRun = true)

        thenDynamoDbDoesNotContain("candles")
        thenDryRunWasLogged()
    }

    @Test
    fun `backfill skips header line`() {
        givenS3FileWithTsvContent(
            """
            term	alt_text	background_colour	image_url	text_colour
            candles	Beautiful candles	#FFFFFF	https://cdn.example.com/candles.png	#000000
            """.trimIndent(),
        )

        whenBackfillRuns()

        thenDynamoDbDoesNotContain("term")
        thenDynamoDbContains(
            "candles" to DiscoverPageImage(
                imageUrl = "https://cdn.example.com/candles.png",
                backgroundImageColour = "#FFFFFF",
                mainTextColour = "#000000",
                altText = "Beautiful candles",
            ),
        )
    }

    @Test
    fun `backfill skips empty lines`() {
        givenS3FileWithTsvContent(
            """
            term	alt_text	background_colour	image_url	text_colour
            candles	Beautiful candles	#FFFFFF	https://cdn.example.com/candles.png	#000000

            ceramics	Handmade ceramics	#F0F0F0	https://cdn.example.com/ceramics.png	#333333
            """.trimIndent(),
        )

        whenBackfillRuns()

        thenDynamoDbContains(
            "candles" to DiscoverPageImage(
                imageUrl = "https://cdn.example.com/candles.png",
                backgroundImageColour = "#FFFFFF",
                mainTextColour = "#000000",
                altText = "Beautiful candles",
            ),
            "ceramics" to DiscoverPageImage(
                imageUrl = "https://cdn.example.com/ceramics.png",
                backgroundImageColour = "#F0F0F0",
                mainTextColour = "#333333",
                altText = "Handmade ceramics",
            ),
        )
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `backfill skips lines with invalid column count`() {
        givenS3FileWithTsvContent(
            """
            term	alt_text	background_colour	image_url	text_colour
            invalid_line_missing_columns
            candles	Beautiful candles	#FFFFFF	https://cdn.example.com/candles.png	#000000
            """.trimIndent(),
        )

        whenBackfillRuns()

        thenDynamoDbDoesNotContain("invalid_line_missing_columns")
        thenDynamoDbContains(
            "candles" to DiscoverPageImage(
                imageUrl = "https://cdn.example.com/candles.png",
                backgroundImageColour = "#FFFFFF",
                mainTextColour = "#000000",
                altText = "Beautiful candles",
            ),
        )
        thenInvalidLineWasLogged()
    }

    private fun givenS3FileWithTsvContent(content: String) {
        s3Client.put(
            bucketName = S3Buckets.getTempEngineeringBucket(env),
            fileName = "discover_page_image_generation_results.tsv",
            content = content,
        )
    }

    private fun whenBackfillRuns(dryRun: Boolean = false) {
        backfila.runBackfill<DiscoverPageImageResultsBackfill>(dryRun = dryRun)
    }

    private fun thenDynamoDbContains(vararg entries: Pair<String, DiscoverPageImage>) {
        for ((term, expectedImage) in entries) {
            val actualImage = discoverPageImageDynamoDbProvider.get(term)
            assertThat(actualImage!!.imageUrl).isEqualTo(expectedImage.imageUrl)
            assertThat(actualImage.backgroundImageColour).isEqualTo(expectedImage.backgroundImageColour)
            assertThat(actualImage.mainTextColour).isEqualTo(expectedImage.mainTextColour)
            assertThat(actualImage.altText).isEqualTo(expectedImage.altText)
        }
    }

    private fun thenDynamoDbDoesNotContain(term: String) {
        val actualImage = discoverPageImageDynamoDbProvider.get(term)
        assertThat(actualImage)
            .isNull()
    }

    private fun thenDryRunWasLogged() {
        val messages = TestInfoAppender.takeMessages()
        assertThat(messages).anyMatch { it.contains("Dry run: would insert record") }
    }

    private fun thenInvalidLineWasLogged() {
        val messages = TestWarningAppender.takeMessages()
        assertThat(messages).anyMatch { it.contains("Invalid line format") }
    }
}
