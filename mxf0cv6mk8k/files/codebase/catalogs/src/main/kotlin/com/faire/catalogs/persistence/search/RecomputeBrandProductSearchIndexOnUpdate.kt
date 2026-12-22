package com.faire.catalogs.persistence.search

import com.faire.catalogs.products.search.indexer.IndexUpdateRequest

@Target(AnnotationTarget.PROPERTY)
@Retention(AnnotationRetention.RUNTIME)
annotation class RecomputeBrandProductSearchIndexOnUpdate(
    vararg val updateScopes: IndexUpdateRequest.UpdateScope,
)
