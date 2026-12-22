package com.faire.seo

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.home.seo.CanonicalUrlCommonUtils
import com.faire.layout.content_modules.providers.ArticleIdAndMetadata
import com.faire.localization.LocaleKey
import com.faire.seo.support.NormalizedLocaleStringResolver
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.util.Locale

/**
 * Maps a Hub article's metadata to the [ArticleSchemaValues] for its Article JSON-LD, keeping the generator's default
 * type and author and setting no publisher, modified date, paywall or audience. Returns null when the article has
 * neither an H1 nor a title to use as the headline.
 */
@Singleton
@TagProductArea(ProductArea.SEO)
internal class HubArticleSchemaValuesResolver @Inject constructor(
    private val canonicalUrlCommonUtils: CanonicalUrlCommonUtils,
) {
    fun resolve(urlIdentifier: String, article: ArticleIdAndMetadata): ArticleSchemaValues? {
        val metadata = article.metadata
        val headline = metadata.h1?.takeIf { it.isNotBlank() }
            ?: metadata.title?.takeIf { it.isNotBlank() }
            ?: return null
        return ArticleSchemaValues(
            headline = headline,
            description = metadata.metaDescription,
            imageUrl = metadata.image?.url,
            datePublished = metadata.publishedDate,
            inLanguage = toLanguageTag(article.effectiveLocaleKey),
            articleSection = metadata.category,
            mainEntityOfPage = canonicalUrlCommonUtils.hubArticleCanonicalUrl(urlIdentifier.trim()),
        )
    }

    private fun toLanguageTag(localeKey: LocaleKey): String =
        Locale.forLanguageTag(NormalizedLocaleStringResolver.toNormalizedLocaleString(localeKey)).toLanguageTag()
}
