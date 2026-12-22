package com.faire.layout_compiler.layout_enrichment

import com.faire.common.UrlFactory
import com.faire.common.getRelative
import com.faire.proto.data.Category
import jakarta.inject.Inject
import jakarta.inject.Singleton
import okhttp3.HttpUrl

@Singleton
class CategoryCtaLinkUtil @Inject internal constructor(
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
) {
    fun getCtaLink(categories: List<Category>, filterKeys: List<String>? = null): String {
        return getCtaLinkUrl(categories, filterKeys)?.getRelative() ?: ""
    }

    fun getCtaLinkUrl(categories: List<Category>, filterKeys: List<String>? = null): HttpUrl? {
        return urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)
            .getCategoryPageUrl(categories.mapNotNull { it.urlId }, filterKeys)
    }

    fun getFlashDealCtaLinkUrl(category: String? = null): HttpUrl? {
        return urlFactoryBuilderProvider.get().build(viewOnTheWeb = true).flashSales(category)
    }
}
