package com.faire.shop_integration.faire.brand

import com.faire.changetracking.ChangeSet
import com.faire.changetracking.MutableChangeSet
import com.faire.changetracking.MutableCollectionChangeSet
import com.faire.changetracking.changeProperty
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.common.trimToNull
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbEntityCollectionPersistor
import com.faire.persistence.WriteSession
import com.faire.proto.data.Product
import com.faire.retailers.internal_service.InternalProduct
import com.faire.retailers.internal_service.InternalProductOption
import com.faire.shop_integration.faire.brand.DbFaireBrandProductOptionVariation.ProductOptionVariation
import com.faire.shop_integration.logging.LoggerExtensions.filteredInfo
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Instant

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_SETUP)

@Singleton
internal class FaireBrandProductPersistor @Inject internal constructor(
    private val faireBrandProductFactory: DbFaireBrandProduct.Factory,
    private val faireBrandProductOptionFactory: DbFaireBrandProductOption.Factory,
    private val faireBrandProductOptionVariationFactory: DbFaireBrandProductOptionVariation.Factory,
) {
    fun save(
        session: WriteSession,
        product: InternalProduct,
        faireBrandToken: Token<BRAND>,
    ): DbFaireBrandProduct {
        val dbProduct = FaireBrandProductQueries.findByTokenOrNull(
            session = session,
            token = product.token!!.toToken(),
        ) ?: createProduct(session, product, faireBrandToken)
        return updateProduct(session, dbProduct, product)
    }

    fun saveProduct(
        session: WriteSession,
        product: Product,
    ): DbFaireBrandProduct {
        requireNotNull(product.token) { "Product token is required" }
        requireNotNull(product.brandToken) { "Brand token is required" }

        return save(
            session = session,
            product = product.toInternalProduct(),
            faireBrandToken = product.brandToken!!.toToken(),
        )
    }

    private fun createProduct(
        session: WriteSession,
        product: InternalProduct,
        faireBrandToken: Token<BRAND>,
    ): DbFaireBrandProduct {
        return faireBrandProductFactory.create(
            session = session,
            token = product.token!!.toToken(),
            brandToken = faireBrandToken,
            name = product.name!!,
            description = product.description,
            unitMultiplier = product.unitMultiplier,
            faireCreatedAt = Instant.ofEpochMilli(product.createdAt!!),
            faireUpdatedAt = Instant.ofEpochMilli(product.updatedAt!!),
        )
    }

    private fun updateProduct(
        session: WriteSession,
        dbProduct: DbFaireBrandProduct,
        product: InternalProduct,
    ): DbFaireBrandProduct {
        val productChangeSet = MutableChangeSet()

        dbProduct.faire_updated_at = Instant.ofEpochMilli(product.updatedAt!!)

        productChangeSet += changeProperty(dbProduct::name, product.name!!)
        productChangeSet += changeProperty(dbProduct::display_image_url, product.images.firstOrNull()?.url)
        productChangeSet += changeProperty(dbProduct::lifecycle_state2, product.lifecycleState!!)
        productChangeSet += changeProperty(dbProduct::description, product.description)
        productChangeSet += changeProperty(dbProduct::unitMultiplier, product.unitMultiplier)

        session.save(dbProduct)

        val existingOptions = dbProduct.options.associateBy { it.token }
        val productVariationsOrderMap = ProductOptionVariationsResolver.resolveOrderByName(product.options)

        val optionsCollectionChangeSet = MutableCollectionChangeSet.create<Token<TokenType.PRODUCT_OPTION>>()
        for (productOption in product.options) {
            val dbExistingOption = existingOptions[productOption.token!!.toToken()]
            val dbProductOption = dbExistingOption ?: faireBrandProductOptionFactory.create(
                session = session,
                dbFaireBrandProduct = dbProduct,
                token = productOption.token!!.toToken(),
                name = productOption.name!!,
                faireCreatedAt = Instant.ofEpochMilli(productOption.createdAt!!),
                faireUpdatedAt = Instant.ofEpochMilli(productOption.updatedAt!!),
            )
            val optionChangeSet = updateFaireBrandProductOption(
                session,
                dbProductOption,
                productOption,
                productVariationsOrderMap,
                dbProduct.brand_token,
            )

            if (dbExistingOption == null) {
                optionsCollectionChangeSet.trackAddedItem(dbProductOption.token)
            } else {
                optionsCollectionChangeSet.trackUpdatedItem(dbProductOption.token, optionChangeSet)
            }

            dbProduct.options.add(dbProductOption)
        }

        productChangeSet += optionsCollectionChangeSet.toChangeSet(DbFaireBrandProduct::options)

        return dbProduct
    }

    private fun updateFaireBrandProductOption(
        session: WriteSession,
        dbFaireBrandProductOption: DbFaireBrandProductOption,
        productOption: InternalProductOption,
        productVariationsOrderMap: Map<String, Int>,
        brandToken: Token<BRAND>,
    ): ChangeSet {
        val optionChangeSet = MutableChangeSet()

        dbFaireBrandProductOption.display_image_url = productOption.images.firstOrNull()?.url
        dbFaireBrandProductOption.faire_updated_at = Instant.ofEpochMilli(productOption.updatedAt!!)
        optionChangeSet += dbFaireBrandProductOption.updateName(productOption.name!!)
        optionChangeSet += changeProperty(dbFaireBrandProductOption::lifecycle_state2, productOption.lifecycleState!!)
        optionChangeSet += changeProperty(dbFaireBrandProductOption::sku, productOption.sku?.trimToNull())

        optionChangeSet += updateProductOptionVariations(
            session = session,
            dbFaireBrandProductOption = dbFaireBrandProductOption,
            productOption = productOption,
            productVariationsOrderMap = productVariationsOrderMap,
            brandToken = brandToken,
        )

        return optionChangeSet
    }

    private fun updateProductOptionVariations(
        session: WriteSession,
        dbFaireBrandProductOption: DbFaireBrandProductOption,
        productOption: InternalProductOption,
        productVariationsOrderMap: Map<String, Int>,
        brandToken: Token<BRAND>,
    ): ChangeSet {
        logger.filteredInfo(brandToken) { "Updating product option variations for $productOption" }

        val variationsChangeSet = MutableCollectionChangeSet.create<ProductOptionVariation.UniqueKey>()

        val optionVariations = ProductOptionVariationsResolver.resolveVariations(
            variations = productOption.variations,
            orderByName = productVariationsOrderMap,
        )

        DbEntityCollectionPersistor.updateByUniqueIdentifiers(
            currentDbEntities = dbFaireBrandProductOption.variations,
            createsAndUpdates = optionVariations,
            getUniqueIdentifierFromInput = { Pair(it.name, it.value) },
            getUniqueIdentifierFromDbEntity = { Pair(it.name, it.value) },
            preCreateDbEntities = { session.flush() },
            createDbEntity = { optionVariation ->
                faireBrandProductOptionVariationFactory.create(session, dbFaireBrandProductOption, optionVariation)
                variationsChangeSet.trackAddedItem(optionVariation.toUniqueKey())
            },
            deleteDbEntity = { dbOptionVariation ->
                session.delete(dbOptionVariation)
                logger.info(
                    "Deleted variation ${dbOptionVariation.asDataClass()} for product option" +
                        "${dbFaireBrandProductOption.token}",
                )

                variationsChangeSet.trackRemovedItem(dbOptionVariation.asDataClass().toUniqueKey())
            },
            updateDbEntity = { dbOptionVariation, optionVariation ->
                val variationChangeSet = MutableChangeSet()
                variationChangeSet += changeProperty(
                    dbOptionVariation::productVariationOrder,
                    optionVariation.productVariationOrder,
                )
                session.update(dbOptionVariation)
                variationsChangeSet.trackUpdatedItem(optionVariation.toUniqueKey(), variationChangeSet)
            },
        )

        return variationsChangeSet.toChangeSet(DbPosProductOption::variations)
    }
}
