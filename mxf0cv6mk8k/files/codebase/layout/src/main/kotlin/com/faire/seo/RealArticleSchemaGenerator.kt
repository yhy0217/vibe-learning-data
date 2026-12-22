package com.faire.seo

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.home.seo.CanonicalUrlCommonUtils
import com.faire.seo.schema.ArticleSchema
import com.faire.seo.schema.OrganizationSchema
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.SEO)
internal class RealArticleSchemaGenerator @Inject constructor(
    private val canonicalUrlCommonUtils: CanonicalUrlCommonUtils,
) : ArticleSchemaGenerator {
    override fun generate(values: ArticleSchemaValues): ArticleSchema? {
        val headline = values.headline.nonBlankOrNull() ?: return null
        return ArticleSchema(
            description = values.description.nonBlankOrNull(),
            headline = headline,
            image = values.imageUrl.nonBlankOrNull(),
            type = values.types?.filter { it.isNotBlank() }?.ifEmpty { null } ?: listOf("Article"),
            author = values.author ?: OrganizationSchema(url = canonicalUrlCommonUtils.localizedSitePrefix()),
            publisher = values.publisher,
            isAccessibleForFree = values.isAccessibleForFree,
            hasPart = values.hasPart?.ifEmpty { null },
            audience = values.audience,
            datePublished = values.datePublished.nonBlankOrNull(),
            dateModified = values.dateModified.nonBlankOrNull(),
            inLanguage = values.inLanguage.nonBlankOrNull(),
            articleSection = values.articleSection.nonBlankOrNull(),
            mainEntityOfPage = values.mainEntityOfPage.nonBlankOrNull(),
        )
    }

    private fun String?.nonBlankOrNull(): String? = this?.takeIf { it.isNotBlank() }
}
