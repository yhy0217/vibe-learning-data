package com.faire.catalogs.persistence.entities

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProduct.DbLocalizedData
import com.faire.catalogs.persistence.entities.DbCatalogProductVariationMap
import com.faire.catalogs.persistence.queries.BrandQueries
import com.faire.catalogs.persistence.translations.entities.DbCatalogTranslation
import com.faire.catalogs.products.validation.service.ValidatedProductCreate
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableStringIdentifier
import com.faire.localization.Translation
import com.faire.persistence.WriteSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@Suppress(
    // not an entity
    "EntityClassMustHaveVersionOrBeImmutable",
    "TypesPrefixedWithDbMustInheritFromDbEntity",
)
class DbCatalogProductFactory @Inject internal constructor() {
    fun create(
        session: WriteSession,
        brandToken: Token<BRAND>,
        dbVariationMap: DbCatalogProductVariationMap,
        productToken: Token<PRODUCT>,
        product: ValidatedProductCreate,
        localeKey: LocaleKey,
    ): DbCatalogProduct {
        val dbProduct = DbCatalogProduct(
            token = productToken,
            brand = BrandQueries.findByToken(session, brandToken),
            name = product.data.name!!,
            idempotenceToken = product.data.idempotenceToken,
            dbProductVariationMap = dbVariationMap,
        )

        dbProduct.nameLocalizableStringId = LocalizableStringIdentifier.generate()
        dbProduct.descriptionLocalizableStringId = LocalizableStringIdentifier.generate()
        dbProduct.shortDescriptionLocalizableStringId = LocalizableStringIdentifier.generate()

        session.save(dbProduct)

        val dbNameTranslation = DbCatalogTranslation.createForEntity(
            session = session,
            localizableEntityKlass = DbCatalogProduct::class,
            localizableEntityToken = productToken,
            property = DbLocalizedData::nameTranslation,
            localeKey = localeKey,
            translation = Translation.userProvided(product.data.name),
        )

        val dbLocalizedData = DbLocalizedData(
            product = dbProduct,
            nameTranslation = dbNameTranslation,
            localeKey = localeKey,
        )
        session.save(dbLocalizedData)

        dbProduct.localizedData.add(dbLocalizedData)

        return dbProduct
    }
}
