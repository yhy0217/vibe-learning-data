package com.faire.catalogs.products.backfill

import com.faire.backfila.client.MovedFrom
import com.faire.catalogs.persistence.entities.DbCatalogProductVariationMapEntry
import com.faire.catalogs.persistence.entities.DbCatalogProductVariationMapEntryTable
import com.faire.core.common.NeverNotify
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.translator.client.backfill.BaseLocalizationBackfill
import jakarta.inject.Inject
import jakarta.inject.Singleton

@MovedFrom("com.faire.catalogs.products.CatalogsMissingProductVariationMapEntryTranslationsBackfill")
@Singleton
@TagProductArea(ProductArea.TRANSLATIONS)
@NeverNotify
internal class CatalogsMissingProductVariationMapEntryTranslationsBackfill @Inject constructor() :
    BaseLocalizationBackfill<DbCatalogProductVariationMapEntry>() {
    /**
     * BaseLocalizationBackfill will fill in missing locales for any products that are missing translations
     */
    override fun criteria(session: ReadSession) =
        session.createYawnCriteria<DbCatalogProductVariationMapEntry, _>(DbCatalogProductVariationMapEntryTable)

    override fun createUserData(session: WriteSession, entity: DbCatalogProductVariationMapEntry): Unit = Unit
}
