package com.faire.carts.replication

import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.issues.CartsCartItemIssuesRetrieverDataLoader
import com.faire.carts.persistence.DbProductCollectionTable
import com.faire.carts.persistence.DbProductPrepackFlattenedTable
import com.faire.carts.v2.CartPrepackStructure
import com.faire.carts.v2.CartProductLoader
import com.faire.catalogs.prepack.ProductCollectionEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PREPACK_ITEM
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.prepack.PrePackQuantitiesFetcher
import com.faire.proto.data.ProductCollection
import com.google.gson.Gson
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class ProductCollectionEventConsumerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var cartsCartItemIssuesRetrieverDataLoader: CartsCartItemIssuesRetrieverDataLoader

    @Inject
    private lateinit var prePackQuantitiesFetcherDataLoader: PrePackQuantitiesFetcher.DataLoader

    @Inject
    private lateinit var cartProductLoader: CartProductLoader

    @Inject
    private lateinit var gson: Gson

    @Test
    fun `updates item entities`() {
        val pcToken = Token.generate<PREPACK>()
        val description = "3-2-1; S-L"
        val item1Token = Token.generate<PREPACK_ITEM>()
        val item2Token = Token.generate<PREPACK_ITEM>()
        val po1Token = Token.generate<PRODUCT_OPTION>()
        val po2Token = Token.generate<PRODUCT_OPTION>()
        val brandToken = Token.generate<BRAND>()
        val productToken = testSetupHelper.publishProduct(brandToken = brandToken).token
        testSetupHelper.createProductOption(productToken, po1Token)
        testSetupHelper.createProductOption(productToken, po2Token)

        // Publish initial version with 1 item.
        testSetupHelper.createProductCollection(
            pcToken,
            brandToken,
            description,
            listOf(
                ProductCollectionEvent.Item(
                    token = item1Token,
                    productOptionToken = po1Token,
                    productToken = productToken,
                    quantity = 1,
                ),
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val dbProductCollection = session.createYawnCriteria(DbProductCollectionTable) { productCollections ->
                addEq(productCollections.token, pcToken)
            }.uniqueResult()!!

            assertThat(dbProductCollection.getPrepackStructure()).isEqualTo(description)
            with(dbProductCollection.getAllItems().single()) {
                assertThat(token).isEqualTo(item1Token)
                assertThat(productOptionToken).isEqualTo(po1Token)
            }
        }
        var poToQuantity = prePackQuantitiesFetcherDataLoader.loadProductOptionToQuantity(
            mapOf(pcToken to PrePackQuantitiesFetcher.CartItemForPrePackQuantitiesFetcher(po1Token, 1)),
            includeItemQuantities = true,
        )
        with(poToQuantity.single()) {
            assertThat(productCollectionToken).isEqualTo(pcToken)
            assertThat(productOptionToken).isEqualTo(po1Token)
            assertThat(quantity).isEqualTo(1)
        }

        // Publish another version that adds a second item.
        testSetupHelper.createProductCollection(
            pcToken,
            brandToken,
            description,
            listOf(
                ProductCollectionEvent.Item(
                    token = item1Token,
                    productOptionToken = po1Token,
                    productToken = productToken,
                    quantity = 1,
                ),
                ProductCollectionEvent.Item(
                    token = item2Token,
                    productOptionToken = po2Token,
                    productToken = productToken,
                    quantity = 2,
                ),
            ),
        )
        poToQuantity = prePackQuantitiesFetcherDataLoader.loadProductOptionToQuantity(
            mapOf(
                pcToken to PrePackQuantitiesFetcher.CartItemForPrePackQuantitiesFetcher(po1Token, 1),
            ),
            includeItemQuantities = true,
        )
        assertThat(poToQuantity).hasSize(2)
        with(poToQuantity.single { it.productOptionToken == po1Token }) {
            assertThat(productCollectionToken).isEqualTo(pcToken)
            assertThat(quantity).isEqualTo(1)
        }
        with(poToQuantity.single { it.productOptionToken == po2Token }) {
            assertThat(productCollectionToken).isEqualTo(pcToken)
            assertThat(quantity).isEqualTo(2)
        }

        transactor.callReplicaReadOnly { session ->
            val dbProductCollection = session.createYawnCriteria(DbProductCollectionTable) { productCollections ->
                addEq(productCollections.token, pcToken)
            }.uniqueResult()!!

            assertThat(dbProductCollection.getAllItems().map { it.token }).containsExactlyInAnyOrder(item1Token, item2Token)
        }

        // Publish a version that deletes the first item and updates the second item.
        testSetupHelper.createProductCollection(
            pcToken,
            brandToken,
            description,
            listOf(
                ProductCollectionEvent.Item(
                    token = item2Token,
                    productOptionToken = po2Token,
                    productToken = productToken,
                    quantity = 20,
                ),
            ),
        )
        poToQuantity = prePackQuantitiesFetcherDataLoader.loadProductOptionToQuantity(
            mapOf(
                pcToken to PrePackQuantitiesFetcher.CartItemForPrePackQuantitiesFetcher(po1Token, 1),
            ),
            includeItemQuantities = true,
        )
        with(poToQuantity.single()) {
            assertThat(productCollectionToken).isEqualTo(pcToken)
            assertThat(productOptionToken).isEqualTo(po2Token)
            assertThat(quantity).isEqualTo(20)
        }

        transactor.callReplicaReadOnly { session ->
            val dbProductCollection = session.createYawnCriteria(DbProductCollectionTable) { productCollections ->
                addEq(productCollections.token, pcToken)
            }.uniqueResult()!!

            with(dbProductCollection.getAllItems().single()) {
                assertThat(token).isEqualTo(item2Token)
                assertThat(quantity).isEqualTo(20)
            }
        }

        assertThat(cartsCartItemIssuesRetrieverDataLoader.loadPrepacks(listOf(pcToken))).containsExactly(pcToken)
    }

    @Test
    fun `retrieve prepacks using product option or product collection tokens`() {
        val pcToken1 = Token.generate<PREPACK>()
        val pcToken2 = Token.generate<PREPACK>()
        val description = "3-2-1; S-L"
        val item1Token = Token.generate<PREPACK_ITEM>()
        val item2Token = Token.generate<PREPACK_ITEM>()
        val item3Token = Token.generate<PREPACK_ITEM>()
        val item4Token = Token.generate<PREPACK_ITEM>()
        val po1Token = Token.generate<PRODUCT_OPTION>()
        val po2Token = Token.generate<PRODUCT_OPTION>()
        val po3Token = Token.generate<PRODUCT_OPTION>()
        val po4Token = Token.generate<PRODUCT_OPTION>()
        val brandToken1 = Token.generate<BRAND>()
        val brandToken2 = Token.generate<BRAND>()
        val productToken1 = testSetupHelper.publishProduct(brandToken = brandToken1).token
        val productToken2 = testSetupHelper.publishProduct(brandToken = brandToken2).token
        testSetupHelper.createProductOption(productToken1, po1Token)
        testSetupHelper.createProductOption(productToken1, po2Token)
        testSetupHelper.publishProduct(productToken1, brandToken1)

        // Publish product collection one
        testSetupHelper.createProductCollection(
            pcToken1,
            brandToken1,
            description,
            listOf(
                ProductCollectionEvent.Item(
                    token = item1Token,
                    productOptionToken = po1Token,
                    productToken = productToken1,
                    quantity = 2,
                ),
                ProductCollectionEvent.Item(
                    token = item2Token,
                    productOptionToken = po2Token,
                    productToken = productToken1,
                    quantity = 4,
                ),
            ),
        )

        testSetupHelper.createProductOption(productToken2, po3Token)
        testSetupHelper.createProductOption(productToken2, po4Token)
        testSetupHelper.publishProduct(productToken2, brandToken2)
        // Publish product collection one
        testSetupHelper.createProductCollection(
            pcToken2,
            brandToken2,
            description,
            listOf(
                ProductCollectionEvent.Item(
                    token = item3Token,
                    productOptionToken = po3Token,
                    productToken = productToken2,
                    quantity = 3,
                ),
                ProductCollectionEvent.Item(
                    token = item4Token,
                    productOptionToken = po4Token,
                    productToken = productToken2,
                    quantity = 6,
                ),
            ),
        )

        val pcTokenToPc = cartProductLoader.loadCartPrePacksByProductTokens(
            productTokens = listOf(productToken1, productToken2),
        )
        assertThat(pcTokenToPc).hasSize(2)
        with(pcTokenToPc.getValue(pcToken1)) {
            assertThat(token).isEqualTo(pcToken1)
            assertThat(brandToken).isEqualTo(brandToken1)
            assertThat(prepackStructure).isEqualTo(description)
            assertThat(isActive).isTrue()
            assertThat(allItems).isEqualTo(activeItems)
            assertThat(allItems).hasSize(2)

            val items = allItems.associate { it.productOptionToken!! to it.quantity }
            assertThat(items.getValue(po1Token)).isEqualTo(2)
            assertThat(items.getValue(po2Token)).isEqualTo(4)
        }

        with(pcTokenToPc.getValue(pcToken2)) {
            assertThat(token).isEqualTo(pcToken2)
            assertThat(brandToken).isEqualTo(brandToken2)
            assertThat(prepackStructure).isEqualTo(description)
            assertThat(isActive).isTrue()
            assertThat(allItems).isEqualTo(activeItems)
            assertThat(allItems).hasSize(2)

            val items = allItems.associate { it.productOptionToken!! to it.quantity }
            assertThat(items.getValue(po3Token)).isEqualTo(3)
            assertThat(items.getValue(po4Token)).isEqualTo(6)
        }

        val pcTokenToPc2 = cartProductLoader.loadCartProductCollections(
            productCollectionTokens = listOf(pcToken1, pcToken2),
        )
        assertThat(pcTokenToPc.getValue(pcToken1)).isEqualTo(pcTokenToPc2.getValue(pcToken1))
        assertThat(pcTokenToPc.getValue(pcToken2)).isEqualTo(pcTokenToPc2.getValue(pcToken2))
    }

    @Test
    fun `stores the prepack structure with every member in the same transaction as the collection`() {
        val pcToken = Token.generate<PREPACK>()
        val brandToken = Token.generate<BRAND>()
        val productToken = testSetupHelper.publishProduct(brandToken = brandToken).token
        val activeItem = ProductCollectionEvent.Item(
            token = Token.generate(),
            productOptionToken = Token.generate(),
            productToken = productToken,
            quantity = 2,
        )
        val inactiveItem = ProductCollectionEvent.Item(
            token = Token.generate(),
            productOptionToken = Token.generate(),
            productToken = productToken,
            quantity = 3,
        )
        testSetupHelper.createProductCollection(pcToken, brandToken, "2–3; S–M", listOf(activeItem))
        testSetupHelper.updateProductCollection(pcToken) { it.copy(inactivePrepackItems = listOf(inactiveItem)) }

        assertThat(loadFlattened(pcToken)).isEqualTo(
            CartPrepackStructure(
                token = pcToken,
                brandToken = brandToken,
                state = ProductCollection.State.PUBLISHED,
                prepackStructure = "2–3; S–M",
                hasPreorders = null,
                items = listOf(
                    CartPrepackStructure.Item(
                        token = activeItem.token,
                        productOptionToken = activeItem.productOptionToken,
                        productToken = productToken,
                        quantityPerPack = 2,
                    ),
                    CartPrepackStructure.Item(
                        token = inactiveItem.token,
                        productOptionToken = inactiveItem.productOptionToken,
                        productToken = productToken,
                        quantityPerPack = 3,
                    ),
                ),
            ),
        )
    }

    @Test
    fun `stores a prepack with no members`() {
        val pcToken = Token.generate<PREPACK>()
        val eventBrandToken = Token.generate<BRAND>()
        testSetupHelper.createProductCollection(pcToken, eventBrandToken, "1; S", state = ProductCollection.State.DELETED)

        with(loadFlattened(pcToken)!!) {
            assertThat(brandToken).isEqualTo(eventBrandToken)
            assertThat(state).isEqualTo(ProductCollection.State.DELETED)
            assertThat(items).isEmpty()
        }
    }

    @Test
    fun `does not overwrite the stored structure with a stale event`() {
        val pcToken = Token.generate<PREPACK>()
        val brandToken = Token.generate<BRAND>()
        val initial = testSetupHelper.createProductCollection(pcToken, brandToken, "1; S")
        testSetupHelper.updateProductCollection(pcToken) { it.copy(state = ProductCollection.State.DELETED) }

        testSetupHelper.publish(initial)

        assertThat(loadFlattened(pcToken)!!.state).isEqualTo(ProductCollection.State.DELETED)
    }

    @Test
    fun `ignores collections that are not prepacks`() {
        val pcToken = Token.generate<PREPACK>()
        testSetupHelper.publish(
            ProductCollectionEvent(
                token = pcToken,
                version = 0,
                state = ProductCollection.State.PUBLISHED,
                type = ProductCollection.Type.TYPE_UNKNOWN,
                description = null,
                prepackItems = listOf(),
                inactivePrepackItems = listOf(),
                brandToken = Token.generate(),
            ),
        )

        assertThat(loadFlattened(pcToken)).isNull()
    }

    private fun loadFlattened(pcToken: Token<PREPACK>): CartPrepackStructure? {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbProductPrepackFlattenedTable) { productCollections ->
                addEq(productCollections.token, pcToken)
            }.uniqueResult()?.cartPrepackStructure
        }
    }
}
