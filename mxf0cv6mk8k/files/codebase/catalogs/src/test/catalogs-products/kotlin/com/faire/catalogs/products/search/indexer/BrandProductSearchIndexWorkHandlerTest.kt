package com.faire.catalogs.products.search.indexer

import com.faire.catalogs.products.search.indexer.IndexUpdateRequest.UpdateScope
import com.faire.catalogs.products.search.indexer.service.BrandProductSearchIndexWorkHandler
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.proto.products.search_index.BrandProductSearchIndexRefresh
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import com.faire.proto.products.search_index.BrandProductSearchIndexRefresh.UpdateScope as ProtoUpdateScope

private const val NOW_MILLIS = 1_700_000_500_000L
private const val EVENT_MILLIS = 1_700_000_000_000L

@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class BrandProductSearchIndexWorkHandlerTest {
    private data class RefreshCall(
        val requests: List<IndexUpdateRequest>,
        val eventTimestampMillis: Long,
        val jobProcessingStartTimeMillis: Long,
        val mode: IndexRefreshMode,
    )

    private val refreshCalls = mutableListOf<RefreshCall>()
    private val refresher = mockk<BrandProductSearchIndexRefresher> {
        every { refreshIndexes(any(), any(), any(), any(), any(), any()) } answers {
            refreshCalls.add(
                RefreshCall(
                    requests = firstArg(),
                    eventTimestampMillis = secondArg(),
                    jobProcessingStartTimeMillis = thirdArg(),
                    mode = arg(3),
                ),
            )
        }
    }
    private val clock = mockk<Clock> { every { currentTimeMillis() } returns NOW_MILLIS }
    private val handler = BrandProductSearchIndexWorkHandler(refresher, clock)

    @Test
    fun `handle expands a FULL operation into a full index refresh`() {
        val productToken = Token.generate<PRODUCT>()
        val payload = BrandProductSearchIndexRefresh(
            productToken = productToken.id,
            eventTimestampMillis = EVENT_MILLIS,
            updateScope = ProtoUpdateScope.FULL,
        )

        handler.handle(payload)

        assertThat(refreshCalls).containsExactly(
            RefreshCall(
                requests = listOf(IndexUpdateRequest.of(productToken, EVENT_MILLIS, UpdateScope.FULL)),
                eventTimestampMillis = EVENT_MILLIS,
                jobProcessingStartTimeMillis = NOW_MILLIS,
                mode = IndexRefreshMode.ASYNC,
            ),
        )
    }

    @Test
    fun `handle expands a partial operation`() {
        val productToken = Token.generate<PRODUCT>()
        val payload = BrandProductSearchIndexRefresh(
            productToken = productToken.id,
            eventTimestampMillis = EVENT_MILLIS,
            updateScope = ProtoUpdateScope.INVENTORY_SIGNALS,
        )

        handler.handle(payload)

        assertThat(refreshCalls.single().requests)
            .containsExactly(IndexUpdateRequest.of(productToken, EVENT_MILLIS, UpdateScope.INVENTORY_SIGNALS))
    }
}
