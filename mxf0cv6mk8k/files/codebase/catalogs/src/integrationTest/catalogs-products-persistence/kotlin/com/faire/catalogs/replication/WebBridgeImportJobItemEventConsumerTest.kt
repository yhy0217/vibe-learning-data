package com.faire.catalogs.replication

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.WebBridgeImportJobItemQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.WEB_BRIDGE_IMPORT_JOB
import com.faire.common.TokenType.WEB_BRIDGE_IMPORT_JOB_ITEM
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.proto.web_bridge.WebBridgeImportJob
import com.faire.web_bridge.createWebBridgeImportJob
import com.faire.web_bridge.createWebBridgeImportJobItem
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.WEB_BRIDGE)
internal class WebBridgeImportJobItemEventConsumerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `creating web bridge import job item works correctly`() {
        val brandToken = Token.generate<BRAND>()
        val jobToken = Token.generate<WEB_BRIDGE_IMPORT_JOB>()
        val itemToken = Token.generate<WEB_BRIDGE_IMPORT_JOB_ITEM>()
        val itemProductToken = Token.generate<PRODUCT>()
        val sourceItemId = "source-item-123"

        // Create the parent import job first
        serviceEventFixture.createWebBridgeImportJob(
            token = jobToken,
            brandToken = brandToken,
            status = WebBridgeImportJob.Status.IMPORTING,
            lastBatchCompletedAt = null,
        )

        // Initially no item should exist
        transactor.callPrimaryReadOnly { session ->
            assertThat(WebBridgeImportJobItemQueries.findByTokenOrNull(session, itemToken)).isNull()
        }

        // Create the item
        serviceEventFixture.createWebBridgeImportJobItem(
            token = itemToken,
            importJobToken = jobToken,
            productToken = itemProductToken,
            sourceItemId = sourceItemId,
            status = WebBridgeImportJob.Status.COMPLETED,
        )

        // Verify the item was created
        transactor.callPrimaryReadOnly { session ->
            val createdItem = WebBridgeImportJobItemQueries.findByTokenOrNull(session, itemToken)
            assertThat(createdItem).isNotNull()
            with(createdItem!!) {
                assertThat(token).isEqualTo(itemToken)
                assertThat(status).isEqualTo(WebBridgeImportJob.Status.COMPLETED)
                assertThat(importJobToken).isEqualTo(jobToken)
                assertThat(productToken).isEqualTo(itemProductToken)
                assertThat(sourceItemId).isEqualTo(sourceItemId)
            }
        }
    }
}
