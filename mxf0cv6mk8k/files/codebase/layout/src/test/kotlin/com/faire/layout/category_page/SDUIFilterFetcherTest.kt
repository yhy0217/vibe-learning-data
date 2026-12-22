package com.faire.layout.category_page

import com.faire.category.CategoryPathIdentifiers.INSIDER_FREE_SHIPPING
import com.faire.category.CategoryTree
import com.faire.category.CategoryTreeLocaleKeyProvider
import com.faire.category.navigation.NavigationTreeService
import com.faire.common.RetailerToken
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.IntegerFormatter
import com.faire.localization.LocaleKey
import com.faire.proto.data.Category
import com.faire.proto.data.FilterSection
import com.faire.proto.data.GetSDUIFiltersRequest
import com.faire.proto.data.PageIdentifier
import com.faire.proto.data.SearchProductsCatNavFilterSectionsResponse
import com.faire.search.BrandsCatNavClient
import com.faire.search.ProductsCatNavClient
import com.faire.search.client.utils.RequestPaginationData
import com.faire.search.filters.SearchFilterKeys
import com.faire.search.filters.SupportedCatNavFilterKey
import com.faire.search.filters.SupportedCatNavFilterKeyFactory
import io.mockk.every
import io.mockk.mockk
import io.opentracing.Tracer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.lang.reflect.Field

private val RETAILER_TOKEN = Token.generate<RETAILER>()
private val FILTER_KEYS = listOf(SearchFilterKeys.INSIDER_KEY)
private val CATNAV_FILTER_SECTIONS = listOf(
    FilterSection(displayName = CATNAV_SECTION_DISPLAY_NAME),
)

private const val INSIDER_NAVIGATION_PATH = "Insider"
private const val FORMATTED_TOTAL_RESULTS = "42"
private const val CATNAV_SECTION_DISPLAY_NAME = "Catnav Insider"
private const val CATEGORY_TREE_NAME = "test"
private const val TOTAL_RESULTS = 42L

@TagProductArea(ProductArea.SDUI)
internal class SDUIFilterFetcherTest {
    private val catNavClient = mockk<ProductsCatNavClient>()
    private val brandsCatNavClient = mockk<BrandsCatNavClient>(relaxed = true)
    private val integerFormatter = mockk<IntegerFormatter>()
    private val supportedCatNavFilterKeyFactory = mockk<SupportedCatNavFilterKeyFactory>()
    private val navigationTreeService = mockk<NavigationTreeService>()
    private val fetcher = SDUIFilterFetcher(
        catNavClient = catNavClient,
        brandsCatNavClient = brandsCatNavClient,
        integerFormatter = integerFormatter,
        supportedCatNavFilterKeyFactory = supportedCatNavFilterKeyFactory,
        tracer = mockk<Tracer>(relaxed = true),
        navigationTreeService = navigationTreeService,
    )

    @Test
    fun `getSDUIFilters returns product catnav filter sections for product-based insider category`() {
        val supportedFilterKey = mockk<SupportedCatNavFilterKey> {
            every { filterKey } returns SearchFilterKeys.INSIDER_KEY
        }
        setUpProductBasedInsiderCategory()
        every {
            supportedCatNavFilterKeyFactory.getSupportedCatNavFilterKey(SearchFilterKeys.INSIDER_KEY)
        } returns supportedFilterKey
        every { integerFormatter.format(TOTAL_RESULTS) } returns FORMATTED_TOTAL_RESULTS
        every {
            catNavClient.getProductsCatNavFilterSections(
                categoryPathIdentifier = INSIDER_FREE_SHIPPING,
                retailerToken = RETAILER_TOKEN,
                paginationData = RequestPaginationData(pageNumber = 1L, pageSize = 1L),
                filterKeys = listOf(supportedFilterKey),
            )
        } returns SearchProductsCatNavFilterSectionsResponse(
            filterSections = CATNAV_FILTER_SECTIONS,
            totalProductsCount = TOTAL_RESULTS,
        )

        val response = fetcher.getSDUIFilters(
            retailerToken = RETAILER_TOKEN,
            request = insiderFiltersRequest(),
        )

        with(response) {
            assertThat(filterSections).isEqualTo(CATNAV_FILTER_SECTIONS)
            assertThat(totalResultsCount).isEqualTo(TOTAL_RESULTS)
            assertThat(formattedTotalResultsCount).isEqualTo(FORMATTED_TOTAL_RESULTS)
        }
    }

    private fun setUpProductBasedInsiderCategory() {
        setNavigationTreeServiceDefaultProviders()
        every { navigationTreeService.getTree() } returns CategoryTree(
            localeKey = LocaleKey.ENGLISH,
            generalCategories = listOf(
                Category(
                    name = INSIDER_NAVIGATION_PATH,
                    pathIdentifier = INSIDER_FREE_SHIPPING,
                    urlId = INSIDER_NAVIGATION_PATH,
                    isProductBased = true,
                ),
            ),
            personalizedCategoriesProvider = { listOf() },
            name = CATEGORY_TREE_NAME,
        )
    }

    private fun setNavigationTreeServiceDefaultProviders() {
        setPrivateField(
            target = navigationTreeService,
            fieldName = "retailerTokenProvider",
            value = mockk<ActionScopedOptional<RetailerToken>> {
                every { getIfInScope() } returns null
            },
        )
        setPrivateField(
            target = navigationTreeService,
            fieldName = "localeKeyProvider",
            value = mockk<CategoryTreeLocaleKeyProvider> {
                every { get() } returns LocaleKey.ENGLISH
            },
        )
    }

    private fun setPrivateField(target: Any, fieldName: String, value: Any) {
        val field = findField(target.javaClass, fieldName)
        field.isAccessible = true
        field.set(target, value)
    }

    private fun findField(clazz: Class<*>, fieldName: String): Field {
        var currentClass: Class<*>? = clazz
        while (currentClass != null) {
            val field = runCatching { currentClass.getDeclaredField(fieldName) }.getOrNull()
            if (field != null) {
                return field
            }
            currentClass = currentClass.superclass
        }
        error("Unable to find field $fieldName on ${clazz.name}")
    }

    private fun insiderFiltersRequest(): GetSDUIFiltersRequest {
        return GetSDUIFiltersRequest(
            pageIdentifier = PageIdentifier(
                categoryPage = PageIdentifier.CategoryPageIdentifier(
                    navigationPath = INSIDER_NAVIGATION_PATH,
                ),
            ),
            filterKeys = FILTER_KEYS,
        )
    }
}
