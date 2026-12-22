package com.faire.catalogs.persistence

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.client.events.BrandProductTagEvent
import com.faire.catalogs.persistence.entities.DbCatalogBrandProductTag
import com.faire.catalogs.persistence.entities.DbCatalogBrandProductTagRelation
import com.faire.catalogs.persistence.entities.DbCatalogBrandProductTagTable
import com.faire.catalogs.test.brands.BrandBuilder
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
internal class DbCatalogBrandProductTagTest {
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
    fun `creating or updating brand product tag populates events correctly`() {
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

        val events = eventBus.takeEvents<BrandProductTagEvent>()
        assertThat(events).hasSize(2)

        with(events.single { it.token == tagToken }) {
            assertThat(name).isEqualTo("tshirt")
            assertThat(deleted).isFalse()
        }

        with(events.single { it.token == tagToken2 }) {
            assertThat(name).isEqualTo("clothing")
            assertThat(deleted).isFalse()
        }

        transactor.callPrimary { session ->
            val brandProductTag = session.createYawnCriteria(DbCatalogBrandProductTagTable) { productTag ->
                addEq(productTag.token, tagToken)
            }.uniqueResult()!!
            brandProductTag.deleted = true
        }

        val updateEvents = eventBus.takeEvents<BrandProductTagEvent>()
        assertThat(updateEvents).hasSize(1)

        with(updateEvents.single()) {
            assertThat(token).isEqualTo(tagToken)
            assertThat(name).isEqualTo("tshirt")
            assertThat(deleted).isTrue()
        }
    }
}
