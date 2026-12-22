package com.faire.search

import com.faire.common.TokenType.IMAGE
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.data.provider.DataProviderTester
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.DbLayoutImage
import com.faire.layout.users.AnonymousUserTester
import com.faire.persistence.Transactor
import com.faire.proto.data.GetLoggedOutRelatedSearchContentRequest
import com.faire.proto.data.Image
import com.faire.proto.data.SearchRecommendation
import com.faire.search.client.utils.RequestContainerNames.DISCOVER_PAGE_CONTAINER_NAME
import com.faire.seo.providers.CombinedRelatedQueriesToImagesProvider
import com.faire.seo.providers.internal_pipeline.RelatedQueryProviderV4
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SEO)
internal class GetLoggedOutRelatedSearchContentRelatedSearchPillsTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var dataProviderTester: DataProviderTester

    @Inject
    private lateinit var combinedRelatedQueriesToImagesProvider: CombinedRelatedQueriesToImagesProvider

    @Test
    fun `logged out related search content returns related search pills`() {
        val relatedQueries = (0..8).map { "relatedQuery$it" }
        val images = (0..5).map { testSetupHelper.createImage("image$it.png") }

        transactor.callPrimary { session ->
            DbLayoutImage.syncImages(session, setOf(), images.mapToSet { it })
        }

        val queryToImageToken = relatedQueries.take(6).mapIndexed { index, query ->
            query to images[index].token!!.toToken<IMAGE>()
        }.toMap()

        dataProviderTester.insertIntoDynamo(
            dataProvider = combinedRelatedQueriesToImagesProvider,
            keyToValue = queryToImageToken,
        )

        dataProviderTester.loadFromFileLines<RelatedQueryProviderV4>(
            "test\tUSA\tENG\t" + relatedQueries.joinToString(","),
        )

        val anonymousUser = anonymousUserTesterFactory.create()
        val response = anonymousUser.apiGetLoggedOutRelatedSearchContent(
            GetLoggedOutRelatedSearchContentRequest(
                query = "test",
                containerName = DISCOVER_PAGE_CONTAINER_NAME,
            ),
        )

        val expectedPills = buildExpectedSearchPills(relatedQueries, images)
        assertThat(response.relatedSearchTermsPills).containsExactlyInAnyOrderElementsOf(expectedPills)
    }

    private fun buildExpectedSearchPills(queries: List<String>, images: List<Image>): List<SearchRecommendation> {
        return queries.mapIndexed { index, query ->
            SearchRecommendation(
                name = query,
                image = if (index < images.size) images[index] else null,
            )
        }
    }
}
