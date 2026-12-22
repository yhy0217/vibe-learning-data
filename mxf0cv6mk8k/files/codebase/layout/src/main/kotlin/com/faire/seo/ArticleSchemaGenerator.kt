package com.faire.seo

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.seo.schema.ArticleSchema

/**
 * Builds the schema.org Article JSON-LD for any kind of article from caller-supplied values, defaulting the type to a
 * plain `Article` and the author to the Faire Organization. Returns null when no schema should be emitted.
 */
@TagProductArea(ProductArea.SEO)
internal interface ArticleSchemaGenerator {
    fun generate(values: ArticleSchemaValues): ArticleSchema?
}
