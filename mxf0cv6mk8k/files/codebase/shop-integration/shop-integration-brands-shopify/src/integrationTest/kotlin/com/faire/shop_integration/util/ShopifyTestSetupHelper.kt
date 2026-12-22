package com.faire.shop_integration.util

import com.faire.proto.shopify.ShopifyMetafield
import com.faire.proto.shopify.ShopifyMetafieldAccess
import com.faire.proto.shopify.ShopifyMetafieldAccess.ShopifyMetafieldStorefrontAccess.PUBLIC_READ
import com.faire.proto.shopify.ShopifyMetafieldDefinition
import com.faire.proto.shopify.ShopifyMetaobject
import com.faire.proto.shopify.ShopifyMetaobject.ShopifyMetaobjectField.ShopifyMetaobjectFieldDefinition
import com.faire.proto.shopify.ShopifyMetaobjectAccess
import com.faire.proto.shopify.ShopifyMetaobjectDefinition
import com.faire.proto.shopify.ShopifyProduct
import com.faire.shop_integration.syncpos.shopify.metafield.DbShopifyMetafield.Companion.LIST_METAOBJECT_REFERENCE
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class ShopifyTestSetupHelper @Inject internal constructor(
    private val shopifyClient: FakeShopifyClient,
) {
    fun createProductWithMetafieldAndMetaobject(): ShopifyProduct {
        return shopifyClient.addProduct(
            ShopifyProduct(
                metafields = listOf(
                    ShopifyMetafield(
                        id = 5,
                        key = "snowboard_graphic",
                        namespace = "custom",
                        value_ = "gid://shopify/Metaobject/432423423",
                        ownerResource = "PRODUCT",
                        type = LIST_METAOBJECT_REFERENCE,
                        definition = ShopifyMetafieldDefinition(
                            id = 1,
                            access = ShopifyMetafieldAccess(
                                storefront = PUBLIC_READ,
                            ),
                            key = "snowboard_graphic",
                            namespace = "custom",
                            name = "Snowboard Graphic",
                            ownerType = "PRODUCT",
                            type = LIST_METAOBJECT_REFERENCE,
                        ),
                        reference = ShopifyMetaobject(
                            id = 4324234232,
                            name = "Graphics",
                            definition = ShopifyMetaobjectDefinition(
                                id = 44,
                                name = "Graphics",
                                access = ShopifyMetaobjectAccess(
                                    storefront = ShopifyMetaobjectAccess.ShopifyMetaobjectStorefrontAccess.PUBLIC_READ,
                                ),
                            ),
                            fields = listOf(
                                ShopifyMetaobject.ShopifyMetaobjectField(
                                    key = "graphic_name",
                                    value_ = "Cool AI Art",
                                    definition = ShopifyMetaobjectFieldDefinition(
                                        key = "graphic_name",
                                        name = "Graphic Name",
                                        description = "Name of graphic",
                                    ),
                                ),
                                ShopifyMetaobject.ShopifyMetaobjectField(
                                    key = "artist",
                                    value_ = "ChatGpt-4o",
                                    definition = ShopifyMetaobjectFieldDefinition(
                                        key = "artist",
                                        name = "Arist",
                                        description = "Artist who created the graphic",
                                    ),
                                ),
                            ),
                            type = "graphic",
                        ),
                    ),
                ),
            ),
        )
    }

    fun createProductWithMetafieldAndMetaobjects(): ShopifyProduct {
        return shopifyClient.addProduct(
            ShopifyProduct(
                metafields = listOf(
                    ShopifyMetafield(
                        key = "snowboard_graphic",
                        namespace = "custom",
                        value_ = "[\"gid://shopify/Metaobject/432423423\", \"gid://shopify/Metaobject/439200034\"]",
                        ownerResource = "PRODUCT",
                        type = LIST_METAOBJECT_REFERENCE,
                        definition = ShopifyMetafieldDefinition(
                            id = 1,
                            access = ShopifyMetafieldAccess(
                                storefront = ShopifyMetafieldAccess.ShopifyMetafieldStorefrontAccess.PUBLIC_READ,
                            ),
                            key = "snowboard_graphic",
                            namespace = "custom",
                            name = "Snowboard Graphic",
                            ownerType = "PRODUCT",
                            type = LIST_METAOBJECT_REFERENCE,
                        ),
                        references = listOf(
                            ShopifyMetaobject(
                                id = 4324234232,
                                name = "Graphics",
                                definition = ShopifyMetaobjectDefinition(
                                    id = 54,
                                    name = "Graphics",
                                    access = ShopifyMetaobjectAccess(
                                        storefront = ShopifyMetaobjectAccess.ShopifyMetaobjectStorefrontAccess.PUBLIC_READ,
                                    ),
                                ),
                                fields = listOf(
                                    ShopifyMetaobject.ShopifyMetaobjectField(
                                        key = "graphic_name",
                                        value_ = "Cool AI Art",
                                        definition = ShopifyMetaobjectFieldDefinition(
                                            key = "graphic_name",
                                            name = "Graphic Name",
                                            description = "Name of graphic",
                                        ),
                                    ),
                                    ShopifyMetaobject.ShopifyMetaobjectField(
                                        key = "artist",
                                        value_ = "ChatGpt-4o",
                                        definition = ShopifyMetaobjectFieldDefinition(
                                            key = "artist",
                                            name = "Arist",
                                            description = "Artist who created the graphic",
                                        ),
                                    ),
                                ),
                                type = "graphic",
                            ),
                            ShopifyMetaobject(
                                id = 439200034,
                                name = "Binding",
                                definition = ShopifyMetaobjectDefinition(
                                    id = 44,
                                    name = "Binding",
                                    access = ShopifyMetaobjectAccess(
                                        storefront = ShopifyMetaobjectAccess.ShopifyMetaobjectStorefrontAccess.PUBLIC_READ,
                                    ),
                                ),
                                fields = listOf(
                                    ShopifyMetaobject.ShopifyMetaobjectField(
                                        key = "type",
                                        value_ = "Six-hole",
                                        definition = ShopifyMetaobjectFieldDefinition(
                                            key = "type",
                                            name = "Type",
                                            description = "Type of binding",
                                        ),
                                    ),
                                    ShopifyMetaobject.ShopifyMetaobjectField(
                                        key = "stance",
                                        value_ = "Goofy",
                                        definition = ShopifyMetaobjectFieldDefinition(
                                            key = "stance",
                                            name = "Stance",
                                            description = "Stance of the binding",
                                        ),
                                    ),
                                ),
                                type = "binding",
                            ),
                        ),
                    ),
                ),
            ),
        )
    }
}
