package com.faire.catalogs.products.publish_readiness

import com.faire.backfila.client.BackfillConfig
import com.faire.catalogs.products.publish_readiness.backfill.DraftPublishReadinessBackfill
import com.faire.catalogs.products.publish_readiness.backfill.DraftPublishReadinessBackfill.Parameters
import com.faire.catalogs.products.publish_readiness.service.DraftPublishReadinessRecorder
import com.faire.catalogs.products.search.indexer.IndexUpdateRequest.UpdateScope
import com.faire.catalogs.products.search.indexer.service.SearchIndexSyncContext
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource

@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class DraftPublishReadinessBackfillTest {
    private val recorder: DraftPublishReadinessRecorder = mockk()
    private val searchIndexSyncContext = SearchIndexSyncContext()
    private val backfill = DraftPublishReadinessBackfill(recorder, searchIndexSyncContext)

    @ParameterizedTest
    @MethodSource("deferredScopesWhileRecording")
    fun `leaves publish readiness for the nightly rebuild unless refreshSearchIndex is set`(
        refreshSearchIndex: Boolean,
        expectedDeferredScopes: Set<UpdateScope>,
    ) {
        val drafts = listOf(Token.generate<PRODUCT>())
        var deferredScopesWhileRecording: Set<UpdateScope>? = null
        every { recorder.record(drafts) } answers {
            deferredScopesWhileRecording = searchIndexSyncContext.deferredScopes()
            setOf()
        }

        backfill.runBatch(
            drafts,
            BackfillConfig(
                parameters = Parameters(brandTokens = null, refreshSearchIndex = refreshSearchIndex),
                parametersMap = mapOf(),
                dryRun = false,
                backfillId = "draft-publish-readiness-test",
            ),
        )

        assertThat(deferredScopesWhileRecording).isEqualTo(expectedDeferredScopes)
    }

    companion object {
        @JvmStatic
        fun deferredScopesWhileRecording(): List<Arguments> = listOf(
            Arguments.of(false, setOf(UpdateScope.PUBLISH_READINESS)),
            Arguments.of(true, setOf<UpdateScope>()),
        )
    }
}
