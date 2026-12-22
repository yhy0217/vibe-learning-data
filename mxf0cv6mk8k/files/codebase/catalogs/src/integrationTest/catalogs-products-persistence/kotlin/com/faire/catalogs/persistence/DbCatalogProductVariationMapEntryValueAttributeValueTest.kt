package com.faire.catalogs.persistence

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogProductVariationMapEntryValueAttributeValue
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyAttributeValueTable
import com.faire.catalogs.taxonomy.ProductVariationMapEntryValueAttributeValueEvent
import com.faire.catalogs.taxonomy.createTaxonomyAttributeValues
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.ProductBuilder
import com.faire.proto.data.UserRole
import com.faire.taxonomy.ReplicatedTaxonomyTypeTestUtils
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS)
internal class DbCatalogProductVariationMapEntryValueAttributeValueTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var taxonomyTypeTestUtils: ReplicatedTaxonomyTypeTestUtils

    @Inject
    private lateinit var entityFactory: DbCatalogProductVariationMapEntryValueAttributeValue.Factory

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    private lateinit var brand: BrandEvent
    private lateinit var adminUser: AdminUserTester

    @BeforeEach
    fun setup() {
        brand = brandBuilderProvider.get().build()
        taxonomyTypeTestUtils.createTaxonomiesForTest()
        adminUser = adminUserTesterFactory.create(
            additionalRoles = listOf(UserRole.TAXONOMY_EDITOR),
        )
    }

    @Test
    fun `creating product syncs variation map entry value attribute values`() {
        val product = productBuilderProvider.get()
            .addVariations("colour", "red", "blue")
            .setTaxonomyType("Bath Caddy")
            .build(brand)
        val productToken = product.token!!.toToken<PRODUCT>()

        adminUser.createTaxonomyAttributeValues(
            attributeName = "Color",
            attributeValues = listOf("Red", "Green", "Blue"),
        )

        val taxonomyAttributeValueToken = transactor.callPrimary { session ->
            val taxonomyAttributeValue = session.withoutIndexChecking {
                session.createYawnCriteria(DbCatalogTaxonomyAttributeValueTable) { attributeValue ->
                    addEq(attributeValue.`value`, "Red")
                }.uniqueResult()
            }
            val dbProduct = ProductQueries.findByToken(session, product.token!!.toToken())

            entityFactory.create(
                session = session,
                product = dbProduct,
                productVariationName = "colour",
                productVariationValue = "red",
                taxonomyAttributeValue = taxonomyAttributeValue!!,
            )

            taxonomyAttributeValue.token
        }

        with(eventBus.takeEvents<ProductVariationMapEntryValueAttributeValueEvent>().single()) {
            assertThat(version).isEqualTo(0L)
            assertThat(deleted).isFalse()
            assertThat(brandToken).isEqualTo(brand.token)
            assertThat(this.productToken).isEqualTo(productToken)
            assertThat(productVariationName).isEqualTo("colour")
            assertThat(this.taxonomyAttributeValueToken).isEqualTo(taxonomyAttributeValueToken)
        }
    }
}
