package com.faire.shop_integration.syncpos.shopify.metafield

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.shop_integration.syncpos.PosLinkScoping
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.PosLinkQueries
import com.faire.shop_integration.syncpos.shopify.client.ShopifyGraphQLClient
import com.faire.shop_integration.util.ShopifyTestSetupHelper
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import com.graphql.client.shopify.generated.GetProductMetafieldsWithMetaobjects
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import com.graphql.client.shopify.generated.getproductmetafieldswithmetaobjects.Metaobject as GetProductMetafieldsWithMetaobjectsGraphQLMetaobject

@MiskTest(startService = true)
@TagProductArea(ProductArea.FAIRESYNC)
internal class FakeShopifyClientGetMetafieldsWithMetaobjectsTest {

    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifyGraphQLClient: ShopifyGraphQLClient

    @Inject
    private lateinit var posLinkScoping: PosLinkScoping

    @Inject
    private lateinit var shopifyTestSetupHelper: ShopifyTestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var posLinkToken: Token<RETAILER_POS_LINK>
    private lateinit var posLinkId: Id<DbPosLink>

    @BeforeEach
    fun setup() {
        setupSalesChannelBrand()
    }

    @Test
    fun `graphQL client returns metafields with metaobjects`() {
        // Create a product in Shopify with metafields and metaobjects
        val expectedProduct = shopifyTestSetupHelper.createProductWithMetafieldAndMetaobjects()
        val expectedMetafield = expectedProduct.metafields.single()
        val expectedMetaobjects =
            expectedMetafield.references.associateBy { it.id.toString() } // externalId -> metaobject

        // Query Fake Shopify for the produc
        val query = GetProductMetafieldsWithMetaobjects(
            variables = GetProductMetafieldsWithMetaobjects.Variables(
                numProducts = 10,
                numMetafields = 10,
                numMetaobjects = 10,
                query = null,
                endCursor = null,
            ),
        )
        val queryResult = posLinkScoping.inTokenScopedContext(posLinkToken, false) {
            shopifyGraphQLClient.execute(posLinkScoping.posCredentials, query)
        }
        val retrievedProduct = queryResult.products.nodes.single()
        val retrievedMetafield = retrievedProduct.metafields.edges.single().node
        val retrievedMetaobjects =
            retrievedMetafield.references!!.edges.map { it.node as GetProductMetafieldsWithMetaobjectsGraphQLMetaobject }

        // Assert the retrieved metafield and metaobjects match the expected values
        assertThat(retrievedMetafield.value).isEqualTo("[\"gid://shopify/Metaobject/432423423\", \"gid://shopify/Metaobject/439200034\"]")
        assertThat(retrievedMetaobjects).hasSize(2)
        assertThat(retrievedMetaobjects).allSatisfy { retrievedMetaobject ->
            val expectedMetaobject = expectedMetaobjects.getValue(retrievedMetaobject.id)
            assertThat(retrievedMetaobject.type).isEqualTo(expectedMetaobject.type)
            assertThat(retrievedMetaobject.displayName).isEqualTo(expectedMetaobject.name)

            // check the metaobject fields
            assertThat(retrievedMetaobject.fields).hasSize(2)
            expectedMetaobject.fields.forEach { field ->
                val retrievedField = retrievedMetaobject.fields.single { it.key == field.key }
                assertThat(retrievedField.value).isEqualTo(field.value_)

                // check the metaobject field definition
                assertThat(retrievedField.definition.name).isEqualTo(field.definition!!.name)
                assertThat(retrievedField.definition.description).isEqualTo(field.definition!!.description)
                assertThat(retrievedField.definition.key).isEqualTo(field.definition!!.key)
            }

            // check the metaobject definition
            assertThat(retrievedMetaobject.definition.name).isEqualTo(expectedMetaobject.definition!!.name)
            assertThat(retrievedMetaobject.definition.access.storefront.name)
                .isEqualTo(expectedMetaobject.definition!!.access!!.storefront!!.name)
        }
    }

    private fun setupSalesChannelBrand() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        posLinkToken = brandsPosTester.posLinkToken!!

        transactor.callPrimaryReadOnly { session ->
            val dbPosLink = PosLinkQueries.findByToken(session, posLinkToken)
            posLinkId = dbPosLink.id
        }
    }
}
