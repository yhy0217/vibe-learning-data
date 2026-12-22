package com.faire.shipping.dtf_invoices.service

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.vendor.amazon.s3.S3Bucket
import com.faire.core.vendor.amazon.s3.S3ObjectMetadata
import com.faire.core.vendor.amazon.s3.TypeSafeBucketS3Client
import com.faire.csv.rows.NonEmptyRowSequence
import com.faire.csv.rows.Row
import com.opencsv.CSVReader
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

private const val BUCKET_NAME = "shipping-carrier-dtf-invoices"

@Singleton
@TagProductArea(ProductArea.DUTIES)
internal class DtfInvoiceCsvFetcher @Inject constructor(
    private val s3Client: TypeSafeBucketS3Client,
    s3BucketFactory: S3Bucket.Factory,
) {
    private val bucket by lazy { s3BucketFactory.forName(BUCKET_NAME) }

    fun listObjects(feed: DtfInvoiceFeed): DtfInvoiceObjectListing {
        val listed = try {
            s3Client.listObjects(bucket, feed.s3Prefix)
        } catch (e: Exception) {
            return DtfInvoiceObjectListing.ListFailed(e)
        }

        return DtfInvoiceObjectListing.Listed(
            objects = listed.filter {
                !it.key.endsWith("/") && it.sizeBytes > 0L && !feed.isMoved(it.key)
            },
        )
    }

    fun move(feed: DtfInvoiceFeed, key: String, destination: DtfInvoiceMoveDestination): DtfInvoiceMoveResult {
        if (!key.startsWith(feed.s3Prefix) || feed.isMoved(key)) {
            return DtfInvoiceMoveResult.Failed(
                cause = IllegalStateException("S3 object key is not an unprocessed feed object"),
            )
        }

        return try {
            s3Client.copy(bucket, key, feed.prefixFor(destination) + key.removePrefix(feed.s3Prefix))
            s3Client.delete(bucket, key)
            DtfInvoiceMoveResult.Moved
        } catch (e: Exception) {
            DtfInvoiceMoveResult.Failed(cause = e)
        }
    }

    fun fetchRows(feed: DtfInvoiceFeed, metadata: S3ObjectMetadata): DtfInvoiceFetchResult {
        if (!metadata.key.startsWith(feed.s3Prefix)) {
            return DtfInvoiceFetchResult.Failure(
                key = metadata.key,
                cause = IllegalStateException("S3 object key is not under feed prefix"),
            )
        }

        return try {
            // We don't stream because we store the row objects in memory anyway. Future-proof by
            // pre-processing so rows for one tracking code can be streamed in small batches.
            val rows = s3Client.readFile(bucket, metadata.key) { inputStream ->
                CSVReader(inputStream.bufferedReader()).use { csvReader ->
                    NonEmptyRowSequence(csvReader.iterator()).toList()
                }
            }
            when {
                rows == null -> DtfInvoiceFetchResult.Failure(
                    key = metadata.key,
                    cause = IllegalStateException("S3 object could not be read"),
                )
                rows.isEmpty() && metadata.sizeBytes > 0L -> DtfInvoiceFetchResult.Failure(
                    key = metadata.key,
                    cause = IllegalStateException("S3 object produced no rows"),
                )
                else -> DtfInvoiceFetchResult.Fetched(
                    key = metadata.key,
                    sizeBytes = metadata.sizeBytes,
                    lastModified = metadata.lastModified,
                    rows = rows,
                )
            }
        } catch (e: Exception) {
            DtfInvoiceFetchResult.Failure(
                key = metadata.key,
                cause = e,
            )
        }
    }
}

private fun DtfInvoiceFeed.isMoved(key: String): Boolean =
    key.startsWith(processedPrefix) || key.startsWith(failedPrefix)

internal sealed interface DtfInvoiceObjectListing {
    /**
     * [objects] is every unprocessed object in the prefix: directory keys, zero-byte objects and anything already moved
     * under [DtfInvoiceFeed.processedPrefix] or [DtfInvoiceFeed.failedPrefix] are dropped.
     */
    data class Listed(val objects: List<S3ObjectMetadata>) : DtfInvoiceObjectListing

    data class ListFailed(val cause: Throwable) : DtfInvoiceObjectListing
}

internal sealed interface DtfInvoiceMoveResult {
    data object Moved : DtfInvoiceMoveResult

    data class Failed(val cause: Throwable) : DtfInvoiceMoveResult
}

internal sealed interface DtfInvoiceFetchResult {
    val key: String

    data class Fetched(
        override val key: String,
        val sizeBytes: Long,
        val lastModified: DateTime,
        val rows: List<Row>,
    ) : DtfInvoiceFetchResult

    data class Failure(
        override val key: String,
        val cause: Throwable,
    ) : DtfInvoiceFetchResult
}
