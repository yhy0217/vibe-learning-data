package com.faire.shop_integration.syncpos.shopify.metafield

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.callPrimaryReadOnlyWithoutIndexChecking
import com.google.gson.Gson
import com.google.inject.Module
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.isEqualToAsJson
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.FAIRESYNC)
internal class DbShopifyMetaobjectFactoryTest {
    @MiskTestModule
    val module: Module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifyMetafieldFactory: DbShopifyMetafield.Factory

    @Inject
    private lateinit var shopifyShopMetafieldDefinitionFactory: DbShopifyShopMetafieldDefinition.Factory

    @Inject
    private lateinit var shopifyMetaobjectFactory: DbShopifyMetaobject.Factory

    @Inject
    private lateinit var posLinkFactory: DbPosLink.Factory

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var gson: Gson

    @Test
    fun `can create DbShopifyMetaobject with json fields`() {
        val fieldsMap = mapOf<String, String>(
            "artist" to "Jackson Pollock",
            "paint_material" to "Acrylic",
        )
        val fieldsJson = gson.toJson(fieldsMap)

        transactor.callPrimary { session ->
            val posLink = posLinkFactory.create(session, RetailerPosType.SHOPIFY, null)
            val shopifyMetafieldDefinition = shopifyShopMetafieldDefinitionFactory.create(
                session = session,
                dbPosLink = posLink,
                metafieldDefinitionGid = "gid://shopify/MetafieldDefinition/12399012399",
                namespace = "custom",
                key = "snowboard_graphic",
                name = "Snowboard Graphic",
                ownerType = ShopifyMetafieldOwnerType.PRODUCT,
                type = "metaobject_reference",
                visibleInStorefront = true,
            )
            val shopifyMetafield = shopifyMetafieldFactory.create(
                session = session,
                externalId = "9094390240",
                dbPosLink = posLink,
                dbShopifyMetafieldDefinition = shopifyMetafieldDefinition,
                jsonValue = "gid://shopify/Metaobject/86927432423",
                ownerExternalId = "8449432432432",
                deleted = false,
            )

            val shopifyMetaobjectDefinition = DbShopifyMetaobjectDefinition.Factory.create(
                session = session,
                externalId = "48903248",
                dbPosLink = posLink,
                name = "Snowboard Graphic",
                visibleInStorefront = false,
            )

            shopifyMetaobjectFactory.create(
                session = session,
                externalId = "45349439249",
                posLink = posLink,
                shopifyMetaobjectDefinition = shopifyMetaobjectDefinition,
                shopifyMetafield = shopifyMetafield,
                name = "Splatter Art",
                fields = fieldsJson,
            )
        }

        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            val shopifyMetafield = session.createYawnCriteria(DbShopifyMetafieldTable).uniqueResult()!!

            // We created a metaobject and it is associated with the metafield correctly
            val metaobject = shopifyMetafield.metaobjects.single()

            assertThat(metaobject.fields).isEqualToAsJson(fieldsJson)
        }
    }
}
