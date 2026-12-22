package com.faire.catalogs.persistence

import com.faire.address.Country
import com.faire.brand.createBrand
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductImageJoin
import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionImageJoin
import com.faire.catalogs.persistence.queries.CatalogsImageParentQueries
import com.faire.catalogs.persistence.queries.ImageQueries
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.persistence.service.ProjectedImageParentFinder
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.entity_version.child_entity.ParentEntityVersion
import com.faire.images.createImage
import com.faire.persistence.DbDisplayableEntity
import com.faire.persistence.DbImageEntity
import com.faire.persistence.DisplayableEntityFinder
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.measurements.Measurements
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test
import kotlin.reflect.KClass

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_IMAGE_MANAGEMENT)
internal class ProjectedImageParentFinderTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var finders:
        Set<@JvmSuppressWildcards DisplayableEntityFinder<DbDisplayableEntity<DbImageEntity>, DbImageEntity>>

    @Inject
    private lateinit var projectedFinders: Set<ProjectedImageParentFinder>

    @Test
    fun `finds linked products and options at their current versions plus the products of linked options`() {
        val brand = serviceEventFixture.createBrand()
        val linkedProduct = productBuilderProvider.get().setProductOptions(twoOptions()).build(brand)
        val productOfLinkedOption = productBuilderProvider.get().setProductOptions(twoOptions()).build(brand)
        val imageToken = createImage()
        transactor.callPrimary { session ->
            DbCatalogProductImageJoin.syncImageTokens(session, linkedProduct.productToken(), listOf(imageToken))
            for (optionToken in listOf(linkedProduct.firstOptionToken(), productOfLinkedOption.firstOptionToken())) {
                DbCatalogProductOptionImageJoin.syncImageTokens(session, optionToken, listOf(imageToken))
            }
        }

        transactor.callPrimaryReadOnly { session ->
            val image = ImageQueries.findByToken(session, imageToken)
            val linkedProductVersion = productVersion(session, linkedProduct.productToken())

            assertThat(finderFor(DbCatalogProduct::class).findParentVersionsByImage(session, image))
                .containsExactly(linkedProductVersion)
            assertThat(finderFor(DbCatalogProductOption::class).findParentVersionsByImage(session, image))
                .containsExactlyInAnyOrder(
                    optionVersion(session, linkedProduct.firstOptionToken()),
                    optionVersion(session, productOfLinkedOption.firstOptionToken()),
                    linkedProductVersion,
                    productVersion(session, productOfLinkedOption.productToken()),
                )
        }
    }

    @Test
    fun `queries return every parent when the parents span more than one page`() {
        val brand = serviceEventFixture.createBrand()
        val products = List(2) { productBuilderProvider.get().setProductOptions(twoOptions()).build(brand) }
        val imageToken = createImage()
        transactor.callPrimary { session ->
            for (product in products) {
                DbCatalogProductImageJoin.syncImageTokens(session, product.productToken(), listOf(imageToken))
                DbCatalogProductOptionImageJoin.syncImageTokens(session, product.firstOptionToken(), listOf(imageToken))
            }
        }
        val productTokens = products.map { it.productToken() }

        transactor.callPrimaryReadOnly { session ->
            val productsByImage = CatalogsImageParentQueries.findProductVersionsByImageTokens(
                session = session,
                imageTokens = setOf(imageToken),
                pageSize = 1,
            )
            val optionsByImage = CatalogsImageParentQueries.findOptionVersionsByImageTokens(
                session = session,
                imageTokens = setOf(imageToken),
                pageSize = 1,
            )
            val productsByToken = CatalogsImageParentQueries.findProductVersionsByTokens(
                session = session,
                productTokens = productTokens.toSet(),
                pageSize = 1,
            )

            assertThat(productsByImage.map { it.first }).containsExactlyInAnyOrderElementsOf(productTokens)
            assertThat(optionsByImage.map { it.token })
                .containsExactlyInAnyOrderElementsOf(products.map { it.firstOptionToken() })
            assertThat(productsByToken.map { it.first }).containsExactlyInAnyOrderElementsOf(productTokens)
        }
    }

    @Test
    fun `finds the parents of every image when looking up several images at once`() {
        val brand = serviceEventFixture.createBrand()
        val product = productBuilderProvider.get().setProductOptions(twoOptions()).build(brand)
        val otherProduct = productBuilderProvider.get().setProductOptions(twoOptions()).build(brand)
        val productImageToken = createImage()
        val optionImageToken = createImage()
        val unlinkedImageToken = createImage()
        transactor.callPrimary { session ->
            DbCatalogProductImageJoin.syncImageTokens(session, product.productToken(), listOf(productImageToken))
            DbCatalogProductOptionImageJoin.syncImageTokens(
                session,
                otherProduct.firstOptionToken(),
                listOf(optionImageToken),
            )
        }
        val imageTokens = setOf(productImageToken, optionImageToken, unlinkedImageToken)

        transactor.callPrimaryReadOnly { session ->
            val productFinder = projectedFinderFor(DbCatalogProduct::class)
            val optionFinder = projectedFinderFor(DbCatalogProductOption::class)

            assertThat(productFinder.findParentVersionsByImageTokens(session, imageTokens))
                .containsExactly(productVersion(session, product.productToken()))
            assertThat(optionFinder.findParentVersionsByImageTokens(session, imageTokens)).containsExactlyInAnyOrder(
                optionVersion(session, otherProduct.firstOptionToken()),
                productVersion(session, otherProduct.productToken()),
            )
        }
    }

    @Test
    fun `finds no parents for an image nothing links`() {
        val imageToken = createImage()

        transactor.callPrimaryReadOnly { session ->
            val image = ImageQueries.findByToken(session, imageToken)

            assertThat(finderFor(DbCatalogProduct::class).findParentVersionsByImage(session, image)).isEmpty()
            assertThat(finderFor(DbCatalogProductOption::class).findParentVersionsByImage(session, image)).isEmpty()
        }
    }

    private fun finderFor(
        entityClass: KClass<*>,
    ): DisplayableEntityFinder<DbDisplayableEntity<DbImageEntity>, DbImageEntity> {
        return finders.single { it.entityClass == entityClass }
    }

    private fun projectedFinderFor(entityClass: KClass<*>): ProjectedImageParentFinder {
        return projectedFinders.single { it.entityClass == entityClass }
    }

    private fun createImage(): Token<IMAGE> {
        val imageToken = Token.generate<IMAGE>()
        serviceEventFixture.createImage(Image(token = imageToken.id, url = "https://example.com/$imageToken.jpg"))
        return imageToken
    }

    private fun twoOptions(): List<ProductOption> {
        return listOf("S", "M").map { size ->
            ProductOption(
                name = size,
                variations = listOf(ProductVariation("size", size)),
                prices = listOf(
                    ProductOption.Price(
                        geoConstraint = GeoConstraint(country = Country.USA.iso3166alpha3),
                        wholesalePrice = moneyOf(20_00L, USD),
                        retailPrice = moneyOf(40_00L, USD),
                    ),
                ),
                brandCode = "SKU-$size",
                measurements = Measurements(),
            )
        }
    }

    private fun Product.productToken(): Token<PRODUCT> = token!!.toToken()

    private fun Product.firstOptionToken(): Token<PRODUCT_OPTION> = options.first().token!!.toToken()

    private fun productVersion(session: ReadSession, token: Token<PRODUCT>): ParentEntityVersion<*> {
        return ParentEntityVersion(DbCatalogProduct::class, token, ProductQueries.findByToken(session, token).version)
    }

    private fun optionVersion(session: ReadSession, token: Token<PRODUCT_OPTION>): ParentEntityVersion<*> {
        val version = ProductOptionQueries.findByToken(session, token).version
        return ParentEntityVersion(DbCatalogProductOption::class, token, version)
    }
}
