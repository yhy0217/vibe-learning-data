package com.faire.catalogs.replication

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.WebBridgeImportJobQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.WEB_BRIDGE_IMPORT_JOB
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.proto.web_bridge.WebBridgeImportJob
import com.faire.web_bridge.createWebBridgeImportJob
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.WEB_BRIDGE)
internal class WebBridgeImportJobEventConsumerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun `creating web bridge import job works correctly`() {
        val brandToken = Token.generate<BRAND>()
        val jobToken = Token.generate<WEB_BRIDGE_IMPORT_JOB>()
        val lastBatchCompletedAt = clock.currentDateTime()

        // Initially no job should exist
        transactor.callPrimaryReadOnly { session ->
            assertThat(WebBridgeImportJobQueries.findByTokenOrNull(session, jobToken)).isNull()
        }

        // Create the job
        serviceEventFixture.createWebBridgeImportJob(
            token = jobToken,
            brandToken = brandToken,
            status = WebBridgeImportJob.Status.IMPORTING,
            lastBatchCompletedAt = lastBatchCompletedAt,
        )

        // Verify the job was created
        transactor.callPrimaryReadOnly { session ->
            val createdJob = WebBridgeImportJobQueries.findByTokenOrNull(session, jobToken)
            assertThat(createdJob).isNotNull()
            assertThat(createdJob!!.token).isEqualTo(jobToken)
            assertThat(createdJob.status).isEqualTo(WebBridgeImportJob.Status.IMPORTING)
            assertThat(createdJob.brandToken).isEqualTo(brandToken)
            assertThat(createdJob.lastBatchCompletedAt).isEqualTo(lastBatchCompletedAt)
        }
    }
}
