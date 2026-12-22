package com.faire.catalogs.products.search.listeners

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductInventorySignals
import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.persistence.search.RecomputeBrandProductSearchIndexOnUpdate
import com.faire.catalogs.products.search.indexer.IndexUpdateRequest.UpdateScope
import com.faire.catalogs.products.search.listeners.service.BrandProductSearchIndexUpdateScopeResolver
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import javax.persistence.Embedded

@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class BrandProductSearchIndexUpdateScopeResolverTest {
    @Test
    fun `returns empty set when the property does not exist on the entity`() {
        val scopes = BrandProductSearchIndexUpdateScopeResolver.resolveChangedScopes(
            entityClass = DbCatalogProduct::class,
            changedPropertyNames = listOf("doesNotExist"),
        )

        assertThat(scopes).isEmpty()
    }

    @Test
    fun `returns empty set for a property with no scope annotation`() {
        val scopes = BrandProductSearchIndexUpdateScopeResolver.resolveChangedScopes(
            entityClass = DbCatalogProduct::class,
            changedPropertyNames = listOf("isCustom"),
        )

        assertThat(scopes).isEmpty()
    }

    @Test
    fun `returns the single annotated scope for a directly annotated property`() {
        val scopes = BrandProductSearchIndexUpdateScopeResolver.resolveChangedScopes(
            entityClass = DbCatalogProduct::class,
            changedPropertyNames = listOf("name"),
        )

        assertThat(scopes).containsExactly(UpdateScope.CORE_DATA)
    }

    @Test
    fun `returns the annotated scope for an embedded property annotated directly on the holder`() {
        val scopes = BrandProductSearchIndexUpdateScopeResolver.resolveChangedScopes(
            entityClass = DbCatalogProduct::class,
            changedPropertyNames = listOf("orderability"),
        )

        assertThat(scopes).containsExactly(UpdateScope.CORE_DATA)
    }

    @Test
    fun `returns every annotated scope for a property annotated with multiple scopes`() {
        val scopes = BrandProductSearchIndexUpdateScopeResolver.resolveChangedScopes(
            entityClass = DbCatalogProductOption::class,
            changedPropertyNames = listOf("states"),
        )

        assertThat(scopes).containsExactlyInAnyOrder(UpdateScope.CORE_DATA, UpdateScope.INVENTORY_UNITS)
    }

    @Test
    fun `unions and dedupes scopes across multiple changed properties on the same entity`() {
        val scopes = BrandProductSearchIndexUpdateScopeResolver.resolveChangedScopes(
            entityClass = DbCatalogProductInventorySignals::class,
            changedPropertyNames = listOf("inventoryStatus", "isSellingFast"),
        )

        assertThat(scopes).containsExactly(UpdateScope.INVENTORY_SIGNALS)
    }

    @Test
    fun `follows an embedded property with no direct annotation to a same-named annotated property on the nested type`() {
        val scopes = BrandProductSearchIndexUpdateScopeResolver.resolveChangedScopes(
            entityClass = HolderWithEmbeddedAnnotatedNested::class,
            changedPropertyNames = listOf("foo"),
        )

        assertThat(scopes).containsExactly(UpdateScope.PRODUCT_TAGS)
    }

    @Test
    fun `returns empty set when the embedded nested type has no matching property`() {
        val scopes = BrandProductSearchIndexUpdateScopeResolver.resolveChangedScopes(
            entityClass = HolderWithEmbeddedButNoMatchingNestedProperty::class,
            changedPropertyNames = listOf("foo"),
        )

        assertThat(scopes).isEmpty()
    }

    private class NestedWithSameNamedAnnotatedProperty {
        @RecomputeBrandProductSearchIndexOnUpdate(UpdateScope.PRODUCT_TAGS)
        val foo: String = "nested"
    }

    private class HolderWithEmbeddedAnnotatedNested {
        @Embedded
        val foo: NestedWithSameNamedAnnotatedProperty = NestedWithSameNamedAnnotatedProperty()
    }

    private class NestedWithNoMatchingProperty {
        val bar: String = "nested"
    }

    private class HolderWithEmbeddedButNoMatchingNestedProperty {
        @Embedded
        val foo: NestedWithNoMatchingProperty = NestedWithNoMatchingProperty()
    }
}
