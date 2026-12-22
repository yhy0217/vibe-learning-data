package com.faire.seo

import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.content_modules.AeoContentService
import com.faire.localization.LocaleKey
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.SEO)

/**
 * Builds the JSON-LD strings that pages embed for crawlers. A page with nothing to describe gets null. A failure to
 * build a schema is logged and also gives null, so a broken schema never fails the request that asked for it.
 */
@Singleton
@TagProductArea(ProductArea.SEO)
internal class PageJsonLdService @Inject constructor(
    private val aeoContentService: AeoContentService,
    private val hubArticleSchemaValuesResolver: HubArticleSchemaValuesResolver,
    private val articleSchemaGenerator: ArticleSchemaGenerator,
    private val gson: Gson,
) {
    fun getAeoArticleSchemaJson(urlIdentifier: String, localeKey: LocaleKey): String? {
        return try {
            val article = aeoContentService.getArticleMetadataWithEffectiveLocale(urlIdentifier, localeKey)
                ?: return null
            val values = hubArticleSchemaValuesResolver.resolve(urlIdentifier, article) ?: return null
            articleSchemaGenerator.generate(values)?.let { gson.toJson(it) }
        } catch (e: Exception) {
            logger.warn(
                e,
                "Failed to build the AEO article JSON-LD; returning no schema",
                CustomLogDetails.metadata("urlIdentifier" to urlIdentifier, "localeKey" to localeKey.toLocaleId()),
            )
            null
        }
    }
}
