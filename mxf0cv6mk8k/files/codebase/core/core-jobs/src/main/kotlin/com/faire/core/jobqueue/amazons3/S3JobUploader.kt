package com.faire.core.jobqueue.amazons3

import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.core.vendor.amazon.s3.S3Url
import jakarta.inject.Inject
import jakarta.inject.Named
import java.io.IOException
import java.util.UUID

/**
 * Uploads SQS jobs that are too big for SQS to an S3 bucket. Also downloads jobs stored in S3 for consumers.
 */
internal class S3JobUploader @Inject constructor() {
    @Inject
    private lateinit var s3Client: S3Client

    @Inject
    @field:Named("large-sqs-jobs-bucket-name")
    private lateinit var S3_BUCKET_NAME: String

    /**
     * Upload the job message to an S3 bucket with a randomly-generated filename and return the S3 URL.
     */
    fun upload(message: String): String {
        val s3Filename = UUID.randomUUID().toString()
        s3Client.put(S3_BUCKET_NAME, s3Filename, message)
        return S3Url.formatUrl(S3_BUCKET_NAME, s3Filename)
    }

    /**
     * Get the file at the specified URL from S3 and return the job message it contains.
     */
    fun download(message: String): String {
        val s3Url = S3Url.parse(message)
        val s3BucketName = s3Url.bucketName
        val s3Filename = s3Url.objectKey

        val s3Message = s3Client.getInputStream(s3BucketName, s3Filename)
            ?: throw IOException("Could not get file named $s3Filename from bucket named $s3BucketName")
        return s3Message.bufferedReader(Charsets.UTF_8)
            .use {
                it.readText()
            }
    }

    companion object {
        /** Header/metadata key for flagging that a job was uploaded to S3. */
        const val STORED_IN_S3 = "Stored-In-S3"

        /** The maximum job size we will allow to be uploaded to S3 */
        const val S3_MAX_FILE_BYTES = 10L * 1024L * 1024L
    }
}
