package com.faire.catalogs.products.search.indexer

import com.faire.catalogs.products.search.indexer.IndexUpdateRequest.UpdateScope
import com.faire.catalogs.products.search.indexer.service.SearchIndexSyncContext
import com.faire.catalogs.products.search.indexer.service.SearchIndexSyncPolicy
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.BrandFacingProductSearchSettings.ENABLED_BRAND_FACING_PRODUCT_SEARCH_SYNC_SOURCES
import com.faire.product.ProductCreationSource
import com.faire.proto.data.Product.CreatedWith
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class SearchIndexSyncPolicyTest {
    private val settings = mockk<Settings>()
    private val searchIndexSyncContext = SearchIndexSyncContext()
    private val policy = SearchIndexSyncPolicy(settings, searchIndexSyncContext)

    @Test
    fun `indexesSynchronously is true only for a source whose createdWith is enabled`() {
        every { settings.get(ENABLED_BRAND_FACING_PRODUCT_SEARCH_SYNC_SOURCES) } returns
            listOf(CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT)

        assertThat(policy.indexesSynchronously(sourceWith(CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT))).isTrue()
        assertThat(policy.indexesSynchronously(sourceWith(CreatedWith.ADMIN_BULK_IMPORT_CSV))).isFalse()
        assertThat(policy.indexesSynchronously(null)).isFalse()
    }

    @Test
    fun `asyncListenerScopes subtracts scopes already refreshed synchronously`() {
        val result = searchIndexSyncContext.withSynchronousScopes(setOf(UpdateScope.CORE_DATA)) {
            policy.asyncListenerScopes(setOf(UpdateScope.CORE_DATA, UpdateScope.INVENTORY_SIGNALS))
        }

        assertThat(result).containsExactly(UpdateScope.INVENTORY_SIGNALS)
    }

    @Test
    fun `asyncListenerScopes subtracts scopes left for the nightly rebuild`() {
        val result = searchIndexSyncContext.withDeferredScopes(setOf(UpdateScope.PUBLISH_READINESS)) {
            policy.asyncListenerScopes(setOf(UpdateScope.PUBLISH_READINESS, UpdateScope.CORE_DATA))
        }

        assertThat(result).containsExactly(UpdateScope.CORE_DATA)
    }

    @Test
    fun `asyncListenerScopes returns the changed scopes when no synchronous refresh handled them`() {
        val changedScopes = setOf(UpdateScope.CORE_DATA, UpdateScope.PRODUCT_TAGS)

        assertThat(policy.asyncListenerScopes(changedScopes)).isEqualTo(changedScopes)
    }

    private fun sourceWith(createdWith: CreatedWith): ProductCreationSource =
        ProductCreationSource(createdBy = null, createdByUserToken = null, createdWith = createdWith)
}
