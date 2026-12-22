package com.faire.shop_integration.syncpos.shopify.metafield

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.common.fromJsonSafe
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.proto.shopify.ShopifyMetaobject
import com.faire.proto.shopify.ShopifyMetaobject.ShopifyMetaobjectField.ShopifyMetaobjectFieldDefinition
import com.faire.proto.shopify.ShopifyMetaobjectAccess
import com.faire.proto.shopify.ShopifyMetaobjectAccess.ShopifyMetaobjectStorefrontAccess.PUBLIC_READ
import com.faire.proto.shopify.ShopifyMetaobjectDefinition
import com.faire.proto.shopify.ShopifyProduct
import com.faire.shop_integration.syncpos.PosLinkScoping
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.PosLinkQueries
import com.faire.shop_integration.syncpos.shopify.client.ShopifyGraphQLClient
import com.faire.shop_integration.util.ShopifyTestSetupHelper
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.gson.Gson
import com.google.inject.Module
import com.google.inject.Provider
import com.graphql.client.shopify.generated.GetProductMetafieldsWithMetaobjects
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import com.graphql.client.shopify.generated.getproductmetafieldswithmetaobjects.Metafield as GetProductMetafieldsWithMetaobjectsGraphQLMetafield
import com.graphql.client.shopify.generated.getproductmetafieldswithmetaobjects.Metaobject as GetProductMetafieldsWithMetaobjectsGraphQLMetaobject
import com.graphql.client.shopify.generated.getproductmetafieldswithmetaobjects.Product as GetProductMetafieldsWithMetaobjectsGraphQLProduct

@MiskTest(startService = true)
@TagProductArea(ProductArea.FAIRESYNC)
internal class ShopifyMetafieldWithMetaobjectsPersistorTest {
    @MiskTestModule
    val module: Module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifyTestSetupHelper: ShopifyTestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var posLinkScoping: PosLinkScoping

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var gson: Gson

    @Inject
    private lateinit var shopifyMetafieldPersistor: ShopifyMetafieldWithMetaobjectsPersistor

    @Inject
    private lateinit var shopifyGraphQLClient: ShopifyGraphQLClient

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var posLinkToken: Token<RETAILER_POS_LINK>
    private lateinit var posLinkId: Id<DbPosLink>

    @BeforeEach
    fun setup() {
        setupSalesChannelBrand()
    }

    @Test
    fun `can create metafield with metaobject for product`() {
        val metafield = createAndPersistProductWithMetafieldAndMetaobject().second

        transactor.callReplicaReadOnly { session ->
            val dbMetafield = ShopifyMetafieldQueries.getByExternalIds(session, posLinkId, setOf(metafield.id)).single()
            val dbMetaobject = dbMetafield.metaobjects.single()
            val dbMetaobjectDefinition = dbMetaobject.shopifyMetaobjectDefinition

            val expectedMetaobject = metafield.reference!! as GetProductMetafieldsWithMetaobjectsGraphQLMetaobject
            val expectedMetaobjectDefinition = expectedMetaobject.definition

            assertThat(dbMetafield.jsonValue).isEqualTo("\"gid://shopify/Metaobject/432423423\"")
            assertThat(dbMetaobject.name).isEqualTo(expectedMetaobject.displayName)
            assertThat(dbMetaobject.externalId).isEqualTo(expectedMetaobject.id)

            assertThat(dbMetaobjectDefinition.name).isEqualTo(expectedMetaobjectDefinition.name)
            assertThat(dbMetaobjectDefinition.externalId).isEqualTo(expectedMetaobjectDefinition.id)

            // Our fields are JSON. We want to compare ignoring out-of-order keys or whitespace differences
            val parsedMetaobjectFields = gson.fromJsonSafe<Any>(dbMetaobject.fields)
            val expectedMetaobjectFields = gson.fromJsonSafe<Any>(gson.toJson(expectedMetaobject.fields))
            assertThat(parsedMetaobjectFields).isEqualTo(expectedMetaobjectFields)
        }
    }

    @Test
    fun `can create metafield with list of metaobjects for product`() {
        val metafield = createAndPersistProductWithMetafieldAndMetaobjects().second

        transactor.callReplicaReadOnly { session ->
            val dbMetafield = ShopifyMetafieldQueries.getByExternalIds(session, posLinkId, setOf(metafield.id)).single()
            val dbMetaobjects = dbMetafield.metaobjects

            assertThat(dbMetaobjects).hasSize(2)
            assertThat(dbMetaobjects).extracting<String> { it.name }.contains("Graphics", "Binding")
            assertThat(dbMetaobjects).extracting<String> { it.externalId }
                .contains("4324234232", "439200034")
        }
    }

    @Test
    fun `can update metaobject for product`() {
        val (product, metafield) = createAndPersistProductWithMetafieldAndMetaobject()

        transactor.callReplicaReadOnly { session ->
            val dbMetafield = ShopifyMetafieldQueries.getByExternalIds(session, posLinkId, setOf(metafield.id)).single()
            val dbMetaobject = dbMetafield.metaobjects.single()
            val dbMetaobjectDefinition = dbMetaobject.shopifyMetaobjectDefinition

            assertThat(dbMetaobject.name).isEqualTo("Graphics")
            assertThat(dbMetaobjectDefinition.name).isEqualTo("Graphics")
        }

        val metaobject = product.metafields.single().reference!!
        val updatedMetaobject = metaobject.copy(
            name = "Updated Graphics",
            definition = metaobject.definition!!.copy(name = "Updated Graphics Definition"),
        )
        val updatedProduct = product.copy(
            metafields = listOf(
                product.metafields.single().copy(
                    reference = updatedMetaobject,
                ),
            ),
        )

        shopifyClient.updateProduct(updatedProduct)

        posLinkScoping.inTokenScopedContext(posLinkToken, false) {
            val product = getProductMetafieldsWithMetaobjects()
            val metafield = product.metafields.edges.first().node
            val metaobjects = listOf(metafield.reference!! as GetProductMetafieldsWithMetaobjectsGraphQLMetaobject)

            transactor.callPrimary { session ->
                val dbShopifyMetafield =
                    ShopifyMetafieldQueries.getByExternalIds(session, posLinkId, setOf(metafield.id)).single()

                shopifyMetafieldPersistor.updateShopifyMetafieldAndMetaobjectsAndDefinitions(
                    session = session,
                    dbShopifyMetafield = dbShopifyMetafield,
                    metafield = metafield,
                    metaobjects = metaobjects,
                )
            }
        }

        transactor.callReplicaReadOnly { session ->
            val dbMetafield = ShopifyMetafieldQueries.getByExternalIds(session, posLinkId, setOf(metafield.id)).single()
            val dbMetaobject = dbMetafield.metaobjects.single()
            val dbMetaobjectDefinition = dbMetaobject.shopifyMetaobjectDefinition

            assertThat(dbMetaobject.name).isEqualTo("Updated Graphics")
            assertThat(dbMetaobjectDefinition.name).isEqualTo("Updated Graphics Definition")
        }
    }

    @Test
    fun `can update multiple metaobjects for product`() {
        val (product, metafield) = createAndPersistProductWithMetafieldAndMetaobjects()

        transactor.callReplicaReadOnly { session ->
            val dbMetafield = ShopifyMetafieldQueries.getByExternalIds(session, posLinkId, setOf(metafield.id)).single()
            val dbMetaobjects = dbMetafield.metaobjects

            assertThat(dbMetaobjects).hasSize(2)
            assertThat(dbMetaobjects).extracting<String> { it.name }.contains("Graphics", "Binding")
            assertThat(dbMetaobjects).extracting<String> { it.externalId }.contains("4324234232", "439200034")
        }

        val newMetaobject = ShopifyMetaobject(
            id = 8884904324,
            name = "Dimensions",
            definition = ShopifyMetaobjectDefinition(
                id = 322,
                name = "Dimensions",
                access = ShopifyMetaobjectAccess(
                    storefront = PUBLIC_READ,
                ),
            ),
            fields = listOf(
                ShopifyMetaobject.ShopifyMetaobjectField(
                    key = "width",
                    value_ = "323",
                    definition = ShopifyMetaobjectFieldDefinition(
                        key = "width",
                        name = "Width",
                        description = "Width of snowboard",
                    ),
                ),
                ShopifyMetaobject.ShopifyMetaobjectField(
                    key = "length",
                    value_ = "123",
                    definition = ShopifyMetaobjectFieldDefinition(
                        key = "length",
                        name = "Length",
                        description = "Length of snowboard",
                    ),
                ),
            ),
            type = "dimensions",
        )

        val metaobject = product.metafields.first().references.first()
        val updatedMetaobject = metaobject.copy(
            name = "Updated Graphics",
            definition = metaobject.definition!!.copy(name = "Updated Graphics Definition"),
        )
        val updatedProduct = product.copy(
            metafields = listOf(
                product.metafields.single().copy(
                    references = listOf(
                        updatedMetaobject,
                        newMetaobject,
                    ),
                ),
            ),
        )

        shopifyClient.updateProduct(updatedProduct)

        posLinkScoping.inTokenScopedContext(posLinkToken, false) {
            val product = getProductMetafieldsWithMetaobjects()
            val metafield = product.metafields.edges.first().node
            val metaobjects =
                metafield.references!!.edges.map { it.node!! as GetProductMetafieldsWithMetaobjectsGraphQLMetaobject }

            transactor.callPrimary { session ->
                val dbShopifyMetafield =
                    ShopifyMetafieldQueries.getByExternalIds(session, posLinkId, setOf(metafield.id)).single()

                shopifyMetafieldPersistor.updateShopifyMetafieldAndMetaobjectsAndDefinitions(
                    session = session,
                    dbShopifyMetafield = dbShopifyMetafield,
                    metafield = metafield,
                    metaobjects = metaobjects,
                )
            }
        }

        transactor.callReplicaReadOnly { session ->
            val dbMetafield = ShopifyMetafieldQueries.getByExternalIds(session, posLinkId, setOf(metafield.id)).single()

            val dbMetaobjects = dbMetafield.metaobjects

            assertThat(dbMetaobjects).hasSize(2)
            assertThat(dbMetaobjects).extracting<String> { it.name }.contains("Updated Graphics", "Dimensions")
            assertThat(dbMetaobjects).extracting<String> { it.externalId }
                .contains("4324234232", "8884904324")
        }
    }

    private fun createAndPersistProductWithMetafieldAndMetaobjects(): Pair<ShopifyProduct, GetProductMetafieldsWithMetaobjectsGraphQLMetafield> {
        val product = shopifyTestSetupHelper.createProductWithMetafieldAndMetaobjects()

        val metafield = posLinkScoping.inTokenScopedContext(posLinkToken, false) {
            val product = getProductMetafieldsWithMetaobjects()
            val pulledMetafield = product.metafields.edges.first().node

            transactor.callPrimary { session ->
                val dbPosLink = PosLinkQueries.findByToken(session, posLinkToken)

                shopifyMetafieldPersistor.createShopifyMetafieldWithMetaobjects(
                    session = session,
                    dbPosLink = dbPosLink,
                    metafield = pulledMetafield,
                    externalMetafieldId = pulledMetafield.id,
                    externalProductId = product.id,
                    metaobjects = pulledMetafield.references!!.edges.map {
                        it.node!! as GetProductMetafieldsWithMetaobjectsGraphQLMetaobject
                    },
                )
            }

            pulledMetafield
        }

        return product to metafield
    }

    private fun createAndPersistProductWithMetafieldAndMetaobject(): Pair<ShopifyProduct, GetProductMetafieldsWithMetaobjectsGraphQLMetafield> {
        val product = shopifyTestSetupHelper.createProductWithMetafieldAndMetaobject()

        val metafield = posLinkScoping.inTokenScopedContext(posLinkToken, false) {
            val product = getProductMetafieldsWithMetaobjects()
            val pulledMetafield = product.metafields.edges.first().node

            return@inTokenScopedContext transactor.callPrimary { session ->
                val dbPosLink = PosLinkQueries.findByToken(session, posLinkToken)

                shopifyMetafieldPersistor.createShopifyMetafieldWithMetaobjects(
                    session = session,
                    dbPosLink = dbPosLink,
                    metafield = pulledMetafield,
                    externalMetafieldId = pulledMetafield.id,
                    externalProductId = product.id,
                    metaobjects = listOf(pulledMetafield.reference!! as GetProductMetafieldsWithMetaobjectsGraphQLMetaobject),
                )

                pulledMetafield
            }
        }

        return product to metafield
    }

    private fun getProductMetafieldsWithMetaobjects(): GetProductMetafieldsWithMetaobjectsGraphQLProduct {
        val query = GetProductMetafieldsWithMetaobjects(
            variables = GetProductMetafieldsWithMetaobjects.Variables(
                numProducts = 10,
                numMetafields = 10,
                numMetaobjects = 10,
                query = null,
                endCursor = null,
            ),
        )

        val queryResult = shopifyGraphQLClient.execute(posLinkScoping.posCredentials, query)
        val productConnection = queryResult.products
        val product = productConnection.nodes.first()

        return product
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
