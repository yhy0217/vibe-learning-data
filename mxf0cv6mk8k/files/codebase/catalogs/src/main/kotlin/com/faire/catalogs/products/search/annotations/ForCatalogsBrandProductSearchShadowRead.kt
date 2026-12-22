package com.faire.catalogs.products.search.annotations

import jakarta.inject.Qualifier

/**
 * Qualifier for providing the shadow read executor for the catalogs brand product search.
 */
@Qualifier
@Retention(AnnotationRetention.RUNTIME)
annotation class ForCatalogsBrandProductSearchShadowRead
