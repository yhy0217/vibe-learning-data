package com.faire.catalogs.replication

import com.faire.api.isIllegalArgumentException
import com.faire.brand.createBrandMilestone
import com.faire.brand.updateBrandMilestone
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.BrandMilestoneQueries
import com.faire.catalogs.persistence.replicated.entities.DbCatalogBrandMilestoneTable
import com.faire.common.StatefulFakeTokenGenerator
import com.faire.common.TokenType
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.UserMilestone.BrandMilestone.HAS_DISMISSED_BRAND_TAGS_ALERT_BANNER
import com.faire.proto.data.UserMilestone.BrandMilestone.HAS_SEEN_PRODUCT_BASED_COLLECTIONS
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class BrandMilestoneEventConsumerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var tokenGenerator: StatefulFakeTokenGenerator

    @Test
    fun `upserting brand milestones replicate correctly`() {
        val brandMilestone = serviceEventFixture.createBrandMilestone(
            brandToken = tokenGenerator.generateToken(TokenType.BRAND),
            brandMilestone = HAS_SEEN_PRODUCT_BASED_COLLECTIONS,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbEntry = BrandMilestoneQueries.getOrNull(
                session = session,
                brandToken = brandMilestone.brandToken,
                brandMilestone = brandMilestone.brandMilestone,
            )!!
            with(dbEntry) {
                assertThat(brandToken).isEqualTo(brandMilestone.brandToken)
                assertThat(brandMilestone.brandMilestone).isEqualTo(brandMilestone.brandMilestone)
                assertThat(count).isEqualTo(1)
            }
        }

        serviceEventFixture.updateBrandMilestone(
            brandMilestone.brandToken,
            brandMilestone.brandMilestone,
        ) { event ->
            event.copy(
                count = 2,
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val dbEntry = BrandMilestoneQueries.getOrNull(
                session = session,
                brandToken = brandMilestone.brandToken,
                brandMilestone = brandMilestone.brandMilestone,
            )!!
            with(dbEntry) {
                assertThat(brandToken).isEqualTo(brandMilestone.brandToken)
                assertThat(brandMilestone.brandMilestone).isEqualTo(brandMilestone.brandMilestone)
                assertThat(count).isEqualTo(2)
            }
        }
    }

    @Test
    fun `events with unsupported values are ignored`() {
        val brandMilestone = serviceEventFixture.createBrandMilestone(
            brandToken = tokenGenerator.generateToken(TokenType.BRAND),
            brandMilestone = HAS_DISMISSED_BRAND_TAGS_ALERT_BANNER, // not in CatalogsBrandMilestones.ALLOWED_MILESTONES
        )

        assertThatThrownBy {
            // the Queries object should disallow querying milestones not on the list
            transactor.callPrimaryReadOnly { session ->
                BrandMilestoneQueries.getOrNull(
                    session,
                    brandMilestone.brandToken,
                    brandMilestone.brandMilestone,
                )!!
            }
        }.isIllegalArgumentException()

        transactor.callPrimaryReadOnly { session ->
            // directly query, because the query object disallows querying milestones not on the list (see above check)
            val dbEntry = session.createYawnCriteria(DbCatalogBrandMilestoneTable) { milestone ->
                addEq(milestone.brandMilestone, brandMilestone.brandMilestone)
                addEq(milestone.brandToken, brandMilestone.brandToken)
            }.uniqueResult()
            assertThat(dbEntry).isNull()
        }
    }
}
