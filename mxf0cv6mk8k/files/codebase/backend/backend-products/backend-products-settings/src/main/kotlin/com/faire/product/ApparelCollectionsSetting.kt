// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.proto.ProductArea
import com.faire.settings.definitions.ConfigurationSetting
import com.faire.settings.definitions.SettingIdentifierType
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.BRAND_WEB
import com.faire.settings.definitions.SettingsFrameworkMetadata.SettingValueVisibility.PUBLIC
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition

object ApparelCollectionsSetting : ObjectSettingsCollectionDefinition(ProductArea.APPAREL_COLLECTIONS) {
    val APPAREL_COLLECTIONS_MAX_PUBLISHED_COLLECTIONS: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Configuration that stores the max number of published Apparel Collections a brand can have",
        defaultValue = 30,
        exposeToPages = exposeToPages(PUBLIC, BRAND_WEB),
    )

    val APPAREL_COLLECTION_SPOTLIGHT_EMAIL_MAX_RETAILERS_PER_BRAND: ConfigurationSetting<Long, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = """
        |Configuration to store the max number of retailers that will receive an apparel collection alert
        | for a given brand
        |
        """.trimMargin(),
        defaultValue = 100L,
    )

    val MIN_PRODUCTS_IN_PRODUCT_BASED_COLLECTION: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Configuration that stores the minimum number of products in the product based collections carousel",
        defaultValue = 8,
    )

    val ALLOW_LIST_BRANDS_PRODUCT_BASED_COLLECTION_CAROUSEL: ConfigurationSetting<Set<Token<BRAND>>, Unit>
        by configuration(
            identifierType = SettingIdentifierType.NoIdentifier,
            docs = """
        Configuration setting Used to receive allow list brands, and add them into carousels if they are under the
        minimum limit.
            """.trimIndent(),
            defaultValue = setOf(),
        )

    val PICK_BEST_BRAND_WITH_NEW_COLLECTION_FOR_RETAILER_MAP_SIZE: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = """
        Maximum size a notifiableBrandMap can be in order to enter the batched job queue. It has an upper bound 
        to make sure we send a reasonable amount of tokens per job as the payload size is limited when publishing jobs
        """.trimIndent(),
        defaultValue = 100,
    )

    val FIND_BRANDS_WITH_NEW_COLLECTIONS_BATCH_SIZE: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = """
        This setting controls the batch size in BrandsWithNewProductBasedCollectionCache#findBrandsWithNewCollections,
        for both the new collections query and the product orderability counts lookups.
        """.trimIndent(),
        defaultValue = 400,
    )

    val BRAND_SPOTLIGHT_PRIOR_NOTIFICATION_CHUNK_SIZE: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = """
        This setting controls the chunk size for the retailers in 
        BrandSpotlightPriorNotifications#fetchPriorNotifications
        """.trimIndent(),
        defaultValue = 250,
    )
}
