package com.faire.catalogs.client.fake

import com.faire.api.common.toValidatedToken
import com.faire.catalogs.client.fake.taxonomy.TaxonomyAttributeValueProvider
import com.faire.catalogs.products.singleProductOrNull
import com.faire.catalogs.products.taxonomy.createProductTaxonomyAttributeValue
import com.faire.catalogs.products.taxonomy.getProductTaxonomyAttributeValueForProduct
import com.faire.catalogs.products.taxonomy.updateProductTaxonomyAttributeValue
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.CatalogsRPCServiceUpdateProductTaxonomyAttributeValuesBlockingServer
import com.faire.catalogs.proto.UpdateProductTaxonomyAttributeValuesRequest
import com.faire.catalogs.proto.UpdateProductTaxonomyAttributeValuesResponse
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE_VALUE
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.common.mapNotNullToSet
import com.faire.common.mapToSet
import com.faire.core.event.ServiceEventFixture
import com.faire.proto.data.ProductAttributeValueSource
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton

/**
 * Fake implementation of UpdateProductTaxonomyAttributeValues RPC for tests.
 * Updates product taxonomy attribute values in the ServiceEventFixture.
 */
@Singleton
internal class FakeCatalogsRPCServiceUpdateProductTaxonomyAttributeValuesBlockingServer @Inject constructor(
    private val serviceEventFixture: ServiceEventFixture,
    @Named("CatalogRpcRecorder") private val requestRecorder: FakeRpcClientRequestRecorder,
    private val taxonomyAttributeValueProvider: TaxonomyAttributeValueProvider,
) : CatalogsRPCServiceUpdateProductTaxonomyAttributeValuesBlockingServer {

    override fun UpdateProductTaxonomyAttributeValues(
        request: UpdateProductTaxonomyAttributeValuesRequest,
    ): UpdateProductTaxonomyAttributeValuesResponse {
        requestRecorder.recordRequestAndThrowIfSet(
            CatalogsRPCServiceClient::UpdateProductTaxonomyAttributeValues,
            request,
        )

        val productToken = request.productToken!!.toValidatedToken<PRODUCT>()
        val attributeValueTokens = request.attributeValueTokens.mapToSet { it.toValidatedToken<TAXONOMY_ATTRIBUTE_VALUE>() }
        val source = request.source ?: ProductAttributeValueSource.BRAND_TAG

        // Get product's brand token
        val productEvent = serviceEventFixture.singleProductOrNull(productToken)
            ?: error("Product $productToken not found")
        val brandToken = productEvent.brandToken

        // Build a map of attribute value token -> attribute token by querying taxonomy data
        val taxonomyAttributeValueEvents = taxonomyAttributeValueProvider.getAllTaxonomyAttributeValues()

        // Get current product taxonomy attribute values for this product and source
        val currentProductAttributeValues = serviceEventFixture.getProductTaxonomyAttributeValueForProduct(productToken)
            .filter { it.source == source && !it.deleted && it.taxonomyAttributeValueToken != null }

        // Build a set of attribute tokens that are being updated
        val attributeTokensBeingUpdated = attributeValueTokens.mapNotNullToSet { valueToken ->
            taxonomyAttributeValueEvents[valueToken]?.taxonomyAttributeToken
        }

        // Mark existing values as deleted if they belong to attributes being updated
        // and are not in the new set of values
        for (currentValue in currentProductAttributeValues) {
            val valueToken = currentValue.taxonomyAttributeValueToken!!
            val attrToken = currentValue.taxonomyAttributeToken

            // If this attribute is being updated and this specific value is not in the new set, delete it
            if (attrToken in attributeTokensBeingUpdated && valueToken !in attributeValueTokens) {
                serviceEventFixture.updateProductTaxonomyAttributeValue(
                    productToken = productToken,
                    taxonomyAttributeToken = attrToken,
                    taxonomyAttributeValueToken = valueToken,
                ) { it.copy(deleted = true) }
            }
        }

        // Create or restore attribute values
        val allProductAttributeValues = serviceEventFixture.getProductTaxonomyAttributeValueForProduct(productToken)

        for (valueToken in attributeValueTokens) {
            val taxonomyValue = taxonomyAttributeValueEvents[valueToken]
                ?: error("Taxonomy attribute value $valueToken not found")
            val attributeToken = taxonomyValue.taxonomyAttributeToken

            // Check if this value already exists (possibly deleted)
            val existingValue = allProductAttributeValues.firstOrNull {
                it.taxonomyAttributeValueToken == valueToken && it.source == source
            }

            when {
                existingValue != null && existingValue.deleted -> {
                    // Restore deleted value
                    serviceEventFixture.updateProductTaxonomyAttributeValue(
                        productToken = productToken,
                        taxonomyAttributeToken = attributeToken,
                        taxonomyAttributeValueToken = valueToken,
                    ) { it.copy(deleted = false) }
                }
                existingValue == null -> {
                    // Create new value
                    serviceEventFixture.createProductTaxonomyAttributeValue(
                        productToken = productToken,
                        brandToken = brandToken,
                        taxonomyAttributeToken = attributeToken,
                        taxonomyAttributeValueToken = valueToken,
                        source = source,
                    )
                }
                // else: value already exists and is not deleted, no-op
            }
        }

        return UpdateProductTaxonomyAttributeValuesResponse()
    }
}
