package com.faire.shop_integration.faire.brand

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.settings.Settings
import com.faire.shop_integration.CoreShopIntegrationSetting.SHOPIFY_SALES_CHANNEL_BASE_URL
import com.faire.shop_integration.syncpos.PosCredentials
import com.faire.shop_integration.syncpos.shopify.client.ShopifyGraphQLClient
import com.graphql.client.shopify.generated.GetPublications
import jakarta.inject.Inject
import jakarta.inject.Singleton
import com.graphql.client.shopify.generated.getpublications.AppCatalog as GetPublicationsGraphQLAppCatalog
import com.graphql.client.shopify.generated.getpublications.Publication as GetPublicationsGraphQLPublication

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_DATA_REPLICATION)
internal class FaireSalesChannelPublicationProvider @Inject internal constructor(
    private val shopifyGraphQLClient: ShopifyGraphQLClient,
    private val settings: Settings,
) {
    fun get(credentials: PosCredentials): GetPublicationsGraphQLPublication? {
        val publicationHandleName = settings.get(SHOPIFY_SALES_CHANNEL_BASE_URL).split('/').lastOrNull()

        val publicationsResponse = shopifyGraphQLClient.execute(
            posCredentials = credentials,
            query = GetPublications(),
        )

        return publicationsResponse.publications.nodes
            .filter { it.catalog is GetPublicationsGraphQLAppCatalog }
            .singleOrNull {
                (it.catalog as GetPublicationsGraphQLAppCatalog).apps.nodes.singleOrNull()?.handle == publicationHandleName
            }
    }
}
