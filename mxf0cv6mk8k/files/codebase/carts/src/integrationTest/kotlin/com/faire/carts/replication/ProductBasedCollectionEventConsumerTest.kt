package com.faire.carts.replication

import com.faire.api.isIllegalStateException
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.DbProductBasedCollectionTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION_ITEM
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isEqualToCAD
import com.faire.core.money.isEqualToUSD
import com.faire.core.money.moneyOf
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product_based_collections.ProductBasedCollectionEvent
import com.faire.product_based_collections.ProductBasedCollectionEvent.ItemV2
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ProductBasedCollectionPromo.QualificationType.MINIMUM_AMOUNT
import com.faire.proto.data.ProductBasedCollectionPromo.QualificationType.MINIMUM_QUANTITY
import com.faire.proto.data.ProductBasedCollectionPromo.Type.FREE_DISPLAY
import com.faire.proto.data.ProductBasedCollectionState
import com.faire.proto.data.ProductBasedCollectionType
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class ProductBasedCollectionEventConsumerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    private lateinit var brandToken: Token<BRAND>
    private lateinit var productToken1: Token<PRODUCT>
    private lateinit var productToken2: Token<PRODUCT>
    private lateinit var productToken3: Token<PRODUCT>
    private lateinit var displayProductToken: Token<PRODUCT>

    @BeforeEach
    fun setUp() {
        brandToken = testSetupHelper.createBrand().token
        productToken1 = testSetupHelper.publishProduct(brandToken = brandToken).token
        productToken2 = testSetupHelper.publishProduct(brandToken = brandToken).token
        productToken3 = testSetupHelper.publishProduct(brandToken = brandToken).token
        displayProductToken = testSetupHelper.publishProduct(brandToken = brandToken).token
    }

    @Test
    fun `pbc can be replicated and also create, update, and delete children entities`() {
        val pbcItemToken2 = Token.generate<PRODUCT_BASED_COLLECTION_ITEM>()

        val pbcEvent = testSetupHelper.createProductBasedCollection(
            brandToken = brandToken,
            type = ProductBasedCollectionType.COLLECTION,
            state = ProductBasedCollectionState.PUBLISHED,
            items = listOf(
                ItemV2(token = Token.generate<PRODUCT_BASED_COLLECTION_ITEM>().id, productToken = productToken1.id, ordering = null),
                ItemV2(token = pbcItemToken2.id, productToken = productToken2.id, ordering = null),
            ),
            promos = listOf(
                ProductBasedCollectionEvent.Promo(
                    token = Token.generate(),
                    displayProductToken = displayProductToken,
                    type = FREE_DISPLAY,
                    qualificationType = MINIMUM_AMOUNT,
                    minOrderAmount = moneyOf(200_00L, CurrencyUnit.USD),
                    minOrderQuantity = null,
                    isActive = true,
                ),
            ),
        )
        val pbcToken = pbcEvent.token

        transactor.callPrimary { session ->
            val dbProductBasedCollection = session.createYawnCriteria(DbProductBasedCollectionTable) { collections ->
                addEq(collections.token, pbcToken)
            }.uniqueResult()!!

            // Check fields set above
            with(dbProductBasedCollection) {
                assertThat(this.token).isEqualTo(pbcToken)
                assertThat(this.type).isEqualTo(ProductBasedCollectionType.COLLECTION)
                assertThat(this.state).isEqualTo(ProductBasedCollectionState.PUBLISHED)
                assertThat(this.items)
                    .extracting<Token<PRODUCT>> { it.productToken }
                    .containsExactlyInAnyOrder(productToken1, productToken2)
            }

            with(dbProductBasedCollection.promos.single()) {
                assertThat(this.displayProductToken).isEqualTo(displayProductToken)
                assertThat(this.type).isEqualTo(FREE_DISPLAY)
                assertThat(this.qualificationType).isEqualTo(MINIMUM_AMOUNT)
                assertThat(this.minOrderAmount).isEqualToUSD(200_00L)
                assertThat(this.minOrderQuantity).isNull()
                assertThat(this.isActive).isTrue()
            }
        }

        // Update some fields on the parent entity and each type of child entity.
        testSetupHelper.updateProductBasedCollection(
            token = pbcToken,
            updatedState = ProductBasedCollectionState.ARCHIVED,
            updatedItems = listOf(
                pbcEvent.itemsV2.single { it.productToken == productToken1.id },
                ItemV2(token = Token.generate<PRODUCT_BASED_COLLECTION_ITEM>().id, productToken = productToken3.id, ordering = null),
            ),
            updatedPromos = listOf(
                pbcEvent.promos.single().copy(
                    type = FREE_DISPLAY,
                    qualificationType = MINIMUM_QUANTITY,
                    minOrderAmount = null,
                    minOrderQuantity = 40L,
                    isActive = false,
                ),
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val dbProductBasedCollection = session.createYawnCriteria(DbProductBasedCollectionTable) { collections ->
                addEq(collections.token, pbcToken)
            }.uniqueResult()!!

            // Check fields set above
            with(dbProductBasedCollection) {
                assertThat(this.token).isEqualTo(pbcToken)
                assertThat(this.type).isEqualTo(ProductBasedCollectionType.COLLECTION)
                assertThat(this.state).isEqualTo(ProductBasedCollectionState.ARCHIVED)
                assertThat(this.items)
                    .extracting<Token<PRODUCT>> { it.productToken }
                    .containsExactlyInAnyOrder(productToken1, productToken3)

                // Ensure that pbcItemToken2 was deleted instead of simply being updated to contain product3
                assertThat(this.items)
                    .extracting<Token<PRODUCT_BASED_COLLECTION_ITEM>> { it.token }
                    .doesNotContain(pbcItemToken2)
            }

            val promo = dbProductBasedCollection.promos.single()
            assertThat(promo.displayProductToken).isEqualTo(displayProductToken)
            assertThat(promo.type).isEqualTo(FREE_DISPLAY)
            assertThat(promo.qualificationType).isEqualTo(MINIMUM_QUANTITY)
            assertThat(promo.minOrderAmount).isNull()
            assertThat(promo.minOrderQuantity).isEqualTo(40L)
            assertThat(promo.isActive).isFalse()
        }
    }

    @Test
    fun `pbc promo can be added to an existing collection`() {
        val pbcEvent = testSetupHelper.createProductBasedCollection(
            brandToken = brandToken,
            type = ProductBasedCollectionType.COLLECTION,
            state = ProductBasedCollectionState.PUBLISHED,
            items = listOf(
                ItemV2(token = Token.generate<PRODUCT_BASED_COLLECTION_ITEM>().id, productToken = productToken1.id, ordering = null),
            ),
            promos = listOf(),
        )
        val pbcToken = pbcEvent.token

        transactor.callReplicaReadOnly { session ->
            val dbProductBasedCollection = session.createYawnCriteria(DbProductBasedCollectionTable) { collections ->
                addEq(collections.token, pbcToken)
            }.uniqueResult()!!

            with(dbProductBasedCollection) {
                assertThat(this.token).isEqualTo(pbcToken)
                assertThat(this.type).isEqualTo(ProductBasedCollectionType.COLLECTION)
                assertThat(this.state).isEqualTo(ProductBasedCollectionState.PUBLISHED)
                assertThat(this.items.single().product.token).isEqualTo(productToken1)
                assertThat(this.promos).isEmpty()
            }
        }

        testSetupHelper.updateProductBasedCollection(
            token = pbcToken,
            updatedPromos = listOf(
                ProductBasedCollectionEvent.Promo(
                    token = Token.generate(),
                    displayProductToken = displayProductToken,
                    type = FREE_DISPLAY,
                    qualificationType = MINIMUM_AMOUNT,
                    minOrderAmount = moneyOf(100_00L, CurrencyUnit.USD),
                    minOrderQuantity = null,
                    isActive = true,
                ),
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val dbProductBasedCollection = session.createYawnCriteria(DbProductBasedCollectionTable) { collections ->
                addEq(collections.token, pbcToken)
            }.uniqueResult()!!

            with(dbProductBasedCollection) {
                assertThat(this.token).isEqualTo(pbcToken)
                assertThat(this.type).isEqualTo(ProductBasedCollectionType.COLLECTION)
                assertThat(this.state).isEqualTo(ProductBasedCollectionState.PUBLISHED)
                assertThat(this.items.single().product.token).isEqualTo(productToken1)
                assertThat(this.promos).hasSize(1)
            }

            val promo = dbProductBasedCollection.promos.single()
            assertThat(promo.displayProductToken).isEqualTo(displayProductToken)
            assertThat(promo.type).isEqualTo(FREE_DISPLAY)
            assertThat(promo.qualificationType).isEqualTo(MINIMUM_AMOUNT)
            assertThat(promo.minOrderAmount).isEqualToUSD(100_00L)
            assertThat(promo.minOrderQuantity).isNull()
            assertThat(promo.isActive).isTrue()
        }
    }

    @Test
    fun `pbc promo minOrderAmount throws on invalid update`() {
        val validPbcPromo = ProductBasedCollectionEvent.Promo(
            token = Token.generate(),
            displayProductToken = displayProductToken,
            type = FREE_DISPLAY,
            qualificationType = MINIMUM_AMOUNT,
            minOrderAmount = moneyOf(270_00L, CurrencyUnit.CAD),
            minOrderQuantity = null,
            isActive = true,
        )

        assertThatThrownBy {
            testSetupHelper.createProductBasedCollection(
                brandToken = brandToken,
                promos = listOf(
                    validPbcPromo.copy(minOrderAmount = FaireMoney(null, "CAD")),
                ),
            )
        }.isIllegalStateException("Missing amountCents!")

        assertThatThrownBy {
            testSetupHelper.createProductBasedCollection(
                brandToken = brandToken,
                promos = listOf(
                    validPbcPromo.copy(minOrderAmount = FaireMoney(123_00L, null)),
                ),
            )
        }.isIllegalStateException("Missing or invalid currency unit: null")

        assertThatThrownBy {
            testSetupHelper.createProductBasedCollection(
                brandToken = brandToken,
                promos = listOf(
                    validPbcPromo.copy(minOrderAmount = FaireMoney(123_00L, "ABC")),
                ),
            )
        }.isIllegalStateException("Missing or invalid currency unit: ABC")

        val pbcToken = testSetupHelper.createProductBasedCollection(
            brandToken = brandToken,
            promos = listOf(validPbcPromo),
        ).token

        transactor.callReplicaReadOnly { session ->
            val dbProductBasedCollection = session.createYawnCriteria(DbProductBasedCollectionTable) { collections ->
                addEq(collections.token, pbcToken)
            }.uniqueResult()!!

            assertThat(dbProductBasedCollection.token).isEqualTo(pbcToken)
            assertThat(dbProductBasedCollection.promos.single().minOrderAmount).isEqualToCAD(270_00L)
        }
    }
}
