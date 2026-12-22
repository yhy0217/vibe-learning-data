package com.faire.search

import com.faire.brands.BrandEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.data.provider.DataProviderTester
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.categories.CategoriesTestScenario
import com.faire.layout.persistence.DbLayoutImage
import com.faire.layout.users.AnonymousUserTester
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.localization.getIsoTwoLetter
import com.faire.persistence.Transactor
import com.faire.proto.data.GetLoggedOutRelatedSearchContentRequest
import com.faire.proto.data.SearchRecommendation
import com.faire.proto.languages.Language
import com.faire.scenario.TestScenarioRunner
import com.faire.search.client.utils.RequestContainerNames.DISCOVER_PAGE_CONTAINER_NAME
import com.faire.seo.providers.CombinedRelatedQueriesToImagesProvider
import com.faire.seo.providers.internal_pipeline.CategoryToQueryMappingProvider
import com.faire.seo.providers.internal_pipeline.QueryToCategoryMappingProvider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SEO)
internal class GetLoggedOutRelatedSearchContentMoreInC3Test {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var categoriesTestScenarioFactory: CategoriesTestScenario.Factory

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var stringTranslator: StringTranslator

    @Inject
    private lateinit var dataProviderTester: DataProviderTester

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var combinedRelatedQueriesToImagesProvider: CombinedRelatedQueriesToImagesProvider

    private val products: MutableList<ProductEvent> = mutableListOf()
    private lateinit var anonymousUser: AnonymousUserTester
    private lateinit var brand: BrandEvent

    private val discoverQueryString = "candles"

    @BeforeEach
    fun setup() {
        testScenarioRunner.setup(categoriesTestScenarioFactory)
        anonymousUser = anonymousUserTesterFactory.create()
        brand = testSetupHelper.createBrand(initialProductCount = 0)
        repeat(3) { index ->
            products.add(
                testSetupHelper.createProductForBrand(brand.token, name = "Candle $index", score = index.toLong()),
            )
        }
    }

    @Test
    fun `queryProductsResponse returns more in C3 from consolidated mapping and filters banned terms`() {
        assertThat(
            anonymousUser.apiGetLoggedOutRelatedSearchContent(
                GetLoggedOutRelatedSearchContentRequest(
                    query = discoverQueryString,
                    containerName = DISCOVER_PAGE_CONTAINER_NAME,
                ),
            ).moreInC3,
        ).isNull()

        dataProviderTester.loadFromFileLines<QueryToCategoryMappingProvider>(
            "US\t$discoverQueryString\thome_living|bath|bath_decor\t0\t2024-06-03 05:50:17.178544",
        )

        dataProviderTester.loadFromFileLines<CategoryToQueryMappingProvider>(
            "home_living|bath|bath_decor\tUSA\t$discoverQueryString|relatedQuery1|relatedQuery2|dropshipping",
        )

        with(
            anonymousUser.apiGetLoggedOutRelatedSearchContent(
                GetLoggedOutRelatedSearchContentRequest(
                    query = "candles",
                    containerName = DISCOVER_PAGE_CONTAINER_NAME,
                ),
            ).moreInC3,
        ) {
            assertThat(this).isNotNull()
            assertThat(this?.moreInC3CategoryName).isEqualTo("More to explore")
            assertThat(this?.moreInC3Pills!!.map { it.name }).containsExactlyInAnyOrder("relatedQuery1", "relatedQuery2")
        }
    }

    @Test
    fun `localized queryProductsResponse returns more in C3`() {
        dataProviderTester.loadFromFileLines<QueryToCategoryMappingProvider>(
            "FR\t$discoverQueryString\thome_living|bath|bath_decor\t0\t2024-06-03 05:50:17.178544",
        )

        dataProviderTester.loadFromFileLines<CategoryToQueryMappingProvider>(
            "home_living|bath|bath_decor\tFRA\t$discoverQueryString|relatedQuery1|relatedQuery2",
        )

        val moreInC3 = actionScopedRequestInformationProvider.withRequestInformationOverride(
            headers = mapOf(RequestInformation.LOCALE_OVERRIDE_HEADER_NAME to Language.FRA.getIsoTwoLetter()),
        ) {
            anonymousUser.apiGetLoggedOutRelatedSearchContent(
                GetLoggedOutRelatedSearchContentRequest(
                    query = "candles",
                    containerName = DISCOVER_PAGE_CONTAINER_NAME,
                ),
            ).moreInC3
        }

        assertThat(moreInC3).isNotNull()
        assertThat(moreInC3?.moreInC3CategoryName).isEqualTo(
            stringTranslator.get(
                LocaleKey.FRENCH,
                "layout.api.product.more-to-explore.title",
            ),
        )
        assertThat(moreInC3?.moreInC3Pills!!.map { it.name }).containsExactlyInAnyOrder("relatedQuery1", "relatedQuery2")
    }

    @Test
    fun `more in C3 returns images`() {
        dataProviderTester.loadFromFileLines<QueryToCategoryMappingProvider>(
            "US\t$discoverQueryString\thome_living|bath|bath_decor\t0\t2024-06-03 05:50:17.178544",
        )
        dataProviderTester.loadFromFileLines<CategoryToQueryMappingProvider>(
            "home_living|bath|bath_decor\tUSA\t$discoverQueryString|relatedQuery1|relatedQuery2",
        )

        val images = (0..2).map {
            testSetupHelper.createImage("image$it.png")
        }
        transactor.callPrimary { session ->
            DbLayoutImage.syncImages(session, setOf(), images.mapToSet { it })
        }

        val queryToImageToken: Map<String, Token<IMAGE>> = mapOf(
            "relatedQuery1" to images[0].token!!.toToken<IMAGE>(),
        )

        dataProviderTester.insertIntoDynamo(
            dataProvider = combinedRelatedQueriesToImagesProvider,
            keyToValue = queryToImageToken,
        )

        val moreInC3 = anonymousUser.apiGetLoggedOutRelatedSearchContent(
            GetLoggedOutRelatedSearchContentRequest(
                query = "candles",
                containerName = DISCOVER_PAGE_CONTAINER_NAME,
            ),
        ).moreInC3

        assertThat(moreInC3).isNotNull()
        assertThat(moreInC3?.moreInC3Terms).isEmpty()
        assertThat(moreInC3?.moreInC3CategoryName).isEqualTo("More to explore")
        assertThat(moreInC3?.moreInC3Pills).containsExactlyElementsOf(
            listOf(
                SearchRecommendation(name = "relatedQuery1", image = images[0]),
                SearchRecommendation(name = "relatedQuery2", image = null),
            ),
        )
    }

    @Test
    fun `request ID is returned`() {
        val requestId = anonymousUser.apiGetLoggedOutRelatedSearchContent(
            GetLoggedOutRelatedSearchContentRequest(
                query = "candles",
                containerName = DISCOVER_PAGE_CONTAINER_NAME,
            ),
        ).requestId

        assertThat(requestId).isNotNull()
    }
}
