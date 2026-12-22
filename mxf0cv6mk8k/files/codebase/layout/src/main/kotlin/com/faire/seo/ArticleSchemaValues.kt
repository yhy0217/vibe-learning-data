package com.faire.seo

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.seo.schema.AudienceSchema
import com.faire.seo.schema.CreativeWork
import com.faire.seo.schema.OrganizationSchema

/**
 * Article values an [ArticleSchemaGenerator] turns into an [com.faire.seo.schema.ArticleSchema], independent of the
 * kind of article. The generator fills in a null or blank [types] with a plain `Article` and a null [author] with the
 * Faire Organization. Other optional values that are null, blank or empty are left out of the generated schema.
 */
@TagProductArea(ProductArea.SEO)
internal data class ArticleSchemaValues(
    val description: String? = null,
    val headline: String,
    val imageUrl: String? = null,
    val types: List<String>? = null,
    val author: OrganizationSchema? = null,
    val publisher: OrganizationSchema? = null,
    val isAccessibleForFree: Boolean? = null,
    val hasPart: List<CreativeWork>? = null,
    val audience: AudienceSchema? = null,
    val datePublished: String? = null,
    val dateModified: String? = null,
    val inLanguage: String? = null,
    val articleSection: String? = null,
    val mainEntityOfPage: String? = null,
)
