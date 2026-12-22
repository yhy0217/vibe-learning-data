package com.faire.layout.actions.seo

import com.faire.api.BadRequestException
import com.faire.api.NotFoundException
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.users.AnonymousUserTester
import com.faire.vendor.amazon.dynamodb.DynamoDBKeySchema
import com.faire.vendor.amazon.dynamodb.DynamoDBTableFactory
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SEO)
internal class AeoContentActionTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    private lateinit var dynamoDBTableFactory: DynamoDBTableFactory

    @BeforeEach
    fun setUp() {
        dynamoDBTableFactory.createTable(
            tableName = "layout.aeo_modules_for_category_pages",
            key = DynamoDBKeySchema(
                partitionKeyName = "category_path_identifier",
                sortKeyName = "module_id",
            ),
        )
    }

    @Test
    fun `getCategoryContentModules returns empty list when no modules exist`() {
        val anonymousUser = anonymousUserTesterFactory.create()

        val response = anonymousUser.getCategoryContentModules(
            navigationPathIdentifier = "home_living|bath|bath_decor",
        )

        assertThat(response.contentModules).isEmpty()
    }

    @Test
    fun `getArticle throws NotFoundException when no article matches urlIdentifier and locale`() {
        val anonymousUser = anonymousUserTesterFactory.create()

        assertThatThrownBy {
            anonymousUser.getArticle(urlIdentifier = "/home_living/bath/does-not-exist")
        }
            .isInstanceOf(NotFoundException::class.java)
            .hasMessageContaining("/home_living/bath/does-not-exist")
    }

    @Test
    fun `getArticleMetadataPage throws BadRequestException when pageNumber is zero`() {
        val anonymousUser = anonymousUserTesterFactory.create()

        assertThatThrownBy {
            anonymousUser.getArticleMetadataPage(pageNumber = 0)
        }
            .isInstanceOf(BadRequestException::class.java)
            .hasMessageContaining("pageNumber")
    }

    @Test
    fun `getArticleMetadataPageByCategory throws BadRequestException when pageNumber is negative`() {
        val anonymousUser = anonymousUserTesterFactory.create()

        assertThatThrownBy {
            anonymousUser.getArticleMetadataPageByCategory(pageNumber = -1, category = "Home decor")
        }
            .isInstanceOf(BadRequestException::class.java)
            .hasMessageContaining("pageNumber")
    }
}
