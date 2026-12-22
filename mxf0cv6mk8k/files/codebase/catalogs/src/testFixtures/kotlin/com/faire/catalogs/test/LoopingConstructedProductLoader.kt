package com.faire.catalogs.test

import com.faire.catalogs.client.RequestProtosConversionExtensions.toMinimalProductProto
import com.faire.catalogs.client.fake.hydrateAttributeValues
import com.faire.catalogs.client.fake.taxonomy.TaxonomyAttributeValueProvider
import com.faire.catalogs.products.getProductCustomizationsByProduct
import com.faire.catalogs.products.getProductOptionsByProduct
import com.faire.catalogs.products.singleProductOrNull
import com.faire.catalogs.products.singleVariationMap
import com.faire.catalogs.products.taxonomy.getProductTaxonomyAttributeValueForProduct
import com.faire.catalogs.test.toProductCustomization
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.event.ServiceEventFixture
import com.faire.core.time.Clock
import com.faire.proto.data.Product
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class LoopingConstructedProductLoader @Inject internal constructor(
    private val serviceEventFixture: ServiceEventFixture,
    private val clock: Clock,
    private val taxonomyAttributeValueProvider: TaxonomyAttributeValueProvider,
) : ReplicationBasedProductBuilder.ConstructedProductLoader {
    override fun loadProduct(productToken: Token<TokenType.PRODUCT>): Product {
        val productEvent = serviceEventFixture.singleProductOrNull(productToken)!!
        val variationMapEvent = serviceEventFixture.singleVariationMap(productEvent.token)
        val optionEvents = serviceEventFixture.getProductOptionsByProduct(productEvent.token)
        val customizations = serviceEventFixture.getProductCustomizationsByProduct(productEvent.token)
            .map { it.toProductCustomization() }
        val attributeValues = hydrateAttributeValues(
            events = serviceEventFixture.getProductTaxonomyAttributeValueForProduct(productEvent.token),
            taxonomyAttributeValueProvider = taxonomyAttributeValueProvider,
        )
        return productEvent.toMinimalProductProto(
            now = clock.currentDateTime(),
            options = optionEvents,
            variationMap = variationMapEvent,
            customizations = customizations,
            attributeValues = attributeValues,
        )
    }
}
