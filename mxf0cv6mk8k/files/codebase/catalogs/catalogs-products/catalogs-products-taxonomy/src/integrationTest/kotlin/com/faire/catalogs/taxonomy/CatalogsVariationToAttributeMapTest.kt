package com.faire.catalogs.taxonomy

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogProductVariationMapEntryAttribute
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogProductVariationMapEntryAttributeTable
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyAttributeTable
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.common.toToken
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
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsVariationToAttributeMapTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var taxonomyTypeTestUtils: ReplicatedTaxonomyTypeTestUtils

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var entityFactory: DbCatalogProductVariationMapEntryAttribute.Factory

    private lateinit var brand: BrandEvent
    private lateinit var adminUser: AdminUserTester

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        taxonomyTypeTestUtils.createTaxonomiesForTest()
        adminUser = adminUserTesterFactory.create(
            additionalRoles = listOf(UserRole.TAXONOMY_EDITOR),
        )

        // Create attribute and values
        adminUser.createTaxonomyAttributeValues(
            attributeName = "Color",
            attributeValues = listOf("Red", "Green", "Blue"),
        )
    }

    @Test
    fun `product variation map entry attributes can be set and get`() {
        // Create product with variation
        val product = productBuilderProvider.get()
            .addVariations("colour", "red", "blue")
            .setTaxonomyType("Bath Caddy")
            .build(brand)

        // Write map table
        transactor.callPrimary { session ->
            val dbProductReference = ProductQueries.referenceByToken(session, product.token!!.toToken())
            val taxonomyAttribute = session.withoutIndexChecking {
                session.createYawnCriteria(
                    DbCatalogTaxonomyAttributeTable,
                ) { attributes ->
                    addEq(attributes.name, "Color")
                }.uniqueResult()
            }
            entityFactory.create(
                session = session,
                product = dbProductReference,
                productVariationName = "colour",
                taxonomyAttribute = taxonomyAttribute!!,
            )
        }

        // Read map table
        transactor.callPrimaryReadOnly { session ->
            val dbMapping = session.withoutIndexChecking {
                session.createYawnCriteria(DbCatalogProductVariationMapEntryAttributeTable).list().single()
            }

            with(dbMapping) {
                assertThat(productVariationName).isEqualTo("colour")
                assertThat(taxonomyAttribute.name).isEqualTo("Color")
                assertThat(taxonomyAttribute.attributeValues.map { it.value })
                    .containsExactlyInAnyOrder("Red", "Green", "Blue")
            }
        }
    }
}
