package com.faire.layout.logged_out.category_page

import com.faire.localization.LocaleKey
import com.faire.proto.seo.GetCategoryPageAiContentResponse
import com.faire.seo.SeoKeywordService
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class LoggedOutCategoryPageAiContentCache @Inject internal constructor(
    private val seoKeywordService: SeoKeywordService,
) {
    fun getAiContent(pathIdentifier: String, localeKey: LocaleKey): GetCategoryPageAiContentResponse? {
        val seoResult = seoKeywordService.getCategoryPageAiContent(pathIdentifier, localeKey.language.name)
        return seoResult?.let { result ->
            GetCategoryPageAiContentResponse(
                metaDescriptionAiText = result.metaDescriptionAiText,
                pageDescriptionTitleAiText = result.pageDescriptionTitleAiText,
                pageDescriptionAiText = result.pageDescriptionAiText,
                subtitleAiText = result.subtitleAiText,
                subcategoryCarouselTitleAiText = result.subcategoryCarouselTitleAiText,
                featuredBrandsTitleAiText = result.featuredBrandsTitleAiText,
                productsGridTitleAiText = result.productsGridTitleAiText,
            )
        }
    }
}
