package com.faire.brand_product_tags

import com.faire.brand.BrandBuilderBuildEntitiesTestModule
import com.faire.brand.BrandBuilderBuildFeatureTestModule
import com.faire.catalogs.brand_product_tags.createBrandProductTag
import com.faire.catalogs.brand_product_tags.updateBrandProductTag
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.ServiceEventFixtureModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.DbBackendBrandProductTag
import com.faire.product.DbBackendBrandProductTagRelation
import com.faire.product.DbBackendBrandProductTagRelationTable
import com.faire.proto.data.Brand
import com.faire.test.BrandBuilder
import com.faire.test.feature.FeatureTestModule
import com.faire.test.feature.testers.AdminUserTestersTestModule
import com.faire.test.feature.testers.UserTestersTestModule
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PRODUCT_TAGS)
@MiskTest(startService = true)
internal class BackendBrandProductTagEventConsumerTest {
    @MiskTestModule
    private val module = BackendBrandProductTagEventConsumerTestModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    private lateinit var brand: Brand

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
    }

    @Test
    fun `upserting brand product tag works correctly`() {
        val tagName = "first_tag"

        val createdTag = serviceEventFixture.createBrandProductTag(
            brandToken = brand.token!!.toToken(),
            tagName = tagName,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbBrandProductTag = BackendBrandProductTagQueries.findByToken(session, createdTag.token)
            assertThat(dbBrandProductTag.name).isEqualTo(tagName)
            assertThat(dbBrandProductTag.brandToken.id).isEqualTo(brand.token)
            assertThat(dbBrandProductTag.deleted).isFalse()
            assertThat(dbBrandProductTag.sourceVersion).isEqualTo(0)
            assertThat(dbBrandProductTag.token).isEqualTo(createdTag.token)
        }

        val newTagName = "second_tag"

        serviceEventFixture.updateBrandProductTag(createdTag.token) { event ->
            event.copy(
                name = newTagName,
                version = 10,
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val dbBrandProductTag = BackendBrandProductTagQueries.findByToken(session, createdTag.token)
            assertThat(dbBrandProductTag.name).isEqualTo(newTagName)
            assertThat(dbBrandProductTag.brandToken.id).isEqualTo(brand.token)
            assertThat(dbBrandProductTag.deleted).isFalse()
            assertThat(dbBrandProductTag.sourceVersion).isEqualTo(10)
            assertThat(dbBrandProductTag.token).isEqualTo(createdTag.token)

            val tagRelations = session.createYawnCriteria(DbBackendBrandProductTagRelationTable).list()
            assertThat(tagRelations).isEmpty()
        }
    }

    @Test
    fun `accent-different tag names on the same brand replicate without collision`() {
        val accentedTag = serviceEventFixture.createBrandProductTag(
            brandToken = brand.token!!.toToken(),
            tagName = "térmico",
        )

        val unaccentedTag = serviceEventFixture.createBrandProductTag(
            brandToken = brand.token!!.toToken(),
            tagName = "termico",
        )

        transactor.callPrimaryReadOnly { session ->
            val accentedDbTag = BackendBrandProductTagQueries.findByToken(session, accentedTag.token)
            assertThat(accentedDbTag.name).isEqualTo("térmico")
            assertThat(accentedDbTag.brandToken.id).isEqualTo(brand.token)

            val unaccentedDbTag = BackendBrandProductTagQueries.findByToken(session, unaccentedTag.token)
            assertThat(unaccentedDbTag.name).isEqualTo("termico")
            assertThat(unaccentedDbTag.brandToken.id).isEqualTo(brand.token)
        }
    }
}

private object BackendBrandProductTagEventConsumerTestModule : FeatureTestModule(
    entityRoots = setOf(DbBackendBrandProductTag::class, DbBackendBrandProductTagRelation::class),
    includes = listOf(
        BrandProductTagPersistenceModule,
        ServiceEventFixtureModule,
        BrandBuilderBuildFeatureTestModule,
        BrandBuilderBuildEntitiesTestModule,
        UserTestersTestModule,
        AdminUserTestersTestModule,
    ),
)
