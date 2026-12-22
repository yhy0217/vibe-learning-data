package com.faire.layout.seo

import com.faire.api.isBadRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.layout.seo.NectivAeoMonitoringService.Companion.BUCKET_LOGICAL_NAME
import com.faire.layout.seo.NectivAeoMonitoringService.Companion.NECTIV_FOLDER
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.Test
import java.net.URL

private val TEST_NOW: DateTime = DateTime(2026, 5, 14, 23, 30, 0, DateTimeZone.UTC)
private val TEST_DATE: String = TEST_NOW.toLocalDate().toString()
private const val INVALID_FILE_NAME_MESSAGE = "Invalid file name"
private const val MAX_FILE_NAME_LENGTH = 200

@TagProductArea(ProductArea.SEO)
internal class NectivAeoMonitoringServiceTest {
    private val s3Client = mockk<S3Client>()
    private val clock = TestClock(TEST_NOW)
    private val service = NectivAeoMonitoringService(s3Client = s3Client, clock = clock)

    @Test
    fun `getSignedUploadUrl mints URL under nectiv UTC-date prefix in the temp bucket`() {
        val expectedUrl = URL("https://s3.example.org/some-bucket/nectiv/$TEST_DATE/report.json?sig=test")
        // The stub binds the exact bucket and key — if the service produces any other key, MockK
        // throws `MockKException` and the test fails. That makes the returned-URL assertion
        // implicitly cover the routing logic without needing `verify`.
        every {
            s3Client.getSignedUploadUrl(BUCKET_LOGICAL_NAME, "$NECTIV_FOLDER/$TEST_DATE/report.json")
        } returns expectedUrl

        val actual = service.getSignedUploadUrl("report.json")

        assertThat(actual).isEqualTo(expectedUrl)
    }

    @Test
    fun `getSignedUploadUrl uses UTC date, not local time-zone date, for the folder`() {
        // 02:30 UTC on May 15 — which is May 14 in EST. We want UTC.
        val testNow = DateTime(2026, 5, 15, 2, 30, 0, DateTimeZone.UTC)
        val expectedDate = testNow.toLocalDate().toString()
        clock.setNow(testNow)
        val expectedUrl = URL("https://s3.example.org/test-utc")
        every {
            s3Client.getSignedUploadUrl(BUCKET_LOGICAL_NAME, "$NECTIV_FOLDER/$expectedDate/report.json")
        } returns expectedUrl

        val actual = service.getSignedUploadUrl("report.json")

        assertThat(actual).isEqualTo(expectedUrl)
    }

    @Test
    fun `getSignedUploadUrl accepts mixed-case json extension`() {
        val expectedUrl = URL("https://s3.example.org/test-mixed-case")
        every {
            s3Client.getSignedUploadUrl(BUCKET_LOGICAL_NAME, "$NECTIV_FOLDER/$TEST_DATE/Report.JSON")
        } returns expectedUrl

        val actual = service.getSignedUploadUrl("Report.JSON")

        assertThat(actual).isEqualTo(expectedUrl)
    }

    @Test
    fun `getSignedUploadUrl rejects blank file name`() {
        assertThatThrownBy { service.getSignedUploadUrl("") }
            .isBadRequest(INVALID_FILE_NAME_MESSAGE)

        assertThatThrownBy { service.getSignedUploadUrl("   ") }
            .isBadRequest(INVALID_FILE_NAME_MESSAGE)
    }

    @Test
    fun `getSignedUploadUrl rejects file name without json extension`() {
        listOf(
            "report",
            "report.txt",
            "report.csv",
            "report.json.gz",
            "report.jsonx",
            "json",
        ).forEach { invalidName ->
            assertThatThrownBy { service.getSignedUploadUrl(invalidName) }
                .describedAs("Expected rejection for: %s", invalidName)
                .isBadRequest(INVALID_FILE_NAME_MESSAGE)
        }
    }

    @Test
    fun `getSignedUploadUrl rejects file name containing forward slash`() {
        assertThatThrownBy { service.getSignedUploadUrl("subdir/report.json") }
            .isBadRequest(INVALID_FILE_NAME_MESSAGE)

        assertThatThrownBy { service.getSignedUploadUrl("/report.json") }
            .isBadRequest(INVALID_FILE_NAME_MESSAGE)
    }

    @Test
    fun `getSignedUploadUrl rejects file name containing backslash`() {
        assertThatThrownBy { service.getSignedUploadUrl("subdir\\report.json") }
            .isBadRequest(INVALID_FILE_NAME_MESSAGE)
    }

    @Test
    fun `getSignedUploadUrl rejects file name containing parent directory segment`() {
        assertThatThrownBy { service.getSignedUploadUrl("..report.json") }
            .isBadRequest(INVALID_FILE_NAME_MESSAGE)

        assertThatThrownBy { service.getSignedUploadUrl("re..port.json") }
            .isBadRequest(INVALID_FILE_NAME_MESSAGE)
    }

    @Test
    fun `getSignedUploadUrl rejects file name starting with dot`() {
        // Prevents `.json` (extension only, no base name) and other dotfile patterns.
        assertThatThrownBy { service.getSignedUploadUrl(".json") }
            .isBadRequest(INVALID_FILE_NAME_MESSAGE)

        assertThatThrownBy { service.getSignedUploadUrl(".hidden.json") }
            .isBadRequest(INVALID_FILE_NAME_MESSAGE)
    }

    @Test
    fun `getSignedUploadUrl rejects file name containing control characters`() {
        assertThatThrownBy { service.getSignedUploadUrl("report\u0000.json") }
            .isBadRequest(INVALID_FILE_NAME_MESSAGE)

        assertThatThrownBy { service.getSignedUploadUrl("report\n.json") }
            .isBadRequest(INVALID_FILE_NAME_MESSAGE)
    }

    @Test
    fun `getSignedUploadUrl rejects file name containing whitespace`() {
        // Leading space in particular would create a key like `nectiv/<date>/ report.json`,
        // which a downstream reader looking up `report.json` would miss.
        listOf(
            " report.json",
            "report.json ",
            "my report.json",
            "report.json\t",
        ).forEach { invalidName ->
            assertThatThrownBy { service.getSignedUploadUrl(invalidName) }
                .describedAs("Expected rejection for: %s", invalidName)
                .isBadRequest(INVALID_FILE_NAME_MESSAGE)
        }
    }

    @Test
    fun `getSignedUploadUrl rejects file name longer than the maximum allowed length`() {
        val tooLong = "a".repeat(MAX_FILE_NAME_LENGTH) + ".json"

        assertThatThrownBy { service.getSignedUploadUrl(tooLong) }
            .isBadRequest(INVALID_FILE_NAME_MESSAGE)
    }

    @Test
    fun `error message never echoes the supplied filename`() {
        // The endpoint is publicly reachable; the validation message must stay generic so we don't
        // disclose to unauthenticated probes which rule tripped or that we reflect input back.
        listOf("../etc/passwd", "/etc/passwd").forEach { sensitiveInput ->
            assertThatThrownBy { service.getSignedUploadUrl(sensitiveInput) }
                .describedAs("Expected generic rejection for: %s", sensitiveInput)
                .isBadRequest()
                .satisfies({ thrown ->
                    assertThat(thrown.message).doesNotContain(sensitiveInput)
                    assertThat(thrown.message).doesNotContain("passwd")
                    assertThat(thrown.message).doesNotContain("..")
                    assertThat(thrown.message).doesNotContain("/")
                })
        }
    }
}
