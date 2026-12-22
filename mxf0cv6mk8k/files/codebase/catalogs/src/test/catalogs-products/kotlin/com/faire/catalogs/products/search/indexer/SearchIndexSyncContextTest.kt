package com.faire.catalogs.products.search.indexer

import com.faire.catalogs.products.search.indexer.IndexUpdateRequest.UpdateScope
import com.faire.catalogs.products.search.indexer.service.SearchIndexSyncContext
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class SearchIndexSyncContextTest {
    private val context = SearchIndexSyncContext()

    @Test
    fun `no scopes are handled synchronously by default`() {
        assertThat(context.synchronouslyHandledScopes()).isEmpty()
    }

    @Test
    fun `declares scopes only within the block`() {
        val insideBlock = context.withSynchronousScopes(setOf(UpdateScope.FULL)) {
            context.synchronouslyHandledScopes()
        }

        assertThat(insideBlock).containsExactly(UpdateScope.FULL)
        assertThat(context.synchronouslyHandledScopes()).isEmpty()
    }

    @Test
    fun `nested blocks union scopes and restore the previous set on exit`() {
        context.withSynchronousScopes(setOf(UpdateScope.CORE_DATA)) {
            context.withSynchronousScopes(setOf(UpdateScope.INVENTORY_UNITS)) {
                assertThat(context.synchronouslyHandledScopes())
                    .containsExactlyInAnyOrder(UpdateScope.CORE_DATA, UpdateScope.INVENTORY_UNITS)
            }
            assertThat(context.synchronouslyHandledScopes()).containsExactly(UpdateScope.CORE_DATA)
        }

        assertThat(context.synchronouslyHandledScopes()).isEmpty()
    }

    @Test
    fun `deferred scopes are declared only within the block and kept apart from synchronous ones`() {
        val insideBlock = context.withDeferredScopes(setOf(UpdateScope.PUBLISH_READINESS)) {
            context.deferredScopes() to context.synchronouslyHandledScopes()
        }

        assertThat(insideBlock).isEqualTo(setOf(UpdateScope.PUBLISH_READINESS) to setOf<UpdateScope>())
        assertThat(context.deferredScopes()).isEmpty()
    }

    @Test
    fun `restores the previous set even when the block throws`() {
        assertThatThrownBy {
            context.withSynchronousScopes(setOf(UpdateScope.FULL)) {
                error("boom")
            }
        }.isInstanceOf(IllegalStateException::class.java)

        assertThat(context.synchronouslyHandledScopes()).isEmpty()
    }
}
