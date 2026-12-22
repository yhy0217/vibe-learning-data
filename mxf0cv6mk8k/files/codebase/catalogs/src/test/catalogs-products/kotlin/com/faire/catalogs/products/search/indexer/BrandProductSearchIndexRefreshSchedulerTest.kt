package com.faire.catalogs.products.search.indexer

import com.faire.catalogs.products.search.indexer.IndexUpdateRequest.UpdateScope
import com.faire.catalogs.products.search.indexer.service.BrandProductSearchIndexRefreshScheduler
import com.faire.catalogs.products.search.indexer.service.BrandProductSearchIndexWorkOrigin
import com.faire.catalogs.products.search.indexer.service.BrandProductSearchIndexWorkOrigin.PRODUCT_CREATE
import com.faire.catalogs.products.search.indexer.service.BrandProductSearchIndexWorkOrigin.PRODUCT_UPDATE
import com.faire.catalogs.products.search.indexer.service.BrandProductSearchIndexWorkPublisher
import com.faire.catalogs.products.search.indexer.service.SearchIndexSyncContext
import com.faire.catalogs.products.search.indexer.service.SearchIndexSyncPolicy
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.WriteSession
import com.faire.settings.FakeSettings
import com.google.inject.Provider
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class BrandProductSearchIndexRefreshSchedulerTest {
    private val productToken = Token.generate<PRODUCT>()

    private val session = mockk<WriteSession>()

    private val beforeCommitRefreshes =
        mutableListOf<Triple<WriteSession, Token<PRODUCT>, BrandProductSearchIndexWorkOrigin>>()
    private val workPublisher = mockk<BrandProductSearchIndexWorkPublisher> {
        every { publishFullRefreshBeforeCommit(any(), any(), any()) } answers {
            beforeCommitRefreshes += Triple(firstArg(), secondArg(), thirdArg())
        }
    }

    private val searchIndexSyncContext = SearchIndexSyncContext()
    private val scheduler = BrandProductSearchIndexRefreshScheduler(
        searchIndexSyncPolicy = SearchIndexSyncPolicy(FakeSettings.create(), searchIndexSyncContext),
        workPublisherProvider = Provider { workPublisher },
    )

    @Test
    fun `queues one refresh before commit in the write session`() {
        scheduler.schedule(
            session,
            productToken,
            setOf(UpdateScope.CORE_DATA, UpdateScope.PRODUCT_TAGS),
            PRODUCT_UPDATE,
        )

        assertThat(beforeCommitRefreshes).containsExactly(Triple(session, productToken, PRODUCT_UPDATE))
    }

    @Test
    fun `tags the refresh with the origin the listener reports`() {
        scheduler.schedule(session, productToken, setOf(UpdateScope.FULL), PRODUCT_CREATE)

        assertThat(beforeCommitRefreshes).containsExactly(Triple(session, productToken, PRODUCT_CREATE))
    }

    @Test
    fun `queues the refresh when a synchronous refresh covers only some of the changed scopes`() {
        searchIndexSyncContext.withSynchronousScopes(setOf(UpdateScope.CORE_DATA)) {
            scheduler.schedule(
                session,
                productToken,
                setOf(UpdateScope.CORE_DATA, UpdateScope.PRODUCT_TAGS),
                PRODUCT_UPDATE,
            )
        }

        assertThat(beforeCommitRefreshes).containsExactly(Triple(session, productToken, PRODUCT_UPDATE))
    }

    @Test
    fun `queues nothing when a synchronous refresh covers every changed scope`() {
        searchIndexSyncContext.withSynchronousScopes(setOf(UpdateScope.CORE_DATA)) {
            scheduler.schedule(session, productToken, setOf(UpdateScope.CORE_DATA), PRODUCT_UPDATE)
        }

        assertThat(beforeCommitRefreshes).isEmpty()
    }
}
