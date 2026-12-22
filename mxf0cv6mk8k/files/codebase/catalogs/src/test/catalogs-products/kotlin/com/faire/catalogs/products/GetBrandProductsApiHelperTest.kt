package com.faire.catalogs.products

import co.elastic.clients.elasticsearch._types.FieldValue
import com.faire.api.isBadRequest
import com.faire.brand.BrandOverrideLocaleKeyProvider
import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.catalogs.inventory.api.InventoryQuantitiesByLocationReader
import com.faire.catalogs.inventory.api.LocationInventoryQuantities
import com.faire.catalogs.inventory.api.OptionInventoryQuantities
import com.faire.catalogs.inventory.api.ProductInventoryStatus
import com.faire.catalogs.products.endpoint.GetBrandProductsApiHelper
import com.faire.catalogs.products.search.query.service.IndexedProductSignalsHit
import com.faire.catalogs.products.service.BrandProductsSearchService
import com.faire.catalogs.products.service.BrandProductsSearchService.GetProductsAfterRequest
import com.faire.catalogs.products.service.BrandProductsSearchService.GetProductsRequest
import com.faire.catalogs.products.service.BrandProductsSearchService.InternalProductFilters
import com.faire.catalogs.products.service.BrandProductsSearchService.InternalProductSelection
import com.faire.catalogs.products.service.BrandProductsSearchService.ProductsAfterResult
import com.faire.catalogs.products.service.GetBrandProductsApiMetadataSetter
import com.faire.catalogs.products.service.GetProductsResult
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.localization.LocaleKey
import com.faire.persistence.KReadOnlySessionCall
import com.faire.persistence.Transactor
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.RequestPaginationData
import com.faire.proto.product.BrandProductFilter
import com.faire.proto.product.BrandProductsFilterRequest
import com.faire.proto.product.BrandProductsFilterRequest.StateCategory
import com.faire.proto.product.GetBrandProductsRequest
import com.faire.proto.product.GetBrandProductsRequest.KeysetCursor
import com.faire.proto.product.GetBrandProductsRequest.KeysetCursor.SortValue
import com.faire.proto.product.GetBrandProductsRequest.SortBy
import com.faire.proto.product.GetBrandProductsResponse.OptionLocationOnHand
import com.faire.proto.product.ProductSelection
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import com.faire.proto.product.ProductInventoryStatus as ProtoProductInventoryStatus

private const val CURSOR_PRODUCT_NAME = "Mug"
private const val CURSOR_PRODUCT_TOKEN = "p_1"
private const val GMV_DOLLARS = 99.99
private const val EXPECTED_GMV_CENTS = 9999L
private const val BRAND_ON_HAND_UNITS = 3L

@TagProductArea(ProductArea.PRODUCTS_API)
internal class GetBrandProductsApiHelperTest {
    private val productOptionToken = Token.generate<PRODUCT_OPTION>()

    @Test
    fun `maker editor with editingAsBrandToken uses that brand for catalog search`() {
        val editAsBrandToken = Token.generate<BRAND>()
        val userSession = mockk<SessionData>(relaxed = true) {
            every { brandToken } returns null
            every { editingAsBrandToken } returns editAsBrandToken
            every { brandOrEditAsBrandToken } returns editAsBrandToken
            every { isAdmin } returns false
            every { isMakerEditor } returns true
            every { isEmployeeImpersonating } returns false
        }
        val sessionDataProvider = mockk<SessionDataProvider> {
            every { getOrThrow() } returns userSession
        }
        val brandProductsSearchService = mockk<BrandProductsSearchService>(relaxed = true) {
            every {
                getProducts(any())
            } returns GetProductsResult(
                products = listOf(),
                totalResults = 0L,
                totalResultsByInventoryState = mapOf(),
            )
            every { getBrandCatalogSize(editAsBrandToken) } returns 0L
        }
        val brandOverrideLocaleKeyProvider = mockk<BrandOverrideLocaleKeyProvider> {
            every { getOverrideLocaleKey(editAsBrandToken, null) } returns mockk(relaxed = true)
        }
        val metadataSetter = mockk<GetBrandProductsApiMetadataSetter>(relaxed = true)
        val transactor = mockk<Transactor>(relaxed = true)

        val helper = GetBrandProductsApiHelper(
            sessionDataProvider = sessionDataProvider,
            brandProductsSearchService = brandProductsSearchService,
            brandOverrideLocaleKeyProvider = brandOverrideLocaleKeyProvider,
            metadataSetter = metadataSetter,
            transactor = transactor,
            inventoryQuantitiesByLocationReader = mockk(),
        )

        val response = helper.getBrandProducts(GetBrandProductsRequest())

        assertThat(response.paginationData!!.totalResults).isEqualTo(0L)
        verify(exactly = 1) {
            brandProductsSearchService.getProducts(
                match { request -> request.brandToken == editAsBrandToken },
            )
        }
        assertRequestSourceRecorded(metadataSetter, GetBrandProductsRequest.RequestSource.BRAND_PORTAL_WEB)
    }

    @Test
    fun `admin without brand session uses request brandToken`() {
        val requestBrandToken = Token.generate<BRAND>()
        val userSession = mockk<SessionData>(relaxed = true) {
            every { brandToken } returns null
            every { editingAsBrandToken } returns null
            every { brandOrEditAsBrandToken } returns null
            every { isAdmin } returns true
            every { isMakerEditor } returns false
            every { isEmployeeImpersonating } returns false
        }
        val sessionDataProvider = mockk<SessionDataProvider> {
            every { getOrThrow() } returns userSession
        }
        val brandProductsSearchService = mockk<BrandProductsSearchService>(relaxed = true) {
            every {
                getProducts(any())
            } returns GetProductsResult(
                products = listOf(),
                totalResults = 0L,
                totalResultsByInventoryState = mapOf(),
            )
            every { getBrandCatalogSize(requestBrandToken) } returns 0L
        }
        val brandOverrideLocaleKeyProvider = mockk<BrandOverrideLocaleKeyProvider> {
            every { getOverrideLocaleKey(requestBrandToken, null) } returns LocaleKey.ENGLISH
        }
        val metadataSetter = mockk<GetBrandProductsApiMetadataSetter>(relaxed = true)
        val transactor = mockk<Transactor>(relaxed = true)

        val helper = GetBrandProductsApiHelper(
            sessionDataProvider = sessionDataProvider,
            brandProductsSearchService = brandProductsSearchService,
            brandOverrideLocaleKeyProvider = brandOverrideLocaleKeyProvider,
            metadataSetter = metadataSetter,
            transactor = transactor,
            inventoryQuantitiesByLocationReader = mockk(),
        )

        val response = helper.getBrandProducts(
            GetBrandProductsRequest(
                brandToken = requestBrandToken.id,
                paginationData = RequestPaginationData(pageNumber = 1L, pageSize = 20L),
            ),
        )

        assertThat(response.paginationData!!.totalResults).isEqualTo(0L)
        verify(exactly = 1) {
            brandProductsSearchService.getProducts(
                match { request -> request.brandToken == requestBrandToken },
            )
        }
    }

    @Test
    fun `getBrandProducts populates signalsByProductToken from indexed signals and GMV sum`() {
        val brandToken = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()
        val helper = brandUserHelper(
            brandToken = brandToken,
            getProductsResult = GetProductsResult(
                products = listOf(Product(token = productToken.id)),
                totalResults = 1L,
                totalResultsByInventoryState = mapOf(),
                signalsByProductToken = mapOf(
                    productToken to IndexedProductSignalsHit(
                        inventoryStatus = ProductInventoryStatus.LOW_STOCK,
                        lifecycleState = Product.LifecycleState.PUBLISHED,
                        state = Product.State.FOR_SALE,
                    ),
                ),
            ),
            transactor = stubTransactorReturning(mapOf(productToken to GMV_DOLLARS)),
        )

        val response = helper.getBrandProducts(GetBrandProductsRequest())

        assertThat(response.signalsByProductToken).hasSize(1)
        val signals = response.signalsByProductToken.getValue(productToken.id)
        val recentSales = signals.recentSalesL30d!!
        assertThat(signals.inventoryStatus).isEqualTo(ProtoProductInventoryStatus.LOW_STOCK)
        assertThat(recentSales.amountCents).isEqualTo(EXPECTED_GMV_CENTS)
    }

    @Test
    fun `getBrandProducts produces empty signalsByProductToken when both sources empty`() {
        val helper = brandUserHelper(brandToken = Token.generate())

        val response = helper.getBrandProducts(GetBrandProductsRequest())

        assertThat(response.signalsByProductToken).isEmpty()
    }

    @Test
    fun `getBrandProducts records the request source sent by the caller`() {
        val metadataSetter = mockk<GetBrandProductsApiMetadataSetter>(relaxed = true)
        val helper = brandUserHelper(brandToken = Token.generate(), metadataSetter = metadataSetter)

        helper.getBrandProducts(
            GetBrandProductsRequest(requestSource = GetBrandProductsRequest.RequestSource.BULK_EXPORT),
        )

        assertRequestSourceRecorded(metadataSetter, GetBrandProductsRequest.RequestSource.BULK_EXPORT)
    }

    private fun assertRequestSourceRecorded(
        metadataSetter: GetBrandProductsApiMetadataSetter,
        expectedSource: GetBrandProductsRequest.RequestSource,
    ) {
        verify(exactly = 1) {
            metadataSetter.setMetadata(brandCatalogSize = 0L, requestSource = expectedSource)
        }
    }

    private fun brandUserHelper(
        brandToken: Token<BRAND>,
        metadataSetter: GetBrandProductsApiMetadataSetter = mockk(relaxed = true),
        getProductsResult: GetProductsResult = GetProductsResult(
            products = listOf(),
            totalResults = 0L,
            totalResultsByInventoryState = mapOf(),
        ),
        transactor: Transactor = stubTransactorReturning(mapOf()),
        inventoryQuantitiesByLocationReader: InventoryQuantitiesByLocationReader = mockk(),
        productsRequests: MutableList<GetProductsRequest> = mutableListOf(),
    ): GetBrandProductsApiHelper {
        val userSession = mockk<SessionData>(relaxed = true) {
            every { this@mockk.brandToken } returns brandToken
            every { brandOrEditAsBrandToken } returns brandToken
            every { isAdmin } returns false
            every { isMakerEditor } returns false
            every { isEmployeeImpersonating } returns false
        }
        return GetBrandProductsApiHelper(
            sessionDataProvider = mockk { every { getOrThrow() } returns userSession },
            brandProductsSearchService = mockk(relaxed = true) {
                every { getProducts(capture(productsRequests)) } returns getProductsResult
                every { getBrandCatalogSize(brandToken) } returns 0L
            },
            brandOverrideLocaleKeyProvider = mockk(relaxed = true) {
                every { getOverrideLocaleKey(any(), any()) } returns LocaleKey.ENGLISH
            },
            metadataSetter = metadataSetter,
            transactor = transactor,
            inventoryQuantitiesByLocationReader = inventoryQuantitiesByLocationReader,
        )
    }

    @Test
    fun `nextRequest continues the keyset scan from the previous page and stops on the last page`() {
        val productToken = Token.generate<PRODUCT>()
        val keysetRequests = mutableListOf<GetProductsAfterRequest>()
        val helper = keysetHelper(
            results = listOf(
                ProductsAfterResult(
                    products = listOf(Product(token = productToken.id)),
                    nextSearchAfter = listOf(FieldValue.of("café"), FieldValue.of(1L), FieldValue.of("p_1")),
                ),
                ProductsAfterResult(products = listOf(), nextSearchAfter = null),
            ),
            keysetRequests = keysetRequests,
        )

        val firstPage = helper.getBrandProducts(
            GetBrandProductsRequest(
                paginationData = RequestPaginationData(pageSize = 2L),
                keysetCursor = KeysetCursor(),
            ),
        )
        val lastPage = helper.getBrandProducts(firstPage.nextRequest!!)

        assertThat(firstPage.products.single().token).isEqualTo(productToken.id)
        assertThat(firstPage.nextRequest!!.keysetCursor).isEqualTo(
            KeysetCursor(
                sortValues = listOf(SortValue(stringValue = "café"), SortValue(longValue = 1L), SortValue(stringValue = "p_1")),
            ),
        )
        assertThat(lastPage.nextRequest).isNull()
        assertThat(keysetRequests.map { request -> request.searchAfter.map { it._get() } })
            .containsExactly(listOf(), listOf("café", 1L, "p_1"))
    }

    @Test
    fun `keysetCursor rejects an empty page size`() {
        assertThatThrownBy {
            keysetHelper().getBrandProducts(
                GetBrandProductsRequest(
                    paginationData = RequestPaginationData(pageSize = 0L),
                    keysetCursor = KeysetCursor(),
                ),
            )
        }.isBadRequest("pageSize must be between 1 and 1000 when keysetCursor is set")
    }

    @Test
    fun `keysetCursor rejects a cursor with the wrong number of sort values`() {
        assertKeysetCursorRejected(listOf(SortValue(stringValue = "café"), SortValue(longValue = 1L)))
    }

    @Test
    fun `keysetCursor rejects a sort value of the wrong type for its position`() {
        assertKeysetCursorRejected(listOf(SortValue(longValue = 1L), SortValue(longValue = 2L), SortValue(longValue = 3L)))
    }

    @Test
    fun `productTokens restrict every keyset page to those products`() {
        val productTokens = List(2) { Token.generate<PRODUCT>() }
        val keysetRequests = mutableListOf<GetProductsAfterRequest>()
        val helper = keysetHelper(
            results = listOf(
                ProductsAfterResult(
                    products = listOf(),
                    nextSearchAfter = listOf(FieldValue.of("café"), FieldValue.of(1L), FieldValue.of("p_1")),
                ),
                ProductsAfterResult(products = listOf(), nextSearchAfter = null),
            ),
            keysetRequests = keysetRequests,
        )

        val firstPage = helper.getBrandProducts(
            GetBrandProductsRequest(keysetCursor = KeysetCursor(), productTokens = productTokens.map { it.id }),
        )
        helper.getBrandProducts(firstPage.nextRequest!!)

        assertThat(keysetRequests.map { it.productFilters.productTokens }).containsOnly(productTokens.toSet())
    }

    @Test
    fun `productTokens restrict a numbered page to those products`() {
        val productTokens = List(2) { Token.generate<PRODUCT>() }
        val productsRequests = mutableListOf<GetProductsRequest>()
        val helper = brandUserHelper(brandToken = Token.generate(), productsRequests = productsRequests)

        helper.getBrandProducts(
            GetBrandProductsRequest(
                paginationData = RequestPaginationData(pageNumber = 2L, pageSize = 50L),
                productTokens = productTokens.map { it.id },
            ),
        )

        assertThat(productsRequests.single().productFilters.productTokens).isEqualTo(productTokens.toSet())
    }

    @Test
    fun `selection reaches the search as groups, included and excluded products`() {
        val includedToken = Token.generate<PRODUCT>()
        val excludedToken = Token.generate<PRODUCT>()
        val productsRequests = mutableListOf<GetProductsRequest>()
        val helper = brandUserHelper(brandToken = Token.generate(), productsRequests = productsRequests)

        helper.getBrandProducts(
            GetBrandProductsRequest(
                selection = ProductSelection(
                    groups = listOf(BrandProductsFilterRequest(state = StateCategory.PUBLISHED, query = "mug")),
                    includedProductTokens = listOf(includedToken.id),
                    excludedProductTokens = listOf(excludedToken.id),
                ),
            ),
        )

        assertThat(productsRequests.single().productFilters.selection).isEqualTo(
            InternalProductSelection(
                groups = listOf(InternalProductFilters(state = StateCategory.PUBLISHED, query = "mug")),
                includedProductTokens = setOf(includedToken),
                excludedProductTokens = setOf(excludedToken),
            ),
        )
    }

    @Test
    fun `selection without groups or included products is rejected`() {
        assertThatThrownBy {
            brandUserHelper(brandToken = Token.generate()).getBrandProducts(
                GetBrandProductsRequest(
                    selection = ProductSelection(excludedProductTokens = listOf(Token.generate<PRODUCT>().id)),
                ),
            )
        }.isBadRequest("selection must have at least one group or included product")
    }

    @Test
    fun `selection with too many groups is rejected`() {
        val groups = List(GetBrandProductsApiHelper.MAX_SELECTION_GROUPS + 1) { BrandProductsFilterRequest() }

        assertThatThrownBy {
            brandUserHelper(brandToken = Token.generate()).getBrandProducts(
                GetBrandProductsRequest(selection = ProductSelection(groups = groups)),
            )
        }.isBadRequest("selection must not have more than ${GetBrandProductsApiHelper.MAX_SELECTION_GROUPS} groups")
    }

    @Test
    fun `selection with too many included products is rejected`() {
        val tooManyTokens = List(GetBrandProductsApiHelper.MAX_FILTER_PRODUCT_TOKENS + 1) { Token.generate<PRODUCT>().id }

        assertThatThrownBy {
            brandUserHelper(brandToken = Token.generate()).getBrandProducts(
                GetBrandProductsRequest(selection = ProductSelection(includedProductTokens = tooManyTokens)),
            )
        }.isBadRequest(
            "selection must not include or exclude more than ${GetBrandProductsApiHelper.MAX_FILTER_PRODUCT_TOKENS} products",
        )
    }

    @Test
    fun `selection group with an invalid filter is rejected`() {
        assertThatThrownBy {
            brandUserHelper(brandToken = Token.generate()).getBrandProducts(
                GetBrandProductsRequest(
                    selection = ProductSelection(
                        groups = listOf(BrandProductsFilterRequest(brandProductFilters = listOf(BrandProductFilter()))),
                    ),
                ),
            )
        }.isBadRequest("Invalid productViewColumn")
    }

    @Test
    fun `productTokens are rejected above the filter limit`() {
        val tooManyTokens = List(GetBrandProductsApiHelper.MAX_FILTER_PRODUCT_TOKENS + 1) { Token.generate<PRODUCT>().id }

        assertThatThrownBy {
            keysetHelper().getBrandProducts(
                GetBrandProductsRequest(keysetCursor = KeysetCursor(), productTokens = tooManyTokens),
            )
        }.isBadRequest(
            "productTokens must not contain more than ${GetBrandProductsApiHelper.MAX_FILTER_PRODUCT_TOKENS} tokens",
        )
    }

    @Test
    fun `product arrangement sort is rejected without a keysetCursor`() {
        assertThatThrownBy {
            keysetHelper().getBrandProducts(GetBrandProductsRequest(sortBy = SortBy.PRODUCT_ARRANGEMENT))
        }.isBadRequest("sortBy PRODUCT_ARRANGEMENT is only supported when keysetCursor is set")
    }

    @Test
    fun `product arrangement keysetCursor rejects an A to Z cursor`() {
        assertKeysetCursorRejected(
            sortValues = listOf(SortValue(stringValue = CURSOR_PRODUCT_NAME), SortValue(longValue = 1L), SortValue(stringValue = CURSOR_PRODUCT_TOKEN)),
            sortBy = SortBy.PRODUCT_ARRANGEMENT,
        )
    }

    @Test
    fun `product arrangement keyset pages forward the position, name and token cursor`() {
        val keysetRequests = mutableListOf<GetProductsAfterRequest>()
        val helper = keysetHelper(
            results = List(2) { ProductsAfterResult(products = listOf(), nextSearchAfter = null) },
            keysetRequests = keysetRequests,
        )

        helper.getBrandProducts(GetBrandProductsRequest(sortBy = SortBy.PRODUCT_ARRANGEMENT, keysetCursor = KeysetCursor()))
        helper.getBrandProducts(
            GetBrandProductsRequest(
                sortBy = SortBy.PRODUCT_ARRANGEMENT,
                keysetCursor = KeysetCursor(
                    sortValues = listOf(SortValue(longValue = 3L), SortValue(stringValue = CURSOR_PRODUCT_NAME), SortValue(stringValue = CURSOR_PRODUCT_TOKEN)),
                ),
            ),
        )

        with(keysetRequests) {
            assertThat(map { it.sortBy }).containsOnly(SortBy.PRODUCT_ARRANGEMENT)
            assertThat(map { request -> request.searchAfter.map { it._get() } })
                .containsExactly(listOf(), listOf(3L, CURSOR_PRODUCT_NAME, CURSOR_PRODUCT_TOKEN))
        }
    }

    private fun assertKeysetCursorRejected(sortValues: List<SortValue>, sortBy: SortBy = SortBy.A_TO_Z) {
        assertThatThrownBy {
            keysetHelper().getBrandProducts(
                GetBrandProductsRequest(sortBy = sortBy, keysetCursor = KeysetCursor(sortValues = sortValues)),
            )
        }.isBadRequest("keysetCursor must be empty or hold the sort values of a previous page with the same sortBy")
    }

    @Test
    fun `keyset pages do not read inventory unless includeOnHandInventory is set`() {
        val helper = keysetHelper(results = listOf(productsAfterResultWithOneOption()))

        val response = helper.getBrandProducts(GetBrandProductsRequest(keysetCursor = KeysetCursor()))

        assertThat(response.optionLocationOnHands).isEmpty()
    }

    @Test
    fun `includeOnHandInventory returns each option's on-hand at every location`() {
        val brandToken = Token.generate<BRAND>()
        val brandLocationToken = Token.generate<INVENTORY_LOCATION>()
        val faireLocationToken = Token.generate<INVENTORY_LOCATION>()
        val helper = keysetHelper(
            brandToken = brandToken,
            results = listOf(productsAfterResultWithOneOption()),
            inventoryQuantitiesByLocationReader = mockk {
                every { getQuantitiesByLocationInSession(any(), brandToken, setOf(productOptionToken)) } returns listOf(
                    LocationInventoryQuantities(
                        inventoryLocationToken = brandLocationToken,
                        managedBy = InventoryLocationManagedBy.BRAND,
                        quantitiesByOption = mapOf(
                            productOptionToken to onHand(InventoryQuantity.Quantity(BRAND_ON_HAND_UNITS)),
                        ),
                    ),
                    LocationInventoryQuantities(
                        inventoryLocationToken = faireLocationToken,
                        managedBy = InventoryLocationManagedBy.FAIRE,
                        quantitiesByOption = mapOf(productOptionToken to onHand(InventoryQuantity.Untracked)),
                    ),
                )
            },
        )

        val response = helper.getBrandProducts(
            GetBrandProductsRequest(keysetCursor = KeysetCursor(), includeOnHandInventory = true),
        )

        assertThat(response.optionLocationOnHands).containsExactly(
            OptionLocationOnHand(
                productOptionToken = productOptionToken.id,
                inventoryLocationToken = brandLocationToken.id,
                managedBy = OptionLocationOnHand.ManagedBy.BRAND,
                onHandUnits = BRAND_ON_HAND_UNITS,
            ),
            OptionLocationOnHand(
                productOptionToken = productOptionToken.id,
                inventoryLocationToken = faireLocationToken.id,
                managedBy = OptionLocationOnHand.ManagedBy.FAIRE,
                onHandUnits = null,
            ),
        )
    }

    @Test
    fun `includeOnHandInventory leaves the location absent before the brand reads from locations`() {
        val helper = keysetHelper(
            results = listOf(productsAfterResultWithOneOption()),
            inventoryQuantitiesByLocationReader = mockk {
                every { getQuantitiesByLocationInSession(any(), any(), setOf(productOptionToken)) } returns listOf(
                    LocationInventoryQuantities(
                        inventoryLocationToken = null,
                        managedBy = null,
                        quantitiesByOption = mapOf(
                            productOptionToken to onHand(InventoryQuantity.Quantity(BRAND_ON_HAND_UNITS)),
                        ),
                    ),
                )
            },
        )

        val response = helper.getBrandProducts(
            GetBrandProductsRequest(keysetCursor = KeysetCursor(), includeOnHandInventory = true),
        )

        assertThat(response.optionLocationOnHands).containsExactly(
            OptionLocationOnHand(productOptionToken = productOptionToken.id, onHandUnits = BRAND_ON_HAND_UNITS),
        )
    }

    @Test
    fun `includeOnHandInventory does not read inventory for a page without options`() {
        val inventoryQuantitiesByLocationReader = mockk<InventoryQuantitiesByLocationReader>()
        val helper = keysetHelper(inventoryQuantitiesByLocationReader = inventoryQuantitiesByLocationReader)

        val response = helper.getBrandProducts(
            GetBrandProductsRequest(keysetCursor = KeysetCursor(), includeOnHandInventory = true),
        )

        assertThat(response.optionLocationOnHands).isEmpty()
        verify(exactly = 0) { inventoryQuantitiesByLocationReader.getQuantitiesByLocationInSession(any(), any(), any()) }
    }

    @Test
    fun `includeOnHandInventory is rejected without a keysetCursor`() {
        assertThatThrownBy {
            keysetHelper().getBrandProducts(GetBrandProductsRequest(includeOnHandInventory = true))
        }.isBadRequest("includeOnHandInventory is only supported when keysetCursor is set")
    }

    private fun productsAfterResultWithOneOption(): ProductsAfterResult = ProductsAfterResult(
        products = listOf(
            Product(
                token = Token.generate<PRODUCT>().id,
                options = listOf(ProductOption(token = productOptionToken.id)),
            ),
        ),
        nextSearchAfter = null,
    )

    private fun onHand(onHand: InventoryQuantity): OptionInventoryQuantities = OptionInventoryQuantities(
        onHand = onHand,
        committed = InventoryQuantity.Quantity(0L),
    )

    private fun keysetHelper(
        brandToken: Token<BRAND> = Token.generate(),
        results: List<ProductsAfterResult> = listOf(ProductsAfterResult(products = listOf(), nextSearchAfter = null)),
        keysetRequests: MutableList<GetProductsAfterRequest> = mutableListOf(),
        inventoryQuantitiesByLocationReader: InventoryQuantitiesByLocationReader = mockk(),
    ): GetBrandProductsApiHelper {
        val userSession = mockk<SessionData>(relaxed = true) {
            every { this@mockk.brandToken } returns brandToken
            every { brandOrEditAsBrandToken } returns brandToken
            every { isAdmin } returns false
            every { isMakerEditor } returns false
            every { isEmployeeImpersonating } returns false
        }
        val remainingResults = ArrayDeque(results)
        val brandProductsSearchService = mockk<BrandProductsSearchService> {
            every { getBrandCatalogSize(brandToken) } returns 0L
            every { getProductsAfter(any()) } answers {
                keysetRequests += firstArg<GetProductsAfterRequest>()
                remainingResults.removeFirst()
            }
        }
        return GetBrandProductsApiHelper(
            sessionDataProvider = mockk { every { getOrThrow() } returns userSession },
            brandProductsSearchService = brandProductsSearchService,
            brandOverrideLocaleKeyProvider = mockk {
                every { getOverrideLocaleKey(brandToken, null) } returns null
            },
            metadataSetter = mockk(relaxed = true),
            transactor = mockk {
                every {
                    callReplicaReadOnly(block = any<KReadOnlySessionCall<List<LocationInventoryQuantities>>>())
                } answers { lastArg<KReadOnlySessionCall<List<LocationInventoryQuantities>>>().invoke(mockk()) }
            },
            inventoryQuantitiesByLocationReader = inventoryQuantitiesByLocationReader,
        )
    }

    private fun stubTransactorReturning(
        gmvByToken: Map<Token<PRODUCT>, Double>,
    ): Transactor = mockk(relaxed = true) {
        every {
            callPrimaryReadOnly(block = any<KReadOnlySessionCall<Map<Token<PRODUCT>, Double>>>())
        } returns gmvByToken
    }
}
