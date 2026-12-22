package com.faire.carts.persistence

import app.cash.backfila.embedded.Backfila
import app.cash.backfila.embedded.createDryRun
import app.cash.backfila.embedded.createWetRun
import com.faire.brands.BrandEvent
import com.faire.carts.PrePackTestUtils
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.ProductPrepackFlattenedBackfill.Parameters
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.v2.CartPrepackStructure
import com.faire.catalogs.prepack.ProductCollectionEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.common.Token
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCollection
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationType
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class ProductPrepackFlattenedBackfillTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var prePackTestUtils: PrePackTestUtils

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var backfila: Backfila

    private lateinit var brand: BrandEvent
    private lateinit var product: ProductEvent
    private lateinit var optionS: ProductOptionEvent
    private lateinit var optionM: ProductOptionEvent

    @BeforeEach
    fun setUp() {
        brand = testSetupHelper.createBrand()
        val (createdProduct, options) = prePackTestUtils.makeProductWithVariations(
            brandToken = brand.token,
            variations = listOf(
                ProductVariation("size", "S", type = ProductVariationType.SIZE),
                ProductVariation("size", "M", type = ProductVariationType.SIZE),
            ),
            wholesalePriceCents = 20_00L,
        )
        product = createdProduct
        optionS = options[0]
        optionM = options[1]
    }

    @Test
    fun `backfills a prepack that is in a cart from the normalized tables`() {
        val prepack = prePackTestUtils.makePrePackFrom2OptionProduct(product, optionS, optionM)
        retailerUserTesterFactory.create().addPrePackToCart(prepack.token)
        deleteFlattened(prepack.token)

        backfila.createWetRun<ProductPrepackFlattenedBackfill>(Parameters()).execute()

        assertThat(loadFlattened(prepack.token))
            .usingRecursiveComparison()
            .ignoringCollectionOrderInFields("items")
            .isEqualTo(
                CartPrepackStructure(
                    token = prepack.token,
                    brandToken = brand.token,
                    state = ProductCollection.State.PUBLISHED,
                    prepackStructure = prepack.description,
                    hasPreorders = null,
                    items = prepack.prepackItems.map { item ->
                        CartPrepackStructure.Item(
                            token = item.token,
                            productOptionToken = item.productOptionToken,
                            productToken = product.token,
                            quantityPerPack = item.quantity,
                        )
                    },
                ),
            )
    }

    @Test
    fun `skips prepacks that are not in a cart unless widened to all prepacks`() {
        val prepack = prePackTestUtils.makePrePackFrom2OptionProduct(product, optionS, optionM)
        deleteFlattened(prepack.token)

        backfila.createWetRun<ProductPrepackFlattenedBackfill>(Parameters()).execute()
        assertThat(loadFlattened(prepack.token)).isNull()

        backfila.createWetRun<ProductPrepackFlattenedBackfill>(Parameters(includeAllPrepacks = true)).execute()
        assertThat(loadFlattened(prepack.token)?.items).hasSize(2)
    }

    @Test
    fun `skips a prepack with no replicated members`() {
        val prepackToken = Token.generate<PREPACK>()
        testSetupHelper.createProductCollection(prepackToken, brand.token, "1; S")
        deleteFlattened(prepackToken)

        backfila.createWetRun<ProductPrepackFlattenedBackfill>(Parameters(includeAllPrepacks = true)).execute()

        assertThat(loadFlattened(prepackToken)).isNull()
    }

    @Test
    fun `does not overwrite a row written by the event consumer`() {
        val prepack = prePackTestUtils.makePrePackFrom2OptionProduct(product, optionS, optionM)
        transactor.callPrimary { session ->
            val dbFlattened = session.createYawnCriteria(DbProductPrepackFlattenedTable) { productCollections ->
                addEq(productCollections.token, prepack.token)
            }.uniqueResult()!!
            dbFlattened.cartPrepackStructure = dbFlattened.cartPrepackStructure.copy(prepackStructure = "written by consumer")
            session.update(dbFlattened)
        }

        backfila.createWetRun<ProductPrepackFlattenedBackfill>(Parameters(includeAllPrepacks = true)).execute()

        assertThat(loadFlattened(prepack.token)?.prepackStructure).isEqualTo("written by consumer")
    }

    @Test
    fun `orders active members first and skips members whose option was never replicated`() {
        val prepackToken = Token.generate<PREPACK>()
        val unreplicatedMember = member(Token.generate(), quantity = 3)
        val sMember = member(optionS.token, quantity = 1)
        val mMember = member(optionM.token, quantity = 2)
        testSetupHelper.createProductCollection(
            token = prepackToken,
            brandToken = brand.token,
            description = "1–2–3; S–M–L",
            prepackItems = listOf(sMember, unreplicatedMember, mMember),
        )
        testSetupHelper.updateProductOption(optionS.token) { it.copy(lifecycleState = Product.LifecycleState.SOFT_DELETED) }
        deleteFlattened(prepackToken)

        backfila.createWetRun<ProductPrepackFlattenedBackfill>(Parameters(includeAllPrepacks = true)).execute()

        assertThat(loadFlattened(prepackToken)!!.items.map { it.token })
            .containsExactly(mMember.token, sMember.token)
    }

    @Test
    fun `backfills only the targeted prepacks`() {
        val targeted = prePackTestUtils.makePrePackFrom2OptionProduct(product, optionS, optionM)
        val other = prePackTestUtils.makePrePackFrom2OptionProduct(product, optionS, optionM)
        deleteFlattened(targeted.token)
        deleteFlattened(other.token)

        backfila.createWetRun<ProductPrepackFlattenedBackfill>(
            Parameters(includeAllPrepacks = true, productCollectionTokensString = targeted.token.id),
        ).execute()

        assertThat(loadFlattened(targeted.token)).isNotNull()
        assertThat(loadFlattened(other.token)).isNull()
    }

    @Test
    fun `dry run writes nothing`() {
        val prepack = prePackTestUtils.makePrePackFrom2OptionProduct(product, optionS, optionM)
        deleteFlattened(prepack.token)

        backfila.createDryRun<ProductPrepackFlattenedBackfill>(Parameters(includeAllPrepacks = true)).execute()

        assertThat(loadFlattened(prepack.token)).isNull()
    }

    private fun deleteFlattened(prepackToken: Token<PREPACK>) {
        transactor.callPrimary { session ->
            session.createYawnCriteria(DbProductPrepackFlattenedTable) { productCollections ->
                addEq(productCollections.token, prepackToken)
            }.uniqueResult()?.let { session.delete(it) }
        }
    }

    private fun loadFlattened(prepackToken: Token<PREPACK>): CartPrepackStructure? {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbProductPrepackFlattenedTable) { productCollections ->
                addEq(productCollections.token, prepackToken)
            }.uniqueResult()?.cartPrepackStructure
        }
    }

    private fun member(productOptionToken: Token<PRODUCT_OPTION>, quantity: Long): ProductCollectionEvent.Item {
        return ProductCollectionEvent.Item(
            token = Token.generate(),
            productOptionToken = productOptionToken,
            productToken = product.token,
            quantity = quantity,
        )
    }
}
