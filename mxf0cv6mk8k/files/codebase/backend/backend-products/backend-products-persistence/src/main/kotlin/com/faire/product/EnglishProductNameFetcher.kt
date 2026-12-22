package com.faire.product

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.nullIfEmpty
import com.faire.core.cache.DynamoLocalizableWireAdapter
import com.faire.core.localization.DynamoLocalizedFieldFetcher
import com.faire.localization.LocaleKey
import com.faire.persistence.ReadSession
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.Hibernate

@Singleton
class EnglishProductNameFetcher @Inject internal constructor(
    private val dynamoLocalizedFieldFetcher: DynamoLocalizedFieldFetcher,
    private val dynamoLocalizableWireAdapterFactory: DynamoLocalizableWireAdapter.Factory,
) {
    fun fetchProductName(session: ReadSession, product: DbBackendProduct): String {
        return fetchProductNames(session, listOf(product)).getValue(product.token)
    }

    fun fetchProductNames(
        session: ReadSession,
        products: Collection<DbBackendProduct>,
    ): Map<Token<PRODUCT>, String> {
        val uniqueProducts = products.distinctBy { it.token }
            .map { Hibernate.unproxy(it, DbBackendProduct::class.java) }
        val dynamoNamesByToken = dynamoLocalizedFieldFetcher.fetchLocalizedFieldsFromDynamo(
            entities = uniqueProducts,
            sourceProperty = DbBackendProduct::name,
            localeKey = LocaleKey.ENGLISH,
        )
        return uniqueProducts.associate { product ->
            product.token to (
                dynamoNamesByToken[product.token]?.nullIfEmpty()
                    ?: product.getNameForLocale(LocaleKey.ENGLISH)
                )
        }
    }

    fun fetchProductOptionName(session: ReadSession, productOption: DbBackendProductOption): String? {
        return fetchProductOptionNames(session, listOf(productOption)).getValue(productOption.token)
    }

    fun fetchProductOptionNames(
        session: ReadSession,
        productOptions: Collection<DbBackendProductOption>,
    ): Map<Token<PRODUCT_OPTION>, String?> {
        val uniqueOptions = productOptions.distinctBy { it.token }
        val localizedOptions = dynamoLocalizableWireAdapterFactory.create(LocaleKey.ENGLISH).toWire(uniqueOptions)
        return uniqueOptions.zip(localizedOptions).associate { (productOption, localizedOption) ->
            productOption.token to localizedOption.displayName?.nullIfEmpty()
        }
    }
}
