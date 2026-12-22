package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.persistence.Transactor
import com.faire.product.CountType
import com.faire.proto.data.CategoryTreeType
import com.faire.proto.data.UserGroup
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val SEASON_IDENTIFIER = "summer_2024|women|apparel_2"

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class BrandProductCountQueriesTest {
    @MiskTestModule val module = TestLayoutAppModule()

    @Inject private lateinit var testSetupHelper: TestSetupHelper
    @Inject private lateinit var transactor: Transactor

    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setUp() {
        brandToken = Token.generate()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `getPublishedProductsCount reads the canonical row when legacy PUBLISHED rows exist`() {
        createPublishedCount(categoryTreeType = null, userGroup = null, identifier = null, totalCount = 1117L)
        createPublishedCount(
            categoryTreeType = CategoryTreeType.CONTROL,
            userGroup = UserGroup.ALL_USERS,
            identifier = null,
            totalCount = 0L,
        )
        createPublishedCount(
            categoryTreeType = CategoryTreeType.SANDBOX,
            userGroup = UserGroup.CORE,
            identifier = null,
            totalCount = 1715L,
        )
        createPublishedCount(
            categoryTreeType = CategoryTreeType.CONTROL,
            userGroup = UserGroup.APPAREL,
            identifier = SEASON_IDENTIFIER,
            totalCount = 21L,
        )

        assertThat(publishedProductsCount()).isEqualTo(1117L)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `getPublishedProductsCount ignores rows that differ from the canonical row in a single key field`() {
        createPublishedCount(categoryTreeType = null, userGroup = null, identifier = null, totalCount = 119L)
        createPublishedCount(
            categoryTreeType = null,
            userGroup = null,
            identifier = SEASON_IDENTIFIER,
            totalCount = 1L,
        )
        createPublishedCount(
            categoryTreeType = CategoryTreeType.CONTROL,
            userGroup = null,
            identifier = null,
            totalCount = 2L,
        )
        createPublishedCount(
            categoryTreeType = null,
            userGroup = UserGroup.ALL_USERS,
            identifier = null,
            totalCount = 3L,
        )

        assertThat(publishedProductsCount()).isEqualTo(119L)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `getPublishedProductsCount ignores a legacy row with a higher local version than the canonical row`() {
        createPublishedCount(categoryTreeType = null, userGroup = null, identifier = null, totalCount = 2905L)
        createPublishedCount(
            categoryTreeType = CategoryTreeType.CONTROL,
            userGroup = UserGroup.ALL_USERS,
            identifier = null,
            totalCount = 2997L,
        )
        val legacyKey = DbBrandProductCount.BrandProductCountId(
            brandToken = brandToken,
            countType = CountType.PUBLISHED,
            categoryTreeTypeValue = CategoryTreeType.CONTROL.value,
            categoryTreeUserGroupValue = UserGroup.ALL_USERS.value,
            identifier = "",
        )
        testSetupHelper.updateBrandProductCount(legacyKey) { it.copy(totalCount = 0L, version = it.version + 1) }
        testSetupHelper.updateBrandProductCount(legacyKey) { it.copy(totalCount = 3000L, version = it.version + 1) }

        assertThat(publishedProductsCount()).isEqualTo(2905L)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `getPublishedProductsCount is null when the brand only has legacy PUBLISHED rows`() {
        createPublishedCount(
            categoryTreeType = CategoryTreeType.CONTROL,
            userGroup = UserGroup.ALL_USERS,
            identifier = null,
            totalCount = 5L,
        )
        createPublishedCount(
            categoryTreeType = CategoryTreeType.SANDBOX,
            userGroup = UserGroup.CORE,
            identifier = null,
            totalCount = 7L,
        )

        assertThat(publishedProductsCount()).isNull()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `getPublishedProductsCount ignores other count types and other brands`() {
        testSetupHelper.createBrandProductCount(
            brandToken = brandToken,
            countType = CountType.ACTIVE,
            identifier = null,
            categoryTreeType = null,
            categoryTreeUserGroup = null,
            totalCount = 9L,
        )
        testSetupHelper.createBrandProductCount(
            brandToken = Token.generate(),
            countType = CountType.PUBLISHED,
            identifier = null,
            categoryTreeType = null,
            categoryTreeUserGroup = null,
            totalCount = 11L,
        )

        assertThat(publishedProductsCount()).isNull()
    }

    private fun createPublishedCount(
        categoryTreeType: CategoryTreeType?,
        userGroup: UserGroup?,
        identifier: String?,
        totalCount: Long,
    ) {
        testSetupHelper.createBrandProductCount(
            brandToken = brandToken,
            countType = CountType.PUBLISHED,
            identifier = identifier,
            categoryTreeType = categoryTreeType,
            categoryTreeUserGroup = userGroup,
            totalCount = totalCount,
        )
    }

    private fun publishedProductsCount(): Long? {
        return transactor.callPrimaryReadOnly { session ->
            BrandProductCountQueries.getPublishedProductsCount(session, brandToken)?.totalCount
        }
    }
}
