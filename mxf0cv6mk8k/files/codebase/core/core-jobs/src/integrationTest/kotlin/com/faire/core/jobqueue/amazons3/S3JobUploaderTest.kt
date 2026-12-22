package com.faire.core.jobqueue.amazons3

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.vendor.amazon.s3.TestAmazonS3Module
import com.faire.persistence.FakeMysqlModule
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import jakarta.inject.Named
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.Rule
import org.junit.Test
import java.net.URI

@TagProductArea(ProductArea.JOBS)
internal class S3JobUploaderTest {
    @get:Rule
    val rule: FaireTestRule = FaireTestRule.Builder()
        .extraModules(
            TestAmazonS3Module,
            FakeMysqlModule,
        )
        .build()

    @Inject
    private lateinit var s3JobUploader: S3JobUploader

    @Inject
    @field:Named("large-sqs-jobs-bucket-name")
    private lateinit var S3_BUCKET_NAME: String

    @Test
    fun `upload returns a properly-formatted S3 URL`() {
        val message = "this is a test message"
        val s3Url = s3JobUploader.upload(message)

        assertThat(s3Url).startsWith("s3://")
        // This will throw an exception if the URL is malformed
        val s3Uri = URI.create(s3Url)
        assertThat(s3Uri.host).isEqualTo(S3_BUCKET_NAME)
    }

    @Test
    fun `uploaded jobs can be downloaded`() {
        val originalMessage = "this is a test message"
        val s3Url = s3JobUploader.upload(originalMessage)

        val downloadedMessage = s3JobUploader.download(s3Url)
        assertThat(downloadedMessage).isEqualTo(originalMessage)
    }

    @Test
    fun `download requires an S3 URL`() {
        assertThatThrownBy {
            s3JobUploader.download("not://an/s3/url")
        }.isInstanceOf(IllegalArgumentException::class.java)
        assertThatThrownBy {
            s3JobUploader.download("s3://malformed url")
        }.isInstanceOf(IllegalArgumentException::class.java)
    }
}
