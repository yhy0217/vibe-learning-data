package com.faire.catalogs.client.fake

import com.faire.api.ApiException.Companion.notFound
import com.faire.api.common.toValidatedToken
import com.faire.api.requireRequestNotNull
import com.faire.catalogs.brand_product_tags.findOrCreateBrandProductTag
import com.faire.catalogs.brand_product_tags.getBrandProductTagRelationEvents
import com.faire.catalogs.brand_product_tags.setBrandProductTagRelation
import com.faire.catalogs.brand_product_tags.updateBrandProductTag
import com.faire.catalogs.products.getOwningBrands
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.CatalogsRPCServiceSetProductTagsBlockingServer
import com.faire.catalogs.proto.SetProductTagsRequest
import com.faire.catalogs.proto.SetProductTagsResponse
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.common.mapToSet
import com.faire.core.event.ServiceEventFixture
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton

@Singleton
internal class FakeCatalogsRPCServiceSetProductTagsBlockingServer @Inject internal constructor(
    private val serviceEventFixture: ServiceEventFixture,
    @Named("CatalogRpcRecorder") private val requestRecorder: FakeRpcClientRequestRecorder,
) : CatalogsRPCServiceSetProductTagsBlockingServer {
    override fun SetProductTags(request: SetProductTagsRequest): SetProductTagsResponse {
        requestRecorder.recordRequestAndThrowIfSet(CatalogsRPCServiceClient::SetProductTags, request)

        val brandToken = requireRequestNotNull(request.brandToken?.toValidatedToken<BRAND>()) {
            "brandToken"
        }
        val productToken = requireRequestNotNull(request.productToken?.toValidatedToken<PRODUCT>()) {
            "productToken"
        }

        val owningBrand = serviceEventFixture.getOwningBrands(setOf(productToken))[productToken]
            ?: throw notFound(productToken)
        if (owningBrand != brandToken) {
            throw notFound(productToken)
        }

        val distinctTagNames = request.tagNames.distinct()
        val desiredTags = distinctTagNames.map { tagName ->
            serviceEventFixture.findOrCreateBrandProductTag(
                brandToken = brandToken,
                tagName = tagName,
            )
        }
        val desiredTagTokens = desiredTags.mapToSet { it.token }

        val existingRelations = serviceEventFixture.getBrandProductTagRelationEvents()
            .filter { relation -> relation.productToken == productToken && !relation.deleted }

        for (relation in existingRelations) {
            if (relation.brandProductTagToken in desiredTagTokens) {
                continue
            }
            serviceEventFixture.setBrandProductTagRelation(
                brandToken = brandToken,
                productToken = productToken,
                brandProductTagToken = relation.brandProductTagToken,
                deleted = true,
            )
            val stillUsed = serviceEventFixture.getBrandProductTagRelationEvents().any { remaining ->
                remaining.brandProductTagToken == relation.brandProductTagToken && !remaining.deleted
            }
            if (!stillUsed) {
                serviceEventFixture.updateBrandProductTag(relation.brandProductTagToken) { event ->
                    event.copy(deleted = true)
                }
            }
        }

        for (tag in desiredTags) {
            serviceEventFixture.setBrandProductTagRelation(
                brandToken = brandToken,
                productToken = productToken,
                brandProductTagToken = tag.token,
                deleted = false,
            )
        }

        return SetProductTagsResponse()
    }
}
