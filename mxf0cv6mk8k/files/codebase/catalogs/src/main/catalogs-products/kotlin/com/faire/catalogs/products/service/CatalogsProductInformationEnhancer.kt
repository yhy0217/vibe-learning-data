package com.faire.catalogs.products.service

import com.faire.api.ApiException.Companion.notFound
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.localization.TranslationSource
import com.faire.persistence.ReadSession
import com.faire.product.ProductInformationEnhancer
import com.faire.proto.data.Product
import com.faire.proto.data.TranslationOverride
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CatalogsProductInformationEnhancer @Inject constructor() : ProductInformationEnhancer {
    override fun enhanceProductWithTranslationOverrides(
        session: ReadSession,
        product: Product,
    ): Product {
        val productToken = Token.valueOf<PRODUCT>(product.token!!)
        val localizedData = ProductQueries.findLocalizedDataByToken(session, productToken)
        if (localizedData.isEmpty() && !ProductQueries.existsWithToken(session, productToken)) {
            throw notFound(productToken)
        }

        val translationOverrides = localizedData.flatMap { dbLocalizedData ->
            buildList {
                if (dbLocalizedData.nameTranslation.source == TranslationSource.OVERRIDE) {
                    add(
                        TranslationOverride(
                            fieldName = Product.TranslatableField.NAME.name,
                            fieldValue = dbLocalizedData.nameTranslation.text,
                            locale = dbLocalizedData.localeKey.toProto(),
                        ),
                    )
                }
                if (dbLocalizedData.descriptionTranslation?.source == TranslationSource.OVERRIDE) {
                    add(
                        TranslationOverride(
                            fieldName = Product.TranslatableField.DESCRIPTION.name,
                            fieldValue = dbLocalizedData.descriptionTranslation!!.text,
                            locale = dbLocalizedData.localeKey.toProto(),
                        ),
                    )
                }
                if (dbLocalizedData.shortDescriptionTranslation?.source == TranslationSource.OVERRIDE) {
                    add(
                        TranslationOverride(
                            fieldName = Product.TranslatableField.SHORT_DESCRIPTION.name,
                            fieldValue = dbLocalizedData.shortDescriptionTranslation!!.text,
                            locale = dbLocalizedData.localeKey.toProto(),
                        ),
                    )
                }
            }
        }

        return product.copy(translationOverrides = translationOverrides)
    }
}
