package com.faire.catalogs.persistence

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.client.events.BrandProductTagRelationEvent
import com.faire.catalogs.persistence.entities.DbCatalogBrandProductTag
import com.faire.catalogs.persistence.entities.DbCatalogBrandProductTagRelation
import com.faire.catalogs.persistence.entities.DbCatalogBrandProductTagRelationTable
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_PRODUCT_TAGS)
internal class DbCatalogBrandProductTagRelationTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandProductTagFactory: DbCatalogBrandProductTag.Factory

    @Inject
    private lateinit var brandProductTagRelationFactory: DbCatalogBrandProductTagRelation.Factory

    @Inject
    private lateinit var eventBus: TestEventBus

    private lateinit var brand: BrandEvent
    private lateinit var product: Product

    @BeforeEach
    fun setup() {
        brand = brandBuilderProvider.get().build()
        product = productBuilderProvider.get().build(brand)
    }

    @Test
    fun `creating and updating a product tag relation populates events correctly`() {
        val (tagToken, tagToken2) = transactor.callPrimary { session ->
            val brandProductTag = brandProductTagFactory.create(
                session = session,
                name = "tshirt",
                brandToken = brand.token,
            )
            val brandProductTag2 = brandProductTagFactory.create(
                session = session,
                name = "clothing",
                brandToken = brand.token,
            )

            brandProductTagRelationFactory.create(
                session = session,
                productToken = product.token!!.toToken(),
                dbBrandProductTag = brandProductTag,
            )
            brandProductTagRelationFactory.create(
                session = session,
                productToken = product.token!!.toToken(),
                dbBrandProductTag = brandProductTag2,
            )

            brandProductTag.token to brandProductTag2.token
        }

        val events = eventBus.takeEvents<BrandProductTagRelationEvent>()
        assertThat(events).hasSize(2)
        assertThat(events.map { it.brandProductTagToken }).containsExactlyInAnyOrder(tagToken, tagToken2)
        assertThat(events).allSatisfy { event ->
            assertThat(event.productToken).isEqualTo(product.token!!.toToken<PRODUCT>())
            assertThat(event.deleted).isFalse()
        }

        transactor.callPrimary { session ->
            val brandProductTagRelations = session.withoutIndexChecking {
                session.createYawnCriteria(DbCatalogBrandProductTagRelationTable).list()
            }
            brandProductTagRelations.single { it.brandProductTagToken == tagToken }.apply {
                deleted = true
            }
        }

        val updateEvents = eventBus.takeEvents<BrandProductTagRelationEvent>()
        assertThat(updateEvents).hasSize(1)
        assertThat(updateEvents.single().deleted).isTrue()
    }
}
