package com.faire.catalogs.persistence.prepack.entities

import com.faire.api.common.toValidatedToken
import com.faire.catalogs.persistence.prepack.entities.DbCatalogProductCollection
import com.faire.catalogs.persistence.queries.BrandQueries
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.CurrentUser
import com.faire.localization.LocaleKey
import com.faire.persistence.WriteSession
import com.faire.proto.data.ProductCollection
import com.faire.settings.LocalizationSetting
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

@Singleton
@TagProductArea(ProductArea.PRODUCTS)
class DbCatalogProductCollectionFactory @Inject internal constructor(
    private val settings: Settings,
    @CurrentUser private val localeKeyProvider: ActionScoped<LocaleKey>,
) {
    fun createPrepack(
        session: WriteSession,
        productCollection: ProductCollection,
    ): DbCatalogProductCollection {
        val productCollectionType = productCollection.type
        require(productCollectionType == ProductCollection.Type.PREPACK) {
            "Only prepack usages are still supported. STARTER collections have been deprecated."
        }

        val dbProductCollection = DbCatalogProductCollection(
            brandToken = requireNotNull(productCollection.brandToken?.toValidatedToken()),
            state = productCollection.state ?: ProductCollection.State.PUBLISHED,
            idempotenceToken = productCollection.idempotenceToken,
            name = productCollection.name,
            description = productCollection.description,
        )

        val dbBrand = BrandQueries.findByToken(session, dbProductCollection.brandToken)

        val localeKey = dbBrand.owner?.localeKey?.broadenToSupportedLocale(
            settings.get(LocalizationSetting.SUPPORTED_LOCALES),
        ) ?: localeKeyProvider.get()

        session.save(dbProductCollection)
        dbProductCollection.createLocalizedData(
            session = session,
            localeKey = localeKey,
        )

        return dbProductCollection
    }

    fun updatePrepack(
        session: WriteSession,
        dbProductCollection: DbCatalogProductCollection,
        productCollection: ProductCollection,
    ): DbCatalogProductCollection {
        val localeKey = dbProductCollection.brandReference?.owner?.localeKey?.broadenToSupportedLocale(
            settings.get(LocalizationSetting.SUPPORTED_LOCALES),
        ) ?: localeKeyProvider.get()
        if (productCollection.state != null) dbProductCollection.modifyState(productCollection.state!!)
        if (productCollection.name != null) {
            dbProductCollection.setName(session, productCollection.name!!, localeKey)
        }
        if (productCollection.description != null) {
            dbProductCollection.setDescription(session, productCollection.description!!, localeKey)
        }
        if (productCollection.collectionBundle != null) {
            dbProductCollection.bundle = productCollection.collectionBundle
        }
        return dbProductCollection
    }
}
