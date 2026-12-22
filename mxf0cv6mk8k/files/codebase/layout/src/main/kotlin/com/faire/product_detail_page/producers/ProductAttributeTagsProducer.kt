package com.faire.product_detail_page.producers

import com.faire.common.stripAccents
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.product_detail_page.producers.qualifiers.IsFoodAndBeverageProduct
import com.faire.proto.data.ProductTaxonomyAttributeValues
import com.faire.proto.data.ProductsResponse.ProductAttributeTag
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Attribute values arrive as a producer input rather than being read off the product: see
 * [ProductTaxonomyAttributeValuesProducer] for why Layout cannot use `Product.attributeValues`. As a result this
 * producer needs no product input at all, unlike the monolith's.
 *
 * The pill predicate is `attribute?.displayAsPill == true` where the monolith writes
 * `attribute!!.displayAsPill!!`. This is behaviourally identical on Layout's data and strictly safer:
 * `LayoutLocalizedTaxonomyFetcher.fetchProductTaxonomyAttributeValues` drops rows whose taxonomy attribute did not
 * resolve, and the layout replica stores `displayAsPill` as a non-null `Boolean`, so neither value is ever null in
 * practice. Keeping the `!!` would turn any future relaxation of either guarantee into a request-killing NPE for the
 * sake of a field that only decides whether a pill renders.
 */
@Singleton
@RunOnRequestThread
internal class ProductAttributeTagsProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        attributeValues: List<ProductTaxonomyAttributeValues>,
        @IsFoodAndBeverageProduct isFoodAndBeverage: Boolean,
    ): List<ProductAttributeTag> {
        if (!isFoodAndBeverage) return listOf()

        val attributeTags = attributeValues.asSequence()
            .filter { it.attribute?.displayAsPill == true }
            .flatMap { productAttributeValues -> productAttributeValues.values.mapNotNull { it.value_ } }
            .map { ProductAttributeTag(displayName = it) }
            .toList()

        // We only want to sort the attributes that don't start with numbers in alphabetic order
        // We don't sort numbers because an alphabetic sort often puts things out of order
        //  (ie. 1 month , 2 months, 12 months)
        return if (attributeTags.any { it.displayName?.isNotEmpty() == true && it.displayName!![0].isDigit() }) {
            attributeTags
        } else {
            attributeTags.sortedBy { it.displayName?.stripAccents() }
        }
    }
}
