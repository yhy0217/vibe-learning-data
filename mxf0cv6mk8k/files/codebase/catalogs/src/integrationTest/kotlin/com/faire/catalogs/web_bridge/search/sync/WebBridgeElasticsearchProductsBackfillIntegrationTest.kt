package com.faire.catalogs.web_bridge.search.sync

import com.faire.backfila.client.BackfillConfig
import com.faire.catalogs.TestCatalogsRealElasticsearchModule
import com.faire.catalogs.web_bridge.WebBridgeModule
import com.faire.catalogs.web_bridge.createWebBridgeRun
import com.faire.catalogs.web_bridge.search.sync.backfill.WebBridgeElasticsearchProductsBackfill
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.ServiceEventFixture
import com.faire.core.jobqueue.amazonsqs.InMemorySqsModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.Transactor
import com.faire.proto.web_bridge.WebBridgeRun
import com.faire.search.ElasticsearchIndexingBackfill
import com.google.inject.Module
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import okio.ByteString.Companion.encodeUtf8
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.WEB_BRIDGE)
internal class WebBridgeElasticsearchProductsBackfillIntegrationTest {
    @MiskTestModule
    val module: Module = Modules.combine(
        TestCatalogsRealElasticsearchModule,
        object : KAbstractModule() {
            override fun configure() {
                install(InMemorySqsModule)
                install(WebBridgeModule)
            }
        },
    )

    @Inject
    private lateinit var backfill: WebBridgeElasticsearchProductsBackfill

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var transactor: Transactor

    private val brand1 = Token.generate<BRAND>()
    private val brand2 = Token.generate<BRAND>()
    private val brand3 = Token.generate<BRAND>()

    @Test
    fun `backfillCriteria returns only completed runs`() {
        createRun(brand1, WebBridgeRun.Status.COMPLETED)
        createRun(brand2, WebBridgeRun.Status.RUNNING)
        createRun(brand3, WebBridgeRun.Status.COMPLETED)

        val brandTokens = transactor.callPrimaryReadOnly { session ->
            backfill.backfillCriteria(session, backfillConfig()).list().map { it.brandToken }
        }

        assertThat(brandTokens).containsExactlyInAnyOrder(brand1, brand3)
    }

    @Test
    fun `backfillCriteria excludes failed runs`() {
        createRun(brand1, WebBridgeRun.Status.COMPLETED)
        createRun(brand2, WebBridgeRun.Status.FAILED)

        val brandTokens = transactor.callPrimaryReadOnly { session ->
            backfill.backfillCriteria(session, backfillConfig()).list().map { it.brandToken }
        }

        assertThat(brandTokens).containsExactly(brand1)
    }

    @Test
    fun `backfillCriteria includes multiple completed runs for same brand`() {
        createRun(brand1, WebBridgeRun.Status.COMPLETED)
        createRun(brand1, WebBridgeRun.Status.COMPLETED)

        val runs = transactor.callPrimaryReadOnly { session ->
            backfill.backfillCriteria(session, backfillConfig()).list()
        }

        assertThat(runs).hasSize(2)
        assertThat(runs.map { it.brandToken }).containsOnly(brand1)
    }

    private fun createRun(brandToken: Token<BRAND>, status: WebBridgeRun.Status) {
        serviceEventFixture.createWebBridgeRun(
            brandToken = brandToken,
            status = status,
        )
    }

    private fun backfillConfig(
        isRebuild: Boolean = true,
    ): BackfillConfig<ElasticsearchIndexingBackfill.Parameters> {
        return BackfillConfig(
            parameters = ElasticsearchIndexingBackfill.Parameters(isRebuildBackfill = isRebuild),
            parametersMap = mapOf("isRebuildBackfill" to isRebuild.toString().encodeUtf8()),
            dryRun = true,
            backfillId = "test-backfill",
        )
    }
}
