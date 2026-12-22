package com.faire.shipping.fulfillment.service

import com.faire.api.isBadRequest
import com.faire.api.isConflict
import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.catalogs.proto.InternalGetOwningBrandsResponse
import com.faire.catalogs.proto.ListProductsResponse
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FULFILLMENT_ORDER
import com.faire.common.TokenType.FULFILLMENT_PRODUCT_VENDOR_MATCHES
import com.faire.common.TokenType.FULFILLMENT_REQUEST
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.KReadOnlySessionCall
import com.faire.persistence.KSessionCall
import com.faire.persistence.Transactor
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Product
import com.faire.shipments.backend_views.ShippingAddressQueries
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentProductVendorMatches
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentRequest
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentRequestItem
import com.faire.shipping.fulfillment.persistence.entities.PrepackRecipe
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentProductVendorMatchesQueries
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentRequestQueries
import com.faire.shipping.proto.FulfillmentItem.FulfillmentRequestItemType
import com.faire.shipping.proto.FulfillmentVendor
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val CASE_VENDOR_INVENTORY_ID = "inv-case"
private const val SINGLE_VENDOR_INVENTORY_ID = "inv-single"
private const val MISSING_PRODUCT_VENDOR_INVENTORY_ID = "inv-missing-product"

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentRequestServiceTest {
    private val transactor = mockk<Transactor>()
    private val dbFulfillmentRequestFactory = mockk<DbFulfillmentRequest.Factory>()
    private val dbFulfillmentRequestItemFactory = mockk<DbFulfillmentRequestItem.Factory>()
    private val fulfillmentVendorClient = mockk<FulfillmentVendorClient>()
    private val catalogsServiceClient = mockk<CatalogsServiceClient>()

    private val service = FulfillmentRequestService(
        transactor = transactor,
        dbFulfillmentRequestFactory = dbFulfillmentRequestFactory,
        dbFulfillmentRequestItemFactory = dbFulfillmentRequestItemFactory,
        fulfillmentVendorClient = fulfillmentVendorClient,
        catalogsServiceClient = catalogsServiceClient,
        fulfillmentSyncCatalogProductsFetcher = FulfillmentSyncCatalogProductsFetcher(catalogsServiceClient),
    )

    private val fulfillmentOrderToken = Token.generate<FULFILLMENT_ORDER>()
    private val fulfillmentRequestToken = Token.generate<FULFILLMENT_REQUEST>()
    private val brandToken = Token.generate<BRAND>()
    private val productToken = Token.generate<PRODUCT>()
    private val collectionToken = Token.generate<PREPACK>()
    private val prepackMatchToken = Token.generate<FULFILLMENT_PRODUCT_VENDOR_MATCHES>()
    private val createFailure = RuntimeException("create failed")

    @BeforeEach
    fun setUp() {
        every { transactor.callPrimary(any(), any<KSessionCall<Any>>()) } throws createFailure
        every { transactor.callPrimaryReadOnly(any(), any<KReadOnlySessionCall<Any>>()) } answers {
            secondArg<KReadOnlySessionCall<Any>>().invoke(mockk(relaxed = true))
        }
        mockkObject(FulfillmentRequestQueries)
        mockkObject(FulfillmentProductVendorMatchesQueries)
        mockkObject(ShippingAddressQueries)
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(FulfillmentRequestQueries)
        unmockkObject(FulfillmentProductVendorMatchesQueries)
        unmockkObject(ShippingAddressQueries)
    }

    @Test
    fun `returns a conflict when the create fails and a fulfillment request now exists for the order`() {
        every { FulfillmentRequestQueries.existsByFulfillmentOrderToken(any(), fulfillmentOrderToken) } returns true

        assertThatThrownBy { createFulfillmentRequest() }
            .isConflict("Fulfillment request already exists for order: $fulfillmentOrderToken")
    }

    @Test
    fun `rethrows the original failure when the create fails and no fulfillment request exists for the order`() {
        every { FulfillmentRequestQueries.existsByFulfillmentOrderToken(any(), fulfillmentOrderToken) } returns false

        assertThatThrownBy { createFulfillmentRequest() }.isSameAs(createFailure)
    }

    @Test
    fun `keeps prepack items when ShipBob has full pack stock`() {
        val optionToken = Token.generate<PRODUCT_OPTION>()
        val createdItems = stubSuccessfulCreate()
        stubPrepackLookup(recipe = PrepackRecipe(mapOf(optionToken to 3L)), vendorInventoryId = "inv-1")
        stubShipbobInventory(vendorInventoryId = "inv-1", fulfillableQuantity = 5L)

        val result = createFulfillmentRequest(listOf(prepackItem(optionToken, quantity = 6L)))

        assertThat(result).isEqualTo(fulfillmentRequestToken)
        assertThat(createdItems).containsExactly(
            ResolvedFulfillmentRequestItem(
                vendorMatchToken = prepackMatchToken,
                quantity = 2L,
                itemType = FulfillmentRequestItemType.REGULAR,
            ),
        )
    }

    @Test
    fun `falls back to loose items and merges with existing loose item when prepack stock is short`() {
        val optionTokenA = Token.generate<PRODUCT_OPTION>()
        val optionTokenB = Token.generate<PRODUCT_OPTION>()
        val looseMatchTokenA = Token.generate<FULFILLMENT_PRODUCT_VENDOR_MATCHES>()
        val looseMatchTokenB = Token.generate<FULFILLMENT_PRODUCT_VENDOR_MATCHES>()
        val createdItems = stubSuccessfulCreate()

        stubPrepackLookup(
            recipe = PrepackRecipe(mapOf(optionTokenA to 2L, optionTokenB to 3L)),
            vendorInventoryId = "inv-short",
            looseMatches = mapOf(optionTokenA to looseMatchTokenA, optionTokenB to looseMatchTokenB),
        )
        stubShipbobInventory(vendorInventoryId = "inv-short", fulfillableQuantity = 0L)

        createFulfillmentRequest(
            listOf(
                ParsedFulfillmentItem(productOptionToken = optionTokenA, quantity = 1L),
                prepackItem(optionTokenA, quantity = 4L),
                prepackItem(optionTokenB, quantity = 6L),
            ),
        )

        assertThat(createdItems).containsExactlyInAnyOrder(
            ResolvedFulfillmentRequestItem(
                vendorMatchToken = looseMatchTokenA,
                quantity = 5L,
                itemType = FulfillmentRequestItemType.REGULAR,
            ),
            ResolvedFulfillmentRequestItem(
                vendorMatchToken = looseMatchTokenB,
                quantity = 6L,
                itemType = FulfillmentRequestItemType.REGULAR,
            ),
        )
    }

    @Test
    fun `keeps prepack item as pack when unit multiplier is above one`() {
        val optionToken = Token.generate<PRODUCT_OPTION>()
        val looseMatchToken = Token.generate<FULFILLMENT_PRODUCT_VENDOR_MATCHES>()
        val createdItems = stubSuccessfulCreate()
        stubPrepackLookup(
            recipe = PrepackRecipe(mapOf(optionToken to 2L)),
            vendorInventoryId = CASE_VENDOR_INVENTORY_ID,
            looseMatches = mapOf(optionToken to looseMatchToken),
            unitMultiplier = 6L,
        )
        stubShipbobInventory(vendorInventoryId = CASE_VENDOR_INVENTORY_ID, fulfillableQuantity = 0L)

        val result = createFulfillmentRequest(listOf(prepackItem(optionToken, quantity = 6L)))

        assertThat(result).isEqualTo(fulfillmentRequestToken)
        assertThat(createdItems).containsExactly(
            ResolvedFulfillmentRequestItem(
                vendorMatchToken = prepackMatchToken,
                quantity = 3L,
                itemType = FulfillmentRequestItemType.REGULAR,
            ),
        )
    }

    @Test
    fun `falls back only for single unit prepacks when the order mixes single and multi unit prepacks`() {
        val singleUnitOptionToken = Token.generate<PRODUCT_OPTION>()
        val singleUnitLooseMatchToken = Token.generate<FULFILLMENT_PRODUCT_VENDOR_MATCHES>()
        val multiUnitOptionToken = Token.generate<PRODUCT_OPTION>()
        val multiUnitProductToken = Token.generate<PRODUCT>()
        val multiUnitCollectionToken = Token.generate<PREPACK>()
        val multiUnitPrepackMatchToken = Token.generate<FULFILLMENT_PRODUCT_VENDOR_MATCHES>()
        val createdItems = stubSuccessfulCreate()
        stubPrepackProducts(
            prepacks = listOf(
                PrepackStub(
                    productToken = productToken,
                    vendorMatchToken = prepackMatchToken,
                    recipe = PrepackRecipe(mapOf(singleUnitOptionToken to 2L)),
                    vendorInventoryId = SINGLE_VENDOR_INVENTORY_ID,
                ),
                PrepackStub(
                    productToken = multiUnitProductToken,
                    vendorMatchToken = multiUnitPrepackMatchToken,
                    recipe = PrepackRecipe(mapOf(multiUnitOptionToken to 2L)),
                    vendorInventoryId = CASE_VENDOR_INVENTORY_ID,
                    unitMultiplier = 6L,
                ),
            ),
            looseMatches = mapOf(singleUnitOptionToken to singleUnitLooseMatchToken),
        )
        stubShipbobInventory(vendorInventoryId = SINGLE_VENDOR_INVENTORY_ID, fulfillableQuantity = 0L)

        createFulfillmentRequest(
            listOf(
                prepackItem(singleUnitOptionToken, quantity = 4L),
                ParsedFulfillmentItem(
                    productOptionToken = multiUnitOptionToken,
                    quantity = 6L,
                    productCollectionToken = multiUnitCollectionToken,
                    productToken = multiUnitProductToken,
                ),
            ),
        )

        assertThat(createdItems).containsExactlyInAnyOrder(
            ResolvedFulfillmentRequestItem(
                vendorMatchToken = singleUnitLooseMatchToken,
                quantity = 4L,
                itemType = FulfillmentRequestItemType.REGULAR,
            ),
            ResolvedFulfillmentRequestItem(
                vendorMatchToken = multiUnitPrepackMatchToken,
                quantity = 3L,
                itemType = FulfillmentRequestItemType.REGULAR,
            ),
        )
    }

    @Test
    fun `keeps prepack item as pack when catalogs does not return the product`() {
        val optionToken = Token.generate<PRODUCT_OPTION>()
        val looseMatchToken = Token.generate<FULFILLMENT_PRODUCT_VENDOR_MATCHES>()
        val createdItems = stubSuccessfulCreate()
        stubPrepackLookup(
            recipe = PrepackRecipe(mapOf(optionToken to 2L)),
            vendorInventoryId = MISSING_PRODUCT_VENDOR_INVENTORY_ID,
            looseMatches = mapOf(optionToken to looseMatchToken),
        )
        every { catalogsServiceClient.listProducts(any()) } returns ListProductsResponse(products = listOf())
        stubShipbobInventory(vendorInventoryId = MISSING_PRODUCT_VENDOR_INVENTORY_ID, fulfillableQuantity = 0L)

        val result = createFulfillmentRequest(listOf(prepackItem(optionToken, quantity = 4L)))

        assertThat(result).isEqualTo(fulfillmentRequestToken)
        assertThat(createdItems).containsExactly(
            ResolvedFulfillmentRequestItem(
                vendorMatchToken = prepackMatchToken,
                quantity = 2L,
                itemType = FulfillmentRequestItemType.REGULAR,
            ),
        )
    }

    @Test
    fun `keeps prepack items when ShipBob inventory fetch fails`() {
        val optionToken = Token.generate<PRODUCT_OPTION>()
        val createdItems = stubSuccessfulCreate()
        stubPrepackLookup(recipe = PrepackRecipe(mapOf(optionToken to 2L)), vendorInventoryId = "inv-err")
        every {
            fulfillmentVendorClient.fetchVendorInventoryByIds(brandToken, listOf("inv-err"))
        } throws RuntimeException("shipbob timeout")

        val result = createFulfillmentRequest(listOf(prepackItem(optionToken, quantity = 4L)))

        assertThat(result).isEqualTo(fulfillmentRequestToken)
        assertThat(createdItems).containsExactly(
            ResolvedFulfillmentRequestItem(
                vendorMatchToken = prepackMatchToken,
                quantity = 2L,
                itemType = FulfillmentRequestItemType.REGULAR,
            ),
        )
    }

    @Test
    fun `keeps prepack items when fallback loose vendor match is missing`() {
        val optionToken = Token.generate<PRODUCT_OPTION>()
        val createdItems = stubSuccessfulCreate()
        stubPrepackLookup(recipe = PrepackRecipe(mapOf(optionToken to 2L)), vendorInventoryId = "inv-missing")
        stubShipbobInventory(vendorInventoryId = "inv-missing", fulfillableQuantity = 0L)

        val result = createFulfillmentRequest(listOf(prepackItem(optionToken, quantity = 4L)))

        assertThat(result).isEqualTo(fulfillmentRequestToken)
        assertThat(createdItems).containsExactly(
            ResolvedFulfillmentRequestItem(
                vendorMatchToken = prepackMatchToken,
                quantity = 2L,
                itemType = FulfillmentRequestItemType.REGULAR,
            ),
        )
    }

    @Test
    fun `does not call ShipBob or catalogs for non-prepack fulfillment requests`() {
        val optionToken = Token.generate<PRODUCT_OPTION>()
        val looseMatchToken = Token.generate<FULFILLMENT_PRODUCT_VENDOR_MATCHES>()
        val createdItems = stubSuccessfulCreate()
        every {
            FulfillmentProductVendorMatchesQueries.findTokensByProductOptionTokensAndVendor(
                session = any(),
                productOptionTokens = any(),
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            )
        } returns mapOf(optionToken to looseMatchToken)

        createFulfillmentRequest(listOf(ParsedFulfillmentItem(productOptionToken = optionToken, quantity = 3L)))

        assertThat(createdItems).containsExactly(
            ResolvedFulfillmentRequestItem(
                vendorMatchToken = looseMatchToken,
                quantity = 3L,
                itemType = FulfillmentRequestItemType.REGULAR,
            ),
        )
    }

    @Test
    fun `rejects new prepack request as unmapped when no active prepack vendor match exists`() {
        val optionToken = Token.generate<PRODUCT_OPTION>()
        stubSuccessfulCreate()
        stubPrepackProducts(prepacks = listOf())

        assertThatThrownBy {
            createFulfillmentRequest(listOf(prepackItem(optionToken, quantity = 6L)))
        }.isBadRequest("Some product options are not mapped: [$optionToken]")
    }

    @Test
    fun `returns only unmapped product options in request order without duplicates`() {
        val mappedOption = Token.generate<PRODUCT_OPTION>()
        val firstUnmappedOption = Token.generate<PRODUCT_OPTION>()
        val secondUnmappedOption = Token.generate<PRODUCT_OPTION>()
        val vendorMatch = Token.generate<FULFILLMENT_PRODUCT_VENDOR_MATCHES>()
        every {
            FulfillmentProductVendorMatchesQueries.findTokensByProductOptionTokensAndVendor(
                session = any(),
                productOptionTokens = listOf(firstUnmappedOption, mappedOption, secondUnmappedOption),
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            )
        } returns mapOf(mappedOption to vendorMatch)

        assertThat(
            service.findUnmappedProductOptionTokens(
                productOptionTokens = listOf(firstUnmappedOption, mappedOption, secondUnmappedOption, firstUnmappedOption),
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            ),
        ).containsExactly(firstUnmappedOption, secondUnmappedOption)
    }

    private fun prepackItem(optionToken: Token<PRODUCT_OPTION>, quantity: Long): ParsedFulfillmentItem {
        return ParsedFulfillmentItem(
            productOptionToken = optionToken,
            quantity = quantity,
            productCollectionToken = collectionToken,
            productToken = productToken,
        )
    }

    private fun stubShipbobInventory(vendorInventoryId: String, fulfillableQuantity: Long) {
        every {
            fulfillmentVendorClient.fetchVendorInventoryByIds(brandToken, listOf(vendorInventoryId))
        } returns listOf(
            InventoryItem(
                vendorInventoryId = vendorInventoryId,
                sku = vendorInventoryId,
                onHandQuantity = fulfillableQuantity,
                committedQuantity = 0L,
                fulfillableQuantity = fulfillableQuantity,
            ),
        )
    }

    private fun stubSuccessfulCreate(): List<ResolvedFulfillmentRequestItem> {
        val createdItems = mutableListOf<ResolvedFulfillmentRequestItem>()
        every { transactor.callPrimary(any(), any<KSessionCall<Any>>()) } answers {
            secondArg<KSessionCall<Any>>().invoke(mockk(relaxed = true))
        }
        every { FulfillmentRequestQueries.existsByFulfillmentOrderToken(any(), fulfillmentOrderToken) } returns false
        every {
            ShippingAddressQueries.findByToken(any(), any<Token<ADDRESS>>())
        } returns mockk(relaxed = true) {
            every { name } returns "Recipient"
            every { address1 } returns "123 Main St"
            every { city } returns "San Francisco"
            every { postalCode } returns "94107"
        }
        every {
            dbFulfillmentRequestFactory.create(
                session = any(),
                fulfillmentOrderToken = any(),
                shippingAddressToken = any(),
                startFulfillmentAt = any(),
                totalOrderValue = any(),
                fulfillmentVendor = any(),
                sourceOrderReferenceId = any(),
                recipientName = any(),
                orderTags = any(),
                pushStatus = any(),
                fulfillmentStatus = any(),
            )
        } returns mockk(relaxed = true) {
            every { token } returns fulfillmentRequestToken
        }
        every {
            dbFulfillmentRequestItemFactory.create(
                session = any(),
                fulfillmentRequestToken = fulfillmentRequestToken,
                fulfillmentProductVendorMatchToken = any(),
                fulfillmentQuantity = any(),
                itemType = any(),
            )
        } answers {
            createdItems.add(
                ResolvedFulfillmentRequestItem(
                    vendorMatchToken = arg(2),
                    quantity = arg(3),
                    itemType = arg(4),
                ),
            )
            mockk(relaxed = true)
        }
        return createdItems
    }

    private fun stubPrepackLookup(
        recipe: PrepackRecipe,
        vendorInventoryId: String,
        looseMatches: Map<Token<PRODUCT_OPTION>, Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>> = mapOf(),
        unitMultiplier: Long = 1L,
    ) {
        stubPrepackProducts(
            prepacks = listOf(
                PrepackStub(
                    productToken = productToken,
                    vendorMatchToken = prepackMatchToken,
                    recipe = recipe,
                    vendorInventoryId = vendorInventoryId,
                    unitMultiplier = unitMultiplier,
                ),
            ),
            looseMatches = looseMatches,
        )
    }

    private fun stubPrepackProducts(
        prepacks: List<PrepackStub>,
        looseMatches: Map<Token<PRODUCT_OPTION>, Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>> = mapOf(),
    ) {
        val dbPrepackMatches = prepacks.map { prepack ->
            mockk<DbFulfillmentProductVendorMatches>(relaxed = true) {
                every { token } returns prepack.vendorMatchToken
                every { this@mockk.productToken } returns prepack.productToken
                every { prepackRecipe } returns prepack.recipe
                every { lastSyncedAt } returns DateTime(1_000L)
                every { isDeleted } returns false
                every { this@mockk.vendorInventoryId } returns prepack.vendorInventoryId
            }
        }
        every {
            FulfillmentProductVendorMatchesQueries.findPrepackMatchesByProductTokens(
                session = any(),
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                productTokens = any(),
                includeDeleted = false,
            )
        } returns dbPrepackMatches
        every {
            FulfillmentProductVendorMatchesQueries.findTokensByProductOptionTokensAndVendor(
                session = any(),
                productOptionTokens = any(),
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            )
        } answers {
            val requested = arg<Collection<Token<PRODUCT_OPTION>>>(1)
            looseMatches.filterKeys { it in requested }
        }
        every { catalogsServiceClient.internalGetOwningBrands(any(), any()) } returns InternalGetOwningBrandsResponse(
            owningBrandProducts = prepacks.map { prepack ->
                InternalGetOwningBrandsResponse.BrandProductPair(
                    brandToken = brandToken.id,
                    productToken = prepack.productToken.id,
                )
            },
        )
        every { catalogsServiceClient.listProducts(any()) } returns ListProductsResponse(
            products = prepacks.map { prepack ->
                Product(token = prepack.productToken.id, unitMultiplier = prepack.unitMultiplier)
            },
        )
    }

    private fun createFulfillmentRequest(
        fulfillmentItems: List<ParsedFulfillmentItem> = listOf(
            ParsedFulfillmentItem(productOptionToken = Token.generate<PRODUCT_OPTION>(), quantity = 1),
        ),
    ): Token<FULFILLMENT_REQUEST> {
        return service.createFulfillmentRequestWithFulfillmentOrder(
            fulfillmentOrderToken = fulfillmentOrderToken,
            shippingAddressToken = Token.generate<ADDRESS>(),
            startFulfillmentAt = DateTime(0),
            totalOrderValue = FaireMoney(amountCents = 10_000, currency = "USD"),
            fulfillmentItems = fulfillmentItems,
            sourceOrderReferenceId = null,
        )
    }
}

private data class PrepackStub(
    val productToken: Token<PRODUCT>,
    val vendorMatchToken: Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>,
    val recipe: PrepackRecipe,
    val vendorInventoryId: String,
    val unitMultiplier: Long = 1L,
)
