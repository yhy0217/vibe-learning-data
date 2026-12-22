package com.faire.catalogs.localization.backfill

import app.cash.backfila.client.Description
import com.faire.backfila.client.BaseBackfillConfig
import com.faire.backfila.client.CreateBackfillConfig
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductTable
import com.faire.catalogs.persistence.queries.ProductVariationMapQueries
import com.faire.catalogs.persistence.translations.entities.DbCatalogTranslation
import com.faire.common.TokenType.PRODUCT
import com.faire.common.applyIfNotEmpty
import com.faire.common.splitByWhitespace
import com.faire.common.toToken
import com.faire.common.toTokenOrNull
import com.faire.core.common.NeverNotify
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.DbMutableLocalizableEntity
import com.faire.localization.LocaleKey.Companion.ENGLISH
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.translator.client.backfill.BaseExposedEntityLocalizationBackfill
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val NO_BREAK_SPACE = '\u00A0'

/**
 * Backfills missing-locale translations for a product **and all of its localizable child entities** through the
 * standard async machine-translation pipeline (via [BaseExposedEntityLocalizationBackfill]).
 *
 * The product's own fields are handled by [createUserData] (creating the English source data when absent), and the
 * localizable child tree — customizations, customization allowed values, product information, variation map entries,
 * variation map entry values, and free-text taxonomy attribute values — is covered by
 * [getAdditionalEntitiesToBackfill]. A non-blank [Parameters.productTokens] limits the run to those products; blank
 * covers every product. Everything is kicked off together, so the resulting version bumps arrive together from the
 * async pipeline and are de-duplicated by the catalogs versioning system.
 *
 * A blank run still goes through `createMissingDataForBackfill`, which skips the Polish description carve-out.
 */
@Singleton
@TagProductArea(ProductArea.TRANSLATIONS)
@NeverNotify
internal class MissingProductTranslationsBackfill @Inject constructor() :
    BaseExposedEntityLocalizationBackfill<DbCatalogProduct, PRODUCT, MissingProductTranslationsBackfill.Parameters>() {

    override fun validate(config: BaseBackfillConfig<Parameters>): CreateBackfillConfig {
        val invalidTokens = config.parameters.splitProductTokens().filter { it.toTokenOrNull<PRODUCT>() == null }
        require(invalidTokens.isEmpty()) { "Invalid product tokens: $invalidTokens" }
        return super.validate(config)
    }

    override fun criteria(session: ReadSession, parameters: Parameters): EntityYawnQueryBuilder<DbCatalogProduct, *> {
        val productTokens = parameters.splitProductTokens().map { it.toToken<PRODUCT>() }
        return session.createYawnCriteria(DbCatalogProductTable) { product ->
            applyIfNotEmpty(productTokens) { addIn(product.token, it) }
        }
    }

    override fun createUserData(session: WriteSession, entity: DbCatalogProduct) {
        val dbNameTranslation = DbCatalogTranslation.Companion.createUserProvided(
            session = session,
            localizableEntity = entity,
            property = DbCatalogProduct.DbLocalizedData::nameTranslation,
            text = entity.getUntranslatedName(),
            localeKey = ENGLISH,
        )

        val dbDescriptionTranslation = entity.description?.let { description ->
            DbCatalogTranslation.Companion.createUserProvided(
                session = session,
                localizableEntity = entity,
                property = DbCatalogProduct.DbLocalizedData::descriptionTranslation,
                text = description,
                localeKey = ENGLISH,
            )
        }

        val dbShortDescriptionTranslation = entity.shortDescription?.let { shortDescription ->
            DbCatalogTranslation.Companion.createUserProvided(
                session = session,
                localizableEntity = entity,
                property = DbCatalogProduct.DbLocalizedData::shortDescriptionTranslation,
                text = shortDescription,
                localeKey = ENGLISH,
            )
        }

        val dbLocalizedData = DbCatalogProduct.DbLocalizedData().apply {
            this.init(entity, ENGLISH)
            this.nameTranslation = dbNameTranslation
            this.descriptionTranslation = dbDescriptionTranslation
            this.shortDescriptionTranslation = dbShortDescriptionTranslation
        }
        session.save(dbLocalizedData)

        entity.localizedData.add(dbLocalizedData)
    }

    /** Every localizable entity hanging off the product (directly or nested), gathered via in-session navigation. */
    override fun getAdditionalEntitiesToBackfill(
        session: WriteSession,
        entity: DbCatalogProduct,
    ): List<DbMutableLocalizableEntity<*, *>> = buildList {
        for (customization in entity.getCustomizationsIncludingInactive()) {
            add(customization)
            addAll(customization.allAllowedValues)
        }
        addAll(entity.getProductInformation())

        // Explicit null-returning query (vs the throwing `product.variationMap` getter) so a product genuinely
        // without a map is skipped cleanly while real errors still surface.
        val variationMap = ProductVariationMapQueries.singleOrNullByProductToken(session, entity.token)
        if (variationMap != null) {
            for (mapEntry in variationMap.entries) {
                add(mapEntry)
                addAll(mapEntry.valueEntries)
            }
        }

        addAll(
            entity.getTaxonomyAttributeValues(includeDeleted = false)
                .filter { it.strValue != null },
        )
    }

    data class Parameters(
        @Description(
            "Optional. Leave empty to run for all products. To run for specific products only, enter their " +
                "product tokens separated by commas or spaces (e.g. p_abc,p_def or p_abc p_def)",
        )
        val productTokens: String = "",
    ) {
        fun splitProductTokens(): List<String> =
            productTokens.replace(',', ' ').replace(NO_BREAK_SPACE, ' ').splitByWhitespace().filter { it.isNotEmpty() }
    }
}
