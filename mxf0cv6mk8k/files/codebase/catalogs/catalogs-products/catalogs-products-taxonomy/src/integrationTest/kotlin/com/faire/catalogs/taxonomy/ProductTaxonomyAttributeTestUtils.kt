package com.faire.catalogs.taxonomy

import com.faire.catalogs.persistence.DbCatalogProductTaxonomyAttributeValue
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.persistence.queries.TaxonomyAttributeValueQueries
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.data.Product
import com.faire.proto.data.ProductAttributeValueSource
import com.faire.proto.data.ProductAttributeValueSource.ADMIN_DELETE_TAG
import com.faire.proto.data.ProductAttributeValueSource.ADMIN_TAG
import com.faire.proto.data.ProductAttributeValueSource.BRAND_TAG
import com.faire.proto.data.ProductAttributeValueSource.GPT_TAG
import com.faire.proto.data.TaxonomyAttributeValue
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Function to help manage taxonomy attributes while testing
 */
@Singleton
@TagProductArea(ProductArea.PRODUCTS_API)
class ProductTaxonomyAttributeTestUtils @Inject internal constructor(
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
    private val productTaxonomyAttributeValueFactory: DbCatalogProductTaxonomyAttributeValue.Factory,
) {

    fun addBrandAttributeValuesToProduct(product: Product, attributeValues: List<TaxonomyAttributeValue>) {
        addAttributeValuesToProduct(
            product = product,
            attributeValues = attributeValues,
            source = BRAND_TAG,
        )
    }

    fun addGptAttributeValuesToProduct(product: Product, attributeValues: List<TaxonomyAttributeValue>) {
        addAttributeValuesToProduct(
            product = product,
            attributeValues = attributeValues,
            source = GPT_TAG,
        )
    }

    fun addAdminAttributeValuesToProduct(product: Product, attributeValues: List<TaxonomyAttributeValue>) {
        addAttributeValuesToProduct(
            product = product,
            attributeValues = attributeValues,
            source = ADMIN_TAG,
        )
    }

    fun getBrandAttributeValuesForProduct(product: Product): List<TaxonomyAttributeValue> {
        return getAttributesForProduct(product, BRAND_TAG)
    }

    fun getAdminAttributeValuesForProduct(product: Product): List<TaxonomyAttributeValue> {
        return getAttributesForProduct(product, ADMIN_TAG)
    }

    fun getGptAttributeValuesForProduct(product: Product): List<TaxonomyAttributeValue> {
        return getAttributesForProduct(product, GPT_TAG)
    }

    fun getAdminExcludedAttributeValuesForProduct(product: Product): List<TaxonomyAttributeValue> {
        return getAttributesForProduct(product, ADMIN_DELETE_TAG)
    }

    private fun addAttributeValuesToProduct(
        product: Product,
        attributeValues: List<TaxonomyAttributeValue>,
        source: ProductAttributeValueSource,
    ) {
        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token!!.toToken())

            for (value in attributeValues) {
                val dbTaxonomyAttributeValue = TaxonomyAttributeValueQueries.findByToken(
                    session,
                    value.token!!.toToken(),
                )

                productTaxonomyAttributeValueFactory.createConstrainedProductTaxonomyAttributeValue(
                    session = session,
                    dbTaxonomyAttributeValue = dbTaxonomyAttributeValue,
                    dbProduct = dbProduct,
                    source = source,
                )
            }
        }
    }

    private fun getAttributesForProduct(
        product: Product,
        source: ProductAttributeValueSource,
    ): List<TaxonomyAttributeValue> {
        return transactor.callPrimaryReadOnly { session ->
            getProductAttributeValues(session, product.token!!).asSequence()
                .filter { it.source == source }
                .map { wireAdapter.toWire(it.taxonomyAttributeValue!!) }
                .toList()
        }
    }

    private fun getProductAttributeValues(
        session: ReadSession,
        productToken: String,
    ): List<DbCatalogProductTaxonomyAttributeValue> {
        return ProductQueries.findByToken(session, productToken)
            .getTaxonomyAttributeValues(includeDeleted = false)
    }
}
