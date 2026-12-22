package com.faire.catalogs.products

import app.cash.backfila.embedded.Backfila
import com.faire.backfila.client.runBackfill
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionPurchasabilityTracking
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionPurchasabilityTrackingTable
import com.faire.catalogs.products.sale_state.backfill.CatalogProductOptionPurchasabilityTrackingS3Backfill
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.env.Env.Companion.STAGING2
import com.faire.core.env.FakeEnv
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.vendor.amazon.s3.S3Buckets
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.INVENTORY)
@MiskTest(startService = true)
internal class CatalogProductOptionPurchasabilityTrackingS3BackfillTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var env: FakeEnv

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var s3Client: S3Client

    @Inject
    private lateinit var factory: DbCatalogProductOptionPurchasabilityTracking.Factory

    private val validProductOptionToken = Token.generate<PRODUCT_OPTION>()
    private val anotherProductOptionToken = Token.generate<PRODUCT_OPTION>()

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `backfill creates purchasability tracking from valid CSV records`() {
        val csvContent = """
            $validProductOptionToken,2023-01-01 10:00:00.000,2023-01-02 12:00:00.000
            $anotherProductOptionToken,2023-01-03 14:00:00.000,
        """.trimIndent()

        env.of(STAGING2) {
            s3Client.put(
                bucketName = S3Buckets.getAnalyticsBucket(env),
                fileName = "product_option_purchasability_tracking_backfill.csv",
                content = csvContent,
            )

            backfila.runBackfill<CatalogProductOptionPurchasabilityTrackingS3Backfill>()

            transactor.callPrimaryReadOnly { session ->
                val trackingRecords = fetchAllTrackingRecords(session)
                assertThat(trackingRecords).hasSize(2)

                val firstRecord = trackingRecords.firstOrNull { it.productOptionToken == validProductOptionToken }!!
                assertThat(firstRecord.lastBecameUnpurchasableAt).isEqualTo(DateTime.parse("2023-01-01T10:00:00.000"))
                assertThat(firstRecord.lastBecamePurchasableAt).isEqualTo(DateTime.parse("2023-01-02T12:00:00.000"))

                val secondRecord = trackingRecords.firstOrNull { it.productOptionToken == anotherProductOptionToken }!!
                assertThat(secondRecord.lastBecameUnpurchasableAt).isEqualTo(DateTime.parse("2023-01-03T14:00:00.000"))
                assertThat(secondRecord.lastBecamePurchasableAt).isNull()
            }
        }
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `dry run shows correct actions and does not modify records`() {
        val existingPurchasableAt = DateTime.parse("2023-01-10T16:00:00.000")
        val anotherPurchasableAt = DateTime.parse("2023-01-05T12:00:00.000")

        transactor.callPrimary { session ->
            factory.createFromBackfill(
                session = session,
                productOptionToken = validProductOptionToken,
                lastBecameUnpurchasableAt = null, // This will allow update
                lastBecamePurchasableAt = existingPurchasableAt,
            )
            factory.createFromBackfill(
                session = session,
                productOptionToken = anotherProductOptionToken,
                lastBecameUnpurchasableAt = DateTime.parse("2023-01-01T10:00:00.000"), // This will prevent update
                lastBecamePurchasableAt = anotherPurchasableAt,
            )
        }

        // token that doesn't exist in DB
        val newProductOptionToken = Token.generate<PRODUCT_OPTION>()

        val csvContent = """
            $validProductOptionToken,2023-01-08 14:00:00.000,2023-01-12 18:00:00.000
            $anotherProductOptionToken,2023-01-03 14:00:00.000,2023-01-06 16:00:00.000
            $newProductOptionToken,2023-01-01 10:00:00.000,2023-01-02 12:00:00.000
        """.trimIndent()

        env.of(STAGING2) {
            s3Client.put(
                bucketName = S3Buckets.getAnalyticsBucket(env),
                fileName = "product_option_purchasability_tracking_backfill.csv",
                content = csvContent,
            )

            backfila.runBackfill<CatalogProductOptionPurchasabilityTrackingS3Backfill>(dryRun = true)

            // Verify no new records were created/updated
            transactor.callPrimaryReadOnly { session ->
                val trackingRecords = fetchAllTrackingRecords(session)
                assertThat(trackingRecords).hasSize(2)

                val firstRecord = trackingRecords.firstOrNull { it.productOptionToken == validProductOptionToken }!!
                assertThat(firstRecord.lastBecameUnpurchasableAt).isNull()
                assertThat(firstRecord.lastBecamePurchasableAt).isEqualTo(existingPurchasableAt)

                val secondRecord = trackingRecords.firstOrNull { it.productOptionToken == anotherProductOptionToken }!!
                assertThat(secondRecord.lastBecameUnpurchasableAt).isEqualTo(DateTime.parse("2023-01-01T10:00:00.000"))
                assertThat(secondRecord.lastBecamePurchasableAt).isEqualTo(anotherPurchasableAt)
            }

            assertThat(TestInfoAppender.messages).anyMatch { message ->
                message.contains("productOptionToken=$validProductOptionToken") &&
                    message.contains("WOULD UPDATE EXISTING RECORD")
            }
            assertThat(TestInfoAppender.messages).anyMatch { message ->
                message.contains("productOptionToken=$anotherProductOptionToken") &&
                    message.contains("WOULD SKIP")
            }
            assertThat(TestInfoAppender.messages).anyMatch { message ->
                message.contains("productOptionToken=$newProductOptionToken") &&
                    message.contains("WOULD CREATE NEW RECORD")
            }
        }
    }

    @Test
    fun `backfill updates existing record when conditions are met`() {
        val existingPurchasableAt = DateTime.parse("2023-01-10T16:00:00.000")
        val newUnpurchasableAt = DateTime.parse("2023-01-08T14:00:00.000")

        transactor.callPrimary { session ->
            factory.createFromBackfill(
                session = session,
                productOptionToken = validProductOptionToken,
                lastBecameUnpurchasableAt = null,
                lastBecamePurchasableAt = existingPurchasableAt,
            )
        }

        val csvContent = "$validProductOptionToken,2023-01-08 14:00:00.000,2023-01-12 18:00:00.000"

        env.of(STAGING2) {
            s3Client.put(
                bucketName = S3Buckets.getAnalyticsBucket(env),
                fileName = "product_option_purchasability_tracking_backfill.csv",
                content = csvContent,
            )

            backfila.runBackfill<CatalogProductOptionPurchasabilityTrackingS3Backfill>()

            transactor.callPrimaryReadOnly { session ->
                val trackingRecords = fetchAllTrackingRecords(session)
                assertThat(trackingRecords).hasSize(1)

                val record = trackingRecords[0]
                assertThat(record.lastBecameUnpurchasableAt).isEqualTo(newUnpurchasableAt)
                assertThat(record.lastBecamePurchasableAt).isEqualTo(existingPurchasableAt)
            }
        }
    }

    @Test
    fun `backfill skips updating existing record when conditions are not met`() {
        val existingUnpurchasableAt = DateTime.parse("2023-01-05T15:00:00.000")
        val existingPurchasableAt = DateTime.parse("2023-01-10T16:00:00.000")

        transactor.callPrimary { session ->
            factory.createFromBackfill(
                session = session,
                productOptionToken = validProductOptionToken,
                lastBecameUnpurchasableAt = existingUnpurchasableAt,
                lastBecamePurchasableAt = existingPurchasableAt,
            )
        }

        val csvContent = "$validProductOptionToken,2023-01-08 14:00:00.000,2023-01-12 18:00:00.000"

        env.of(STAGING2) {
            s3Client.put(
                bucketName = S3Buckets.getAnalyticsBucket(env),
                fileName = "product_option_purchasability_tracking_backfill.csv",
                content = csvContent,
            )

            backfila.runBackfill<CatalogProductOptionPurchasabilityTrackingS3Backfill>()

            transactor.callPrimaryReadOnly { session ->
                val trackingRecords = fetchAllTrackingRecords(session)
                assertThat(trackingRecords).hasSize(1)

                val record = trackingRecords[0]
                assertThat(record.lastBecameUnpurchasableAt).isEqualTo(existingUnpurchasableAt)
                assertThat(record.lastBecamePurchasableAt).isEqualTo(existingPurchasableAt)
            }
        }
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `backfill warns about incorrect record format`() {
        val csvContent = """
            $validProductOptionToken,2023-01-01 10:00:00.000,2023-01-02 12:00:00.000,extra_field
            $anotherProductOptionToken,2023-01-03 14:00:00.000,
        """.trimIndent()

        env.of(STAGING2) {
            s3Client.put(
                bucketName = S3Buckets.getAnalyticsBucket(env),
                fileName = "product_option_purchasability_tracking_backfill.csv",
                content = csvContent,
            )

            backfila.runBackfill<CatalogProductOptionPurchasabilityTrackingS3Backfill>()

            transactor.callPrimaryReadOnly { session ->
                val trackingRecords = fetchAllTrackingRecords(session)
                assertThat(trackingRecords).hasSize(1)
                assertThat(trackingRecords[0].productOptionToken).isEqualTo(anotherProductOptionToken)
            }

            assertThat(TestWarningAppender.messages).anyMatch { message ->
                message.contains("Expected 3 fields, got 4:")
            }
        }
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `backfill warns about invalid datetime format`() {
        val csvContent = """
            $validProductOptionToken,invalid_date,2023-01-02 12:00:00.000
            $anotherProductOptionToken,2023-01-03 14:00:00.000,invalid_date_2
        """.trimIndent()

        env.of(STAGING2) {
            s3Client.put(
                bucketName = S3Buckets.getAnalyticsBucket(env),
                fileName = "product_option_purchasability_tracking_backfill.csv",
                content = csvContent,
            )

            backfila.runBackfill<CatalogProductOptionPurchasabilityTrackingS3Backfill>()

            transactor.callPrimaryReadOnly { session ->
                val trackingRecords = fetchAllTrackingRecords(session)
                assertThat(trackingRecords).isEmpty()
            }

            assertThat(TestWarningAppender.messages).anyMatch { message ->
                message.contains("Failed to parse LAST_BECAME_UNPURCHASABLE_AT: invalid_date")
            }
            assertThat(TestWarningAppender.messages).anyMatch { message ->
                message.contains("Failed to parse LAST_BECAME_PURCHASABLE_AT: invalid_date_2")
            }
        }
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `backfill warns about purchasable date before unpurchasable date`() {
        val csvContent = "$validProductOptionToken,2023-01-10 10:00:00.000,2023-01-05 12:00:00.000"

        env.of(STAGING2) {
            s3Client.put(
                bucketName = S3Buckets.getAnalyticsBucket(env),
                fileName = "product_option_purchasability_tracking_backfill.csv",
                content = csvContent,
            )

            backfila.runBackfill<CatalogProductOptionPurchasabilityTrackingS3Backfill>()

            transactor.callPrimaryReadOnly { session ->
                val trackingRecords = fetchAllTrackingRecords(session)
                assertThat(trackingRecords).isEmpty()
            }

            assertThat(TestWarningAppender.messages).anyMatch { message ->
                message.contains("LAST_BECAME_PURCHASABLE_AT") &&
                    message.contains("is before LAST_BECAME_UNPURCHASABLE_AT")
            }
        }
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `backfill warns about empty unpurchasable date`() {
        val csvContent = "$validProductOptionToken,,2023-01-02 12:00:00.000"

        env.of(STAGING2) {
            s3Client.put(
                bucketName = S3Buckets.getAnalyticsBucket(env),
                fileName = "product_option_purchasability_tracking_backfill.csv",
                content = csvContent,
            )

            backfila.runBackfill<CatalogProductOptionPurchasabilityTrackingS3Backfill>()

            transactor.callPrimaryReadOnly { session ->
                val trackingRecords = fetchAllTrackingRecords(session)
                assertThat(trackingRecords).isEmpty()
            }

            assertThat(TestWarningAppender.messages).anyMatch { message ->
                message.contains("Failed to parse LAST_BECAME_UNPURCHASABLE_AT")
            }
        }
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `backfill handles whitespace in CSV fields`() {
        val csvContent = " $validProductOptionToken , 2023-01-01 10:00:00.000 , 2023-01-02 12:00:00.000 "

        env.of(STAGING2) {
            s3Client.put(
                bucketName = S3Buckets.getAnalyticsBucket(env),
                fileName = "product_option_purchasability_tracking_backfill.csv",
                content = csvContent,
            )

            backfila.runBackfill<CatalogProductOptionPurchasabilityTrackingS3Backfill>()

            transactor.callPrimaryReadOnly { session ->
                val trackingRecords = fetchAllTrackingRecords(session)
                assertThat(trackingRecords).hasSize(1)

                val record = trackingRecords[0]
                assertThat(record.productOptionToken).isEqualTo(validProductOptionToken)
                assertThat(record.lastBecameUnpurchasableAt).isEqualTo(DateTime.parse("2023-01-01T10:00:00.000"))
                assertThat(record.lastBecamePurchasableAt).isEqualTo(DateTime.parse("2023-01-02T12:00:00.000"))
            }
        }
    }

    @Test
    @WithLogLevel(LogLevel.ALL)
    fun `backfill continues processing after errors`() {
        val csvContent = """
            $validProductOptionToken,2023-01-01 10:00:00.000,2023-01-02 12:00:00.000
            invalid_token,2023-01-03 14:00:00.000,
            ,2023-01-05 16:00:00.000,2023-01-06 18:00:00.000
            $anotherProductOptionToken,2023-01-07 20:00:00.000,
        """.trimIndent()

        env.of(STAGING2) {
            s3Client.put(
                bucketName = S3Buckets.getAnalyticsBucket(env),
                fileName = "product_option_purchasability_tracking_backfill.csv",
                content = csvContent,
            )

            backfila.runBackfill<CatalogProductOptionPurchasabilityTrackingS3Backfill>()

            transactor.callPrimaryReadOnly { session ->
                val trackingRecords = fetchAllTrackingRecords(session)
                assertThat(trackingRecords).hasSize(2)

                val tokens = trackingRecords.map { it.productOptionToken }
                assertThat(tokens).containsExactlyInAnyOrder(validProductOptionToken, anotherProductOptionToken)
            }

            assertThat(TestWarningAppender.messages).anyMatch { message ->
                message.contains("Invalid product option token, skipping record: invalid_token,2023-01-03 14:00:00.000,")
            }
            assertThat(TestWarningAppender.messages).anyMatch { message ->
                message.contains("Invalid product option token, skipping record: ,2023-01-05 16:00:00.000,2023-01-06 18:00:00.000")
            }
        }
    }

    private fun fetchAllTrackingRecords(session: ReadSession): List<DbCatalogProductOptionPurchasabilityTracking> {
        // bypass index checking for test assertions only
        return session.withoutIndexChecking { createYawnCriteria(DbCatalogProductOptionPurchasabilityTrackingTable).list() }
    }
}
