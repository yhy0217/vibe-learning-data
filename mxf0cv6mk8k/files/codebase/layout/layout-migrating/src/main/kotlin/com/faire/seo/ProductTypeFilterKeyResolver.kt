package com.faire.seo

import jakarta.inject.Inject
import jakarta.inject.Singleton

interface ProductTypeFilterKeyResolver {
    fun resolveFilterKeyForCategory(navigationPath: String, productTypeSlug: String): String?
}

@Singleton
class NoOpProductTypeFilterKeyResolver @Inject constructor() : ProductTypeFilterKeyResolver {
    override fun resolveFilterKeyForCategory(navigationPath: String, productTypeSlug: String): String? = null
}
