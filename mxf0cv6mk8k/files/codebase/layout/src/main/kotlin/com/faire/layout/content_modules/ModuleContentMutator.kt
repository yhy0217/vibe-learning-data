package com.faire.layout.content_modules

import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import jakarta.inject.Inject
import jakarta.inject.Singleton

// brands_article -> The type used when content is placed on the actual article web page
// brands_table -> The type used for the same module when placed on the category page
private const val BRANDS_ARTICLE_MODULE_TYPE = "brands_article"
private const val BRANDS_TABLE_MODULE_TYPE = "brands_table"
private val TOP_BRANDS_MODULE_TYPES = setOf(BRANDS_ARTICLE_MODULE_TYPE, BRANDS_TABLE_MODULE_TYPE)

private const val TOP_BRANDS_METHODOLOGY_STRING_KEY = "layout.aeo.top_brands.methodology"

// This is markdown notation. Using > would make the proceeding text in a "highlight" section
private const val BLOCKQUOTE_PREFIX = "> "

/**
 * Applies server-side additions to the raw content string of an AEO module before
 * [ContentModuleParser.parseRawModuleContents] turns it into protos.
 *
 * Which additions apply is decided solely by the module's `module_type`, so callers hand over every
 * module they read and replace the content with whatever comes back; a module type with no
 * applicable mutation is returned untouched. Module types are emitted by an LLM-driven pipeline, so
 * they are trimmed and lowercased before matching.
 *
 * The top-brands module carries a different type on each surface — `brands_article` on hub articles
 * and `brands_table` on category pages — so both qualify for the methodology blockquote.
 *
 * Every addition is appended as its own [ContentModuleParser.DIVIDER]-separated piece so the parser
 * emits it as a standalone [com.faire.layout.content.ModuleContent] rather than merging it into the
 * module's last piece.
 *
 * Mutating here rather than at write time keeps localized copy out of the hour-long DynamoDB row
 * caches, which are keyed without a locale.
 */
@Singleton
internal class ModuleContentMutator @Inject constructor(
    private val stringTranslator: StringTranslator,
) {
    fun applyApplicableMutations(content: String, moduleType: String?, localeKey: LocaleKey): String {
        return when (moduleType?.trim()?.lowercase()) {
            in TOP_BRANDS_MODULE_TYPES -> appendPiece(
                originalContent = content,
                contentToAppend = BLOCKQUOTE_PREFIX +
                    stringTranslator.get(localeKey, TOP_BRANDS_METHODOLOGY_STRING_KEY),
            )
            else -> content
        }
    }

    private fun appendPiece(originalContent: String, contentToAppend: String): String {
        return listOf(originalContent.trimEnd(), ContentModuleParser.DIVIDER, contentToAppend)
            .joinToString("\n")
    }
}
