package com.faire.product_based_collections

import com.faire.brand.BrandComponentTestFixture
import com.faire.brand.BrandQueries
import com.faire.brand.DbBrand
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.common.Either
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.prepack.DbBackendProductCollection
import com.faire.product.DbBackendProductOption
import com.faire.product.ProductComponentTestFixture
import com.faire.product.ProductOptionComponentTestFixture
import com.faire.product.ProductQueries
import com.faire.proto.data.ProductBasedCollectionState
import com.faire.proto.data.ProductBasedCollectionType
import com.faire.test.BackendComponentTestRule
import com.faire.test.BackendDbInfraTestModule
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.CORE_COLLECTIONS)
internal class DbProductBasedCollectionTest {
    @get:Rule
    val rule: FaireTestRule = BackendComponentTestRule.Builder()
        .withEntities(DbBrand::class)
        .addModules(BackendDbInfraTestModule)
        .withClassUnderTest(DbProductBasedCollection.Factory::class, DbProductBasedCollectionItem.Factory::class)
        .build()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var dbProductBasedCollectionFactory: DbProductBasedCollection.Factory

    @Inject
    private lateinit var dbProductBasedCollectionItemFactory: DbProductBasedCollectionItem.Factory

    @Inject
    private lateinit var clock: TestClock

    private lateinit var brandToken: Token<BRAND>
    private lateinit var productToken: Token<PRODUCT>

    @Before
    fun setup() {
        val (bt, pt) = transactor.callPrimary { session ->
            val dbBrand = BrandComponentTestFixture.create(session = session, name = "Test Brand")
            val dbProduct = ProductComponentTestFixture.create(
                session = session,
                brandToken = dbBrand.token,
                name = "Test Product",
            )
            for (size in listOf("S", "M", "L")) {
                ProductOptionComponentTestFixture.create(
                    session = session,
                    brandToken = dbBrand.token,
                    productToken = dbProduct.token,
                    name = size,
                    productVariations = listOf(ProductOptionEvent.ProductVariation(name = "Size", value = size)),
                )
            }
            dbBrand.token to dbProduct.token
        }
        brandToken = bt
        productToken = pt
    }

    @Test
    fun store() {
        val testName = "New Product Based Collection"
        val testDescription = "This Product Based Collection is awesome"

        val (productBasedCollectionId, someOptions) = transactor.callPrimary { session ->
            val dbBrand = BrandQueries.findByToken(session, brandToken)
            val dbProduct = ProductQueries.findByToken(session, productToken)
            fun findOption(size: String): DbBackendProductOption {
                return dbProduct.getNonDeletedOptions().single { it.getSizeVariationValue() == size }
            }

            val someOptions = listOf("S", "L")
                .map { findOption(it) }
            val optionsOrPrepacks = someOptions
                .map { Either.Left<DbBackendProductOption, DbBackendProductCollection>(it) }

            val dbProductBasedCollection = dbProductBasedCollectionFactory.create(
                session = session,
                state = ProductBasedCollectionState.PUBLISHED,
                type = ProductBasedCollectionType.COLLECTION,
                brand = dbBrand,
                name = testName,
                description = testDescription,
                image = null,
                bannerImage = null,
                localeKey = LocaleKey.ENGLISH,
            )
            dbProductBasedCollectionItemFactory.create(
                session = session,
                collection = dbProductBasedCollection,
                product = dbProduct,
                ordering = null,
                optionsOrPrepacks = optionsOrPrepacks,
            )
            dbProductBasedCollection.id to someOptions
        }

        transactor.callPrimary { session ->
            val productBasedCollection = session.load(productBasedCollectionId)
            with(productBasedCollection) {
                assertThat(token.id.startsWith("pbc_")).isTrue()
                assertThat(createdAt).isEqualTo(clock.currentDateTime())
                assertThat(updatedAt).isEqualTo(clock.currentDateTime())
                assertThat(brand.token.id).isEqualTo(brandToken.id)
                assertThat(name).isEqualTo(testName)
                assertThat(description).isEqualTo(testDescription)
                assertThat(state).isEqualTo(ProductBasedCollectionState.PUBLISHED)

                val item = items.single()
                assertThat(item.product.getUntranslatedName()).isEqualTo("Test Product")
                assertThat(item.token.id).startsWith("pbci_")
                assertThat(item.options).hasSize(2)
                assertThat(item.options.map { it.optionOrPrepack.left!!.token })
                    .containsExactlyInAnyOrderElementsOf(someOptions.map { it.token })
            }
        }
    }
}
