package com.faire.product_detail_page.producers

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionData
import com.faire.pdp.information_sections.ProductInformationSectionsProvider
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.ProductPageResponse.PdpProduct.Details.ProductInformationSectionGroup
import com.faire.proto.data.ProductTaxonomyAttributeValues
import com.faire.proto.data.TaxonomyAttribute
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Produces the grouped product-information sections shown under the PDP details area.
 *
 * `retailerCountry` is deliberately unqualified: producers match an input on its qualifier as well as its type, and
 * [RetailerCountryProducer] is the only node in this graph emitting `Country?`, so a qualifier here would only add a
 * binding to keep in step. Same as [DimensionsAndWeightInfoSectionProducer] and [ProductDisclaimersProducer].
 */
@Singleton
internal class ProductInformationSectionGroupsProducer @Inject constructor(
    private val actionScopedRequestInformationProvider: ActionScopedOptional<RequestInformation>,
    private val productInformationSectionsProvider: ProductInformationSectionsProvider,
) : Producer {
    @Produces
    fun produces(
        productData: EnhancedProductProducer.EnhancedProductData,
        attributeValues: List<ProductTaxonomyAttributeValues>,
        retailerCountry: Country?,
        sessionData: SessionData,
        taxonomyAttributes: Map<Token<TAXONOMY_ATTRIBUTE>, TaxonomyAttribute>,
    ): List<ProductInformationSectionGroup> {
        return productInformationSectionsProvider.getProductInformationSectionGroups(
            product = productData.product.copy(attributeValues = attributeValues),
            userTranslatedProductDescription = productData.capitalizedProductDescription,
            madeInCountry = productData.madeIn,
            retailerCountry = retailerCountry,
            isMobileApp = actionScopedRequestInformationProvider.getIfInScope()?.isMobileApp == true,
            sessionData = sessionData,
            taxonomyAttributes = taxonomyAttributes,
        )
    }
}
