package com.faire.layout.actions.seo

import com.faire.api.isBadRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.seo.GetNectivAeoMonitoringSignedUploadUrlRequest
import com.faire.layout.seo.NectivAeoMonitoringService
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.net.URL

@TagProductArea(ProductArea.SEO)
internal class NectivAeoMonitoringActionTest {
    private val service = mockk<NectivAeoMonitoringService>()
    private val action = NectivAeoMonitoringAction(nectivAeoMonitoringService = service)

    @Test
    fun `getSignedUploadUrl returns the URL minted by the service as a string`() {
        val expectedUrl = URL("https://s3.example.org/bucket/nectiv/2026-05-14/report.json?sig=test")
        every { service.getSignedUploadUrl("report.json") } returns expectedUrl

        val response = action.getSignedUploadUrl(
            GetNectivAeoMonitoringSignedUploadUrlRequest(fileName = "report.json"),
        )

        assertThat(response.signedUploadUrl).isEqualTo(expectedUrl.toString())
    }

    @Test
    fun `getSignedUploadUrl rejects missing fileName before calling the service`() {
        assertThatThrownBy {
            action.getSignedUploadUrl(
                GetNectivAeoMonitoringSignedUploadUrlRequest(fileName = null),
            )
        }.isBadRequest()
    }

    @Test
    fun `getSignedUploadUrl rejects blank fileName before calling the service`() {
        assertThatThrownBy {
            action.getSignedUploadUrl(
                GetNectivAeoMonitoringSignedUploadUrlRequest(fileName = "   "),
            )
        }.isBadRequest()
    }
}
