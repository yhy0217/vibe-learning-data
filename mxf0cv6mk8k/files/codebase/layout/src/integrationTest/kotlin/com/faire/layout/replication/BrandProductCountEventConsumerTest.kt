package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.DbBrandProductCount
import com.faire.layout.persistence.DbBrandProductCountTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.CountType
import com.faire.proto.data.CategoryTreeType
import com.faire.proto.data.UserGroup
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PREORDERS)
internal class BrandProductCountEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `publish create and update events`() {
        val brandToken = Token.generate<BRAND>()
        testSetupHelper.createBrandProductCount(
            brandToken = brandToken,
            countType = CountType.PUBLISHED,
            identifier = null,
            categoryTreeType = null,
            categoryTreeUserGroup = null,
            totalCount = 42L,
        )

        transactor.callReplicaReadOnly { session ->
            val brandProductCount = session.createYawnCriteria(DbBrandProductCountTable) { entity ->
                addEq(entity.cid.brandToken, brandToken)
                addEq(entity.cid.countType, CountType.PUBLISHED)
                addEq(entity.cid.identifier, "")
                addEq(entity.cid.categoryTreeTypeValue, 0)
                addEq(entity.cid.categoryTreeUserGroupValue, 0)
            }.uniqueResult()

            with(brandProductCount!!) {
                assertThat(cid.brandToken).isEqualTo(brandToken)
                assertThat(cid.countType).isEqualTo(CountType.PUBLISHED)
                assertThat(cid.identifier).isEqualTo("")
                assertThat(categoryTreeType).isNull()
                assertThat(categoryTreeUserGroup).isEqualTo(UserGroup.USER_GROUP_UNKNOWN)
                assertThat(totalCount).isEqualTo(42L)
                assertThat(version).isEqualTo(0L)
                assertThat(sourceVersion).isEqualTo(0L)
            }
        }

        val key = DbBrandProductCount.BrandProductCountId(
            brandToken = brandToken,
            countType = CountType.PUBLISHED,
            categoryTreeTypeValue = 0,
            categoryTreeUserGroupValue = 0,
            identifier = "",
        )

        testSetupHelper.updateBrandProductCount(key) { event ->
            event.copy(
                totalCount = 100L,
                version = event.version + 1,
            )
        }

        transactor.callReplicaReadOnly { session ->
            val brandProductCount = session.createYawnCriteria(DbBrandProductCountTable) { entity ->
                addEq(entity.cid.brandToken, brandToken)
                addEq(entity.cid.countType, CountType.PUBLISHED)
                addEq(entity.cid.identifier, "")
                addEq(entity.cid.categoryTreeTypeValue, 0)
                addEq(entity.cid.categoryTreeUserGroupValue, 0)
            }.uniqueResult()

            with(brandProductCount!!) {
                assertThat(cid.brandToken).isEqualTo(brandToken)
                assertThat(cid.countType).isEqualTo(CountType.PUBLISHED)
                assertThat(cid.identifier).isEqualTo("")
                assertThat(categoryTreeType).isNull()
                assertThat(categoryTreeUserGroup).isEqualTo(UserGroup.USER_GROUP_UNKNOWN)
                assertThat(totalCount).isEqualTo(100L)
                assertThat(version).isEqualTo(1)
                assertThat(sourceVersion).isEqualTo(1)
            }
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `publish event with season preorderable identifier`() {
        val brandToken = Token.generate<BRAND>()
        testSetupHelper.createBrandProductCount(
            brandToken = brandToken,
            countType = CountType.SEASON_PREORDERABLE,
            identifier = "summer_2024|women|apparel_2",
            categoryTreeType = CategoryTreeType.CONTROL,
            categoryTreeUserGroup = UserGroup.APPAREL,
            totalCount = 25L,
        )

        transactor.callReplicaReadOnly { session ->
            val brandProductCount = session.createYawnCriteria(DbBrandProductCountTable) { entity ->
                addEq(entity.cid.brandToken, brandToken)
                addEq(entity.cid.countType, CountType.SEASON_PREORDERABLE)
                addEq(entity.cid.identifier, "summer_2024|women|apparel_2")
                addEq(entity.cid.categoryTreeTypeValue, CategoryTreeType.CONTROL.value)
                addEq(entity.cid.categoryTreeUserGroupValue, UserGroup.APPAREL.value)
            }.uniqueResult()

            with(brandProductCount!!) {
                assertThat(cid.brandToken).isEqualTo(brandToken)
                assertThat(cid.countType).isEqualTo(CountType.SEASON_PREORDERABLE)
                assertThat(cid.identifier).isEqualTo("summer_2024|women|apparel_2")
                assertThat(categoryTreeType).isEqualTo(CategoryTreeType.CONTROL)
                assertThat(categoryTreeUserGroup).isEqualTo(UserGroup.APPAREL)
                assertThat(totalCount).isEqualTo(25L)
                assertThat(version).isEqualTo(0L)
                assertThat(sourceVersion).isEqualTo(0L)
            }
        }
    }
}
