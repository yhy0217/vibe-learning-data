package com.faire.catalogs.persistence.pricing_parity
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionTable
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItem
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItemProductOption
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItemProductOptionTable
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItemTable
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT
import com.faire.common.TokenType.MSRP_REVIEW_ITEM
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.ProductBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.hibernate.exception.ConstraintViolationException
import org.junit.jupiter.api.Test
import javax.persistence.PersistenceException

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class DbMsrpReviewItemProductOptionTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var factory: DbMsrpReviewItemProductOption.Factory

    @Inject
    private lateinit var itemFactory: DbMsrpReviewItem.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var clock: Clock

    @Test
    fun `create stamps tokens via cid and createdAt from clock`() {
        val reviewItemToken = Token.generate<MSRP_REVIEW_ITEM>()
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        val productUniversePriceToken = Token.generate<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>()

        transactor.callPrimary { session ->
            val dbReviewItemProductOption = factory.create(
                session = session,
                reviewItemToken = reviewItemToken,
                productOptionToken = productOptionToken,
                productUniversePriceToken = productUniversePriceToken,
            )
            assertThat(dbReviewItemProductOption.reviewItemToken).isEqualTo(reviewItemToken)
            assertThat(dbReviewItemProductOption.productOptionToken).isEqualTo(productOptionToken)
            assertThat(dbReviewItemProductOption.productUniversePriceToken).isEqualTo(productUniversePriceToken)
            assertThat(dbReviewItemProductOption.createdAt).isEqualTo(clock.currentDateTime())
            assertThat(dbReviewItemProductOption.updatedAt).isEqualTo(clock.currentDateTime())
        }
    }

    @Test
    fun `inserting a duplicate (review_item_token, product_option_token) violates the composite primary key`() {
        val reviewItemToken = Token.generate<MSRP_REVIEW_ITEM>()
        val productOptionToken = Token.generate<PRODUCT_OPTION>()

        transactor.callPrimary { session ->
            factory.create(
                session = session,
                reviewItemToken = reviewItemToken,
                productOptionToken = productOptionToken,
                productUniversePriceToken = Token.generate<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>(),
            )
        }

        assertThatThrownBy {
            transactor.callPrimary { session ->
                factory.create(
                    session = session,
                    reviewItemToken = reviewItemToken,
                    productOptionToken = productOptionToken,
                    productUniversePriceToken = Token.generate<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>(),
                )
            }
        }
            .isInstanceOf(PersistenceException::class.java)
            .hasCauseInstanceOf(ConstraintViolationException::class.java)
    }

    @Test
    fun `inserting two rows for the same product_universe_price_token violates the unique constraint`() {
        val productUniversePriceToken = Token.generate<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>()
        transactor.callPrimary { session ->
            factory.create(
                session = session,
                reviewItemToken = Token.generate<MSRP_REVIEW_ITEM>(),
                productOptionToken = Token.generate<PRODUCT_OPTION>(),
                productUniversePriceToken = productUniversePriceToken,
            )
        }

        assertThatThrownBy {
            transactor.callPrimary { session ->
                factory.create(
                    session = session,
                    reviewItemToken = Token.generate<MSRP_REVIEW_ITEM>(),
                    productOptionToken = Token.generate<PRODUCT_OPTION>(),
                    productUniversePriceToken = productUniversePriceToken,
                )
            }
        }
            .isInstanceOf(PersistenceException::class.java)
            .hasCauseInstanceOf(ConstraintViolationException::class.java)
    }

    @Test
    fun `lazy reviewItem and productOption load on the join row, and the parent's productOptions collection contains every joined row`() {
        val brand = brandBuilderProvider.get().build()
        val productProto = productBuilderProvider.get().build(brand)
        val firstProductOptionToken = productProto.options.single().token!!.toToken<PRODUCT_OPTION>()
        val secondProductOptionProto = productBuilderProvider.get().build(brand)
        val secondProductOptionToken = secondProductOptionProto.options.single().token!!.toToken<PRODUCT_OPTION>()
        val auditToken = Token.generate<MSRP_REVIEW_AUDIT>()

        val reviewItemToken = transactor.callPrimary { session ->
            val dbReviewItem = itemFactory.create(session = session, auditToken = auditToken)
            factory.create(
                session = session,
                reviewItemToken = dbReviewItem.token,
                productOptionToken = firstProductOptionToken,
                productUniversePriceToken = Token.generate<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>(),
            )
            factory.create(
                session = session,
                reviewItemToken = dbReviewItem.token,
                productOptionToken = secondProductOptionToken,
                productUniversePriceToken = Token.generate<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>(),
            )
            dbReviewItem.token
        }

        transactor.callPrimaryReadOnly { session ->
            val dbReviewItemProductOptions = session.createYawnCriteria(DbMsrpReviewItemProductOptionTable) { row ->
                addEq(row.cid.reviewItemToken, reviewItemToken)
            }.list()

            assertThat(dbReviewItemProductOptions).hasSize(2)
            assertThat(dbReviewItemProductOptions.mapToSet { it.reviewItem.token })
                .containsExactly(reviewItemToken)
            assertThat(dbReviewItemProductOptions.map { it.productOption.token })
                .containsExactlyInAnyOrder(firstProductOptionToken, secondProductOptionToken)

            val dbReviewItem = session.createYawnCriteria(DbMsrpReviewItemTable) { item ->
                addEq(item.token, reviewItemToken)
            }.uniqueResult()!!
            assertThat(dbReviewItem.productOptions.map { it.productOptionToken })
                .containsExactlyInAnyOrder(firstProductOptionToken, secondProductOptionToken)
        }
    }

    @Test
    fun `lazy productOption reference resolves to the entity stored under the product_option_token`() {
        val brand = brandBuilderProvider.get().build()
        val productProto = productBuilderProvider.get().build(brand)
        val productOptionToken = productProto.options.single().token!!.toToken<PRODUCT_OPTION>()
        val reviewItemToken = Token.generate<MSRP_REVIEW_ITEM>()

        transactor.callPrimary { session ->
            factory.create(
                session = session,
                reviewItemToken = reviewItemToken,
                productOptionToken = productOptionToken,
                productUniversePriceToken = Token.generate<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>(),
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val expectedDbProductOption = session.createYawnCriteria(DbCatalogProductOptionTable) { option ->
                addEq(option.token, productOptionToken)
            }.uniqueResult()!!
            val dbReviewItemProductOption = session.createYawnCriteria(DbMsrpReviewItemProductOptionTable) { row ->
                addEq(row.cid.reviewItemToken, reviewItemToken)
            }.uniqueResult()!!

            assertThat(dbReviewItemProductOption.productOption.token).isEqualTo(productOptionToken)
            assertThat(dbReviewItemProductOption.productOption.id).isEqualTo(expectedDbProductOption.id)
        }
    }
}
