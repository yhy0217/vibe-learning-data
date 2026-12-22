package com.faire.product_based_collections

import com.faire.api.ApiException
import com.faire.brand.DbBrandReferenceById
import com.faire.brand.promos.BrandPromoCollectionQueries
import com.faire.catalogs.events.replication.EnsureProductReplicationFromCatalogsService
import com.faire.catalogs.product_based_collections.exceptions.ProductBasedCollectionValidationException
import com.faire.catalogs.product_based_collections.exceptions.ProductBasedCollectionValidationException.Type
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION_ITEM
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.toId
import com.faire.product.DbBackendProduct
import com.faire.product.ProductQueries
import com.faire.product_based_collections.ProductBasedCollectionBrandsCache.BrandView
import com.faire.product_based_collections.ProductBasedCollectionValidator.Companion.MAX_ITEMS_PER_COLLECTION
import com.faire.product_based_collections.ProductBasedCollectionValidator.ItemsUpdateOutcome
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Image
import com.faire.proto.data.ProductBasedCollection
import com.faire.proto.data.ProductBasedCollectionItem
import com.faire.proto.data.ProductBasedCollectionPromo
import com.faire.proto.data.ProductBasedCollectionPromo.QualificationType.MINIMUM_AMOUNT
import com.faire.proto.data.ProductBasedCollectionPromo.QualificationType.MINIMUM_QUANTITY
import com.faire.proto.data.ProductBasedCollectionPromo.QualificationType.QUALIFICATION_TYPE_UNKNOWN
import com.faire.proto.data.ProductBasedCollectionPromo.Type.FREE_DISPLAY
import com.faire.proto.data.ProductBasedCollectionState
import com.faire.proto.data.ProductBasedCollectionState.ARCHIVED
import com.faire.proto.data.ProductBasedCollectionState.DELETED
import com.faire.proto.data.ProductBasedCollectionState.DRAFT
import com.faire.proto.data.ProductBasedCollectionState.PRODUCT_BASED_COLLECTION_STATE_UNKNOWN
import com.faire.proto.data.ProductBasedCollectionState.PUBLISHED
import com.faire.proto.data.ProductBasedCollectionType.COLLECTION
import com.faire.proto.data.ProductBasedCollectionType.LINE_SHEET
import com.faire.proto.data.UpdateProductBasedCollectionItemRequest
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource

private val PRODUCT_TOKEN = "p_product".toToken<PRODUCT>()
private val PRODUCT_ID = 1L.toId<DbBackendProduct>()
private val OTHER_PRODUCT_TOKEN = "p_other_product".toToken<PRODUCT>()
private val OTHER_PRODUCT_ID = 2L.toId<DbBackendProduct>()
private val UNRELATED_PRODUCT_ID = 3L.toId<DbBackendProduct>()
private val ITEM_TOKEN = "pbci_item".toToken<PRODUCT_BASED_COLLECTION_ITEM>()

/**
 * Unit tests for ProductBasedCollectionValidator focusing on validation logic.
 * Note: These tests focus on the validation rules and edge cases without integrating with external dependencies.
 * Integration tests should cover the full flow with real dependencies.
 */
@TagProductArea(ProductArea.CORE_COLLECTIONS)
internal class ProductBasedCollectionValidatorTest {

    lateinit var validator: ProductBasedCollectionValidator
    lateinit var productBasedCollectionBrandsCache: ProductBasedCollectionBrandsCache
    lateinit var ensureProductReplicationFromCatalogsService: EnsureProductReplicationFromCatalogsService

    private val collectionStub = mockk<DbProductBasedCollection>(relaxed = true)
    private val productStub = mockk<DbBackendProduct>(relaxed = true)

    @BeforeEach
    fun setup() {
        productBasedCollectionBrandsCache = mockk<ProductBasedCollectionBrandsCache>(relaxed = true)
        every { productBasedCollectionBrandsCache.getBrandsByTokens(any()) }.returns(
            mapOf(
                "b_btoken".toToken<TokenType.BRAND>() to mockk<BrandView>(),
            ),
        )
        ensureProductReplicationFromCatalogsService = mockk<EnsureProductReplicationFromCatalogsService>(relaxed = true)
        validator = ProductBasedCollectionValidator(
            productBasedCollectionBrandsCache = productBasedCollectionBrandsCache,
            ensureProductReplicationFromCatalogsService = ensureProductReplicationFromCatalogsService,
        )
    }

    @AfterEach
    fun tearDown() {
        unmockkAll()
    }

    @Nested
    inner class ValidateCreateTests {

        @Test
        fun `should allow for valid collection`() {
            val collection = ProductBasedCollection(
                state = PUBLISHED,
                type = COLLECTION,
                brandToken = "b_btoken",
                name = "Test Collection",
                image = Image(url = "http://example.com/image.jpg"),
                items = listOf(ProductBasedCollectionItem()),
            )
            validator.validateCreate(collection)
        }

        @Test
        fun `should allow for collection at the item limit`() {
            val collection = ProductBasedCollection(
                state = PUBLISHED,
                type = COLLECTION,
                brandToken = "b_btoken",
                name = "Test Collection",
                image = Image(url = "http://example.com/image.jpg"),
                items = List(MAX_ITEMS_PER_COLLECTION) { ProductBasedCollectionItem() },
            )
            validator.validateCreate(collection)
        }

        @Test
        fun `should throw exception when items exceed the limit`() {
            val collection = ProductBasedCollection(
                state = PUBLISHED,
                type = COLLECTION,
                brandToken = "b_btoken",
                name = "Test Collection",
                image = Image(url = "http://example.com/image.jpg"),
                items = List(MAX_ITEMS_PER_COLLECTION + 1) { ProductBasedCollectionItem() },
            )

            assertThatThrownBy {
                validator.validateCreate(collection)
            }.isInstanceOf(ProductBasedCollectionValidationException::class.java)
                .hasFieldOrPropertyWithValue("type", Type.PRODUCT_BASED_COLLECTION_TOO_MANY_PRODUCTS)
        }

        @Test
        fun `should throw exception for draft line sheet`() {
            val collection = ProductBasedCollection(
                state = DRAFT,
                type = LINE_SHEET,
                brandToken = "b_btoken",
                name = "Test Collection",
            )

            assertThatThrownBy {
                validator.validateCreate(collection)
            }.isInstanceOf(ProductBasedCollectionValidationException::class.java)
                .hasFieldOrPropertyWithValue("type", Type.LINE_SHEETS_DO_NOT_SUPPORT_DRAFT)
        }

        @Test
        fun `should throw exception for published collection with empty products`() {
            val collection = ProductBasedCollection(
                state = PUBLISHED,
                type = COLLECTION,
                brandToken = "b_btoken",
                name = "Test Collection",
                image = Image(url = "http://example.com/image.jpg"),
                items = listOf(),
            )

            assertThatThrownBy {
                validator.validateCreate(collection)
            }.isInstanceOf(ProductBasedCollectionValidationException::class.java)
                .hasFieldOrPropertyWithValue("type", Type.PRODUCT_BASED_COLLECTION_EMPTY_PRODUCTS)
        }

        @Test
        fun `should throw exception for published collection of type COLLECTION with no image`() {
            val collection = ProductBasedCollection(
                state = PUBLISHED,
                type = COLLECTION,
                brandToken = "b_btoken",
                name = "Test Collection",
                image = null,
                items = listOf(ProductBasedCollectionItem()),
            )

            assertThatThrownBy {
                validator.validateCreate(collection)
            }.isInstanceOf(ProductBasedCollectionValidationException::class.java)
                .hasFieldOrPropertyWithValue("type", Type.PRODUCT_BASED_COLLECTION_INVALID_IMAGE)
        }

        @Test
        fun `should throw exception for invalid state`() {
            val collection = ProductBasedCollection(
                state = PRODUCT_BASED_COLLECTION_STATE_UNKNOWN,
                type = COLLECTION,
                brandToken = "b_btoken",
                name = "Test Collection",
            )

            assertThatThrownBy {
                validator.validateCreate(collection)
            }.isInstanceOf(ProductBasedCollectionValidationException::class.java)
                .hasFieldOrPropertyWithValue("type", Type.PRODUCT_BASED_COLLECTION_INVALID_STATE)
        }

        @Test
        fun `should throw exception for deleted state`() {
            val collection = ProductBasedCollection(
                state = DELETED,
                type = COLLECTION,
                brandToken = "b_btoken",
                name = "Test Collection",
            )

            assertThatThrownBy {
                validator.validateCreate(collection)
            }.isInstanceOf(ProductBasedCollectionValidationException::class.java)
                .hasFieldOrPropertyWithValue("type", Type.PRODUCT_BASED_COLLECTION_INVALID_STATE)
        }

        @Test
        fun `should throw exception for archived state`() {
            val collection = ProductBasedCollection(
                state = ARCHIVED,
                type = COLLECTION,
                brandToken = "b_btoken",
                name = "Test Collection",
            )

            assertThatThrownBy {
                validator.validateCreate(collection)
            }.isInstanceOf(ProductBasedCollectionValidationException::class.java)
                .hasFieldOrPropertyWithValue("type", Type.PRODUCT_BASED_COLLECTION_INVALID_STATE)
        }

        @Test
        fun `should throw forbidden exception for published line sheet`() {
            val collection = ProductBasedCollection(
                state = PUBLISHED,
                type = LINE_SHEET,
                brandToken = "b_btoken",
                name = "Test Collection",
                items = listOf(ProductBasedCollectionItem()),
            )

            assertThatThrownBy {
                validator.validateCreate(collection)
            }.isInstanceOf(ApiException::class.java)
                .hasMessageContaining("Line Sheets are deprecated")
        }

        @Test
        fun `should throw exception for null name`() {
            val collection = ProductBasedCollection(
                state = DRAFT,
                type = COLLECTION,
                brandToken = "b_btoken",
                name = null,
            )

            assertThatThrownBy {
                validator.validateCreate(collection)
            }.isInstanceOf(ProductBasedCollectionValidationException::class.java)
                .hasFieldOrPropertyWithValue("type", Type.PRODUCT_BASED_COLLECTION_INVALID_NAME)
        }

        @Test
        fun `should throw exception for empty name`() {
            val collection = ProductBasedCollection(
                state = DRAFT,
                type = COLLECTION,
                brandToken = "b_btoken",
                name = "",
            )

            assertThatThrownBy {
                validator.validateCreate(collection)
            }.isInstanceOf(ProductBasedCollectionValidationException::class.java)
                .hasFieldOrPropertyWithValue("type", Type.PRODUCT_BASED_COLLECTION_INVALID_NAME)
        }

        @Nested
        inner class PromoValidationTests {

            @Test
            fun `should throw exception for promo with multiple promos`() {
                val collection = ProductBasedCollection(
                    state = DRAFT,
                    type = COLLECTION,
                    brandToken = "b_btoken",
                    name = "Test Collection",
                    items = listOf(),
                    productBasedCollectionPromos = listOf(
                        ProductBasedCollectionPromo(),
                        ProductBasedCollectionPromo(),
                    ),
                )

                assertThatThrownBy {
                    validator.validateCreate(collection)
                }.isInstanceOf(ProductBasedCollectionValidationException::class.java)
                    .hasFieldOrPropertyWithValue("type", Type.PRODUCT_BASED_COLLECTION_PROMO_VALIDATION)
            }

            @Test
            fun `should throw exception for promo with missing minimum order amount`() {
                val collection = ProductBasedCollection(
                    state = DRAFT,
                    type = COLLECTION,
                    brandToken = "b_btoken",
                    name = "Test Collection",
                    items = listOf(),
                    productBasedCollectionPromos = listOf(
                        ProductBasedCollectionPromo(
                            qualificationType = MINIMUM_AMOUNT,
                            minimumOrderAmount = null,
                        ),
                    ),
                )

                assertThatThrownBy {
                    validator.validateCreate(collection)
                }.isInstanceOf(ProductBasedCollectionValidationException::class.java)
                    .hasFieldOrPropertyWithValue("type", Type.PRODUCT_BASED_COLLECTION_PROMO_VALIDATION)
            }

            @Test
            fun `should throw exception for promo with MINIMUM_QUANTITY qualification type`() {
                val collection = ProductBasedCollection(
                    state = DRAFT,
                    type = COLLECTION,
                    brandToken = "b_btoken",
                    name = "Test Collection",
                    items = listOf(),
                    productBasedCollectionPromos = listOf(
                        ProductBasedCollectionPromo(
                            qualificationType = MINIMUM_QUANTITY,
                        ),
                    ),
                )

                assertThatThrownBy {
                    validator.validateCreate(collection)
                }.isInstanceOf(ProductBasedCollectionValidationException::class.java)
                    .hasFieldOrPropertyWithValue("type", Type.PRODUCT_BASED_COLLECTION_PROMO_VALIDATION)
            }

            @Test
            fun `should throw exception for promo with invalid qualification type`() {
                val collection = ProductBasedCollection(
                    state = DRAFT,
                    type = COLLECTION,
                    brandToken = "b_btoken",
                    name = "Test Collection",
                    items = listOf(),
                    productBasedCollectionPromos = listOf(
                        ProductBasedCollectionPromo(
                            qualificationType = QUALIFICATION_TYPE_UNKNOWN,
                        ),
                    ),
                )

                assertThatThrownBy {
                    validator.validateCreate(collection)
                }.isInstanceOf(ProductBasedCollectionValidationException::class.java)
                    .hasFieldOrPropertyWithValue("type", Type.PRODUCT_BASED_COLLECTION_PROMO_VALIDATION)
            }

            @Test
            fun `should throw exception for promo with missing display product metadata`() {
                val collection = ProductBasedCollection(
                    state = DRAFT,
                    type = COLLECTION,
                    brandToken = "b_btoken",
                    name = "Test Collection",
                    items = listOf(),
                    productBasedCollectionPromos = listOf(
                        ProductBasedCollectionPromo(
                            qualificationType = MINIMUM_AMOUNT,
                            minimumOrderAmount = FaireMoney(amountCents = 1000L),
                            type = FREE_DISPLAY,
                            isActive = true,
                            displayProductMetadata = null,
                        ),
                    ),
                )

                assertThatThrownBy {
                    validator.validateCreate(collection)
                }.isInstanceOf(ProductBasedCollectionValidationException::class.java)
                    .hasFieldOrPropertyWithValue("type", Type.PRODUCT_BASED_COLLECTION_PROMO_VALIDATION)
            }
        }
    }

    @Nested
    inner class ValidateUpdateTests {

        @Test
        fun `should throw exception for DELETED state`() {
            val collection = ProductBasedCollection(
                state = DELETED,
                type = COLLECTION,
                brandToken = "b_btoken",
                name = "Test Collection",
            )

            assertThatThrownBy {
                validator.validateUpdate(collection)
            }.isInstanceOf(ProductBasedCollectionValidationException::class.java)
                .hasFieldOrPropertyWithValue("type", Type.PRODUCT_BASED_COLLECTION_INVALID_STATE)
        }
    }

    @Test
    fun `validateItemsUpdate throws when the resulting count exceeds the limit`() {
        val (brandToken, dbCollection, session) = setupValidateItemsUpdateMocks(
            productIdsByToken = mapOf(PRODUCT_TOKEN to PRODUCT_ID),
            items = List(MAX_ITEMS_PER_COLLECTION) { CollectionItem(productId = OTHER_PRODUCT_ID) },
        )

        assertThatThrownBy {
            validator.validateItemsUpdate(
                session = session,
                brandToken = brandToken,
                dbProductBasedCollection = dbCollection,
                updateRequest = UpdateProductBasedCollectionItemRequest(
                    createdItems = listOf(createdItem(PRODUCT_TOKEN)),
                ),
            )
        }.isInstanceOf(ProductBasedCollectionValidationException::class.java)
            .hasFieldOrPropertyWithValue("type", Type.PRODUCT_BASED_COLLECTION_TOO_MANY_PRODUCTS)
    }

    @Test
    fun `validateItemsUpdate allows updates that keep the count at the limit`() {
        val (brandToken, dbCollection, session) = setupValidateItemsUpdateMocks(
            productIdsByToken = mapOf(PRODUCT_TOKEN to PRODUCT_ID),
            items = List(MAX_ITEMS_PER_COLLECTION - 1) { CollectionItem(productId = OTHER_PRODUCT_ID) },
        )

        val outcome = validator.validateItemsUpdate(
            session = session,
            brandToken = brandToken,
            dbProductBasedCollection = dbCollection,
            updateRequest = UpdateProductBasedCollectionItemRequest(
                createdItems = listOf(createdItem(PRODUCT_TOKEN)),
            ),
        )

        assertThat(outcome).isEqualTo(ItemsUpdateOutcome.PROCEED)
    }

    @Test
    fun `validateItemsUpdate throws when only some of the created products are already in the collection`() {
        val (brandToken, dbCollection, session) = setupValidateItemsUpdateMocks(
            productIdsByToken = mapOf(PRODUCT_TOKEN to PRODUCT_ID, OTHER_PRODUCT_TOKEN to UNRELATED_PRODUCT_ID),
            items = listOf(CollectionItem(productId = PRODUCT_ID)),
        )

        assertThatThrownBy {
            validator.validateItemsUpdate(
                session = session,
                brandToken = brandToken,
                dbProductBasedCollection = dbCollection,
                updateRequest = UpdateProductBasedCollectionItemRequest(
                    createdItems = listOf(createdItem(PRODUCT_TOKEN), createdItem(OTHER_PRODUCT_TOKEN)),
                ),
            )
        }.isInstanceOf(ProductBasedCollectionValidationException::class.java)
            .hasFieldOrPropertyWithValue("type", Type.PRODUCT_BASED_COLLECTION_DUPLICATE_PRODUCTS)
    }

    @Test
    fun `validateItemsUpdate throws when the same product is created twice in one request`() {
        val (brandToken, dbCollection, session) = setupValidateItemsUpdateMocks(
            productIdsByToken = mapOf(PRODUCT_TOKEN to PRODUCT_ID),
            items = listOf(CollectionItem(productId = OTHER_PRODUCT_ID)),
        )

        assertThatThrownBy {
            validator.validateItemsUpdate(
                session = session,
                brandToken = brandToken,
                dbProductBasedCollection = dbCollection,
                updateRequest = UpdateProductBasedCollectionItemRequest(
                    createdItems = listOf(createdItem(PRODUCT_TOKEN), createdItem(PRODUCT_TOKEN)),
                ),
            )
        }.isInstanceOf(ProductBasedCollectionValidationException::class.java)
            .hasFieldOrPropertyWithValue("type", Type.PRODUCT_BASED_COLLECTION_DUPLICATE_PRODUCTS)
    }

    @Test
    fun `validateItemsUpdate allows created items whose products are not in the collection`() {
        val (brandToken, dbCollection, session) = setupValidateItemsUpdateMocks(
            productIdsByToken = mapOf(PRODUCT_TOKEN to PRODUCT_ID),
            items = listOf(CollectionItem(productId = OTHER_PRODUCT_ID)),
        )

        val outcome = validator.validateItemsUpdate(
            session = session,
            brandToken = brandToken,
            dbProductBasedCollection = dbCollection,
            updateRequest = UpdateProductBasedCollectionItemRequest(
                createdItems = listOf(createdItem(PRODUCT_TOKEN)),
            ),
        )

        assertThat(outcome).isEqualTo(ItemsUpdateOutcome.PROCEED)
    }

    @Test
    fun `validateItemsUpdate allows re-creating an item that is deleted in the same request`() {
        val (brandToken, dbCollection, session) = setupValidateItemsUpdateMocks(
            productIdsByToken = mapOf(PRODUCT_TOKEN to PRODUCT_ID),
            items = listOf(CollectionItem(productId = PRODUCT_ID, itemToken = ITEM_TOKEN)),
        )

        val outcome = validator.validateItemsUpdate(
            session = session,
            brandToken = brandToken,
            dbProductBasedCollection = dbCollection,
            updateRequest = UpdateProductBasedCollectionItemRequest(
                createdItems = listOf(createdItem(PRODUCT_TOKEN)),
                deletedItems = listOf(ProductBasedCollectionItem(token = ITEM_TOKEN.id)),
            ),
        )

        assertThat(outcome).isEqualTo(ItemsUpdateOutcome.PROCEED)
    }

    @Test
    fun `validateItemsUpdate skips a request that has already been applied`() {
        val (brandToken, dbCollection, session) = setupValidateItemsUpdateMocks(
            productIdsByToken = mapOf(PRODUCT_TOKEN to PRODUCT_ID),
            items = listOf(CollectionItem(productId = PRODUCT_ID)),
        )

        val outcome = validator.validateItemsUpdate(
            session = session,
            brandToken = brandToken,
            dbProductBasedCollection = dbCollection,
            updateRequest = UpdateProductBasedCollectionItemRequest(
                createdItems = listOf(createdItem(PRODUCT_TOKEN)),
                deletedItems = listOf(ProductBasedCollectionItem(token = ITEM_TOKEN.id)),
            ),
        )

        assertThat(outcome).isEqualTo(ItemsUpdateOutcome.ALREADY_APPLIED)
    }

    @Test
    fun `validateItemsUpdate throws when a created item carries no product token`() {
        val (brandToken, dbCollection, session) = setupValidateItemsUpdateMocks(
            items = listOf(CollectionItem(productId = PRODUCT_ID)),
        )

        assertThatThrownBy {
            validator.validateItemsUpdate(
                session = session,
                brandToken = brandToken,
                dbProductBasedCollection = dbCollection,
                updateRequest = UpdateProductBasedCollectionItemRequest(
                    createdItems = listOf(ProductBasedCollectionItem()),
                ),
            )
        }.isInstanceOf(ApiException::class.java)
            .hasMessageContaining("product inside collection item is mandatory")
    }

    @Test
    fun `validateItemsUpdate returns NO_OP for a request that creates and deletes nothing`() {
        val (brandToken, dbCollection, session) = setupValidateItemsUpdateMocks(
            items = listOf(CollectionItem(productId = PRODUCT_ID)),
        )

        val outcome = validator.validateItemsUpdate(
            session = session,
            brandToken = brandToken,
            dbProductBasedCollection = dbCollection,
            updateRequest = UpdateProductBasedCollectionItemRequest(),
        )

        assertThat(outcome).isEqualTo(ItemsUpdateOutcome.NO_OP)
    }

    @Test
    fun `validateItemsUpdate does not skip a request whose deleted items are still in the collection`() {
        val (brandToken, dbCollection, session) = setupValidateItemsUpdateMocks(
            productIdsByToken = mapOf(PRODUCT_TOKEN to PRODUCT_ID),
            items = listOf(
                CollectionItem(productId = PRODUCT_ID),
                CollectionItem(productId = OTHER_PRODUCT_ID, itemToken = ITEM_TOKEN),
            ),
        )

        assertThatThrownBy {
            validator.validateItemsUpdate(
                session = session,
                brandToken = brandToken,
                dbProductBasedCollection = dbCollection,
                updateRequest = UpdateProductBasedCollectionItemRequest(
                    createdItems = listOf(createdItem(PRODUCT_TOKEN)),
                    deletedItems = listOf(ProductBasedCollectionItem(token = ITEM_TOKEN.id)),
                ),
            )
        }.isInstanceOf(ProductBasedCollectionValidationException::class.java)
            .hasFieldOrPropertyWithValue("type", Type.PRODUCT_BASED_COLLECTION_DUPLICATE_PRODUCTS)
    }

    private data class CollectionItem(
        val productId: Id<DbBackendProduct>,
        val itemToken: Token<PRODUCT_BASED_COLLECTION_ITEM> = Token.generate(),
    )

    private data class ValidateItemsUpdateMocks(
        val brandToken: Token<BRAND>,
        val dbCollection: DbProductBasedCollection,
        val session: ReadSession,
    )

    private fun setupValidateItemsUpdateMocks(
        productIdsByToken: Map<Token<PRODUCT>, Id<DbBackendProduct>> = mapOf(),
        items: List<CollectionItem> = listOf(),
    ): ValidateItemsUpdateMocks {
        val brandToken = "b_btoken".toToken<BRAND>()
        val collectionToken = "p_ctoken".toToken<PRODUCT_BASED_COLLECTION>()
        val session = mockk<ReadSession>(relaxed = true)
        val dbBrand = mockk<DbBrandReferenceById>(relaxed = true)
        every { dbBrand.token } returns brandToken
        val dbCollection = mockk<DbProductBasedCollection>(relaxed = true)
        every { dbCollection.brand } returns dbBrand
        every { dbCollection.token } returns collectionToken
        every { dbCollection.state } returns PUBLISHED

        mockkObject(BrandPromoCollectionQueries, ProductBasedCollectionQueries, ProductQueries)
        every {
            BrandPromoCollectionQueries.singleOrNullByProductBasedCollection(session = session, dbProductBasedCollection = dbCollection)
        } returns null
        every { ProductQueries.findIdsByTokens(session, any()) } answers {
            productIdsByToken.filterKeys { it in secondArg<Collection<Token<PRODUCT>>>() }
        }
        every {
            ProductBasedCollectionQueries.getAllProductBasedCollectionItems(
                session = session,
                productBasedCollectionToken = collectionToken,
            )
        } returns items.map { item ->
            DbProductBasedCollectionItem(
                token = item.itemToken,
                collection = collectionStub,
                product = productStub,
            ).apply {
                productId = item.productId
            }
        }

        return ValidateItemsUpdateMocks(brandToken, dbCollection, session)
    }

    private fun createdItem(productToken: Token<PRODUCT>): ProductBasedCollectionItem {
        return ProductBasedCollectionItem(
            product = ProductBasedCollectionItem.ProductBasedCollectionProduct(productToken = productToken.id),
        )
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidUpdateCases")
    fun `validateUpdate throws on invalid input`(
        @Suppress("UNUSED_PARAMETER") description: String,
        collection: ProductBasedCollection,
        expectedType: Type,
    ) {
        assertThatThrownBy { validator.validateUpdate(collection) }
            .isInstanceOf(ProductBasedCollectionValidationException::class.java)
            .hasFieldOrPropertyWithValue("type", expectedType)
    }

    companion object {
        @JvmStatic
        fun invalidUpdateCases(): List<Arguments> {
            val validImage = Image(url = "http://example.com/image.jpg")
            val validItems = listOf(ProductBasedCollectionItem())
            fun case(
                description: String,
                state: ProductBasedCollectionState? = DRAFT,
                brandToken: String? = "b_btoken",
                name: String? = "Test Collection",
                image: Image? = validImage,
                items: List<ProductBasedCollectionItem> = validItems,
                expectedType: Type,
            ): Arguments = Arguments.of(
                description,
                ProductBasedCollection(
                    state = state,
                    type = COLLECTION,
                    brandToken = brandToken,
                    name = name,
                    image = image,
                    items = items,
                ),
                expectedType,
            )
            return listOf(
                case("state UNKNOWN", state = PRODUCT_BASED_COLLECTION_STATE_UNKNOWN, expectedType = Type.PRODUCT_BASED_COLLECTION_INVALID_STATE),
                case("state null", state = null, expectedType = Type.PRODUCT_BASED_COLLECTION_INVALID_STATE),
                case("DRAFT name null", state = DRAFT, name = null, expectedType = Type.PRODUCT_BASED_COLLECTION_INVALID_NAME),
                case("DRAFT name blank", state = DRAFT, name = "", expectedType = Type.PRODUCT_BASED_COLLECTION_INVALID_NAME),
                case("DRAFT brandToken null", state = DRAFT, brandToken = null, expectedType = Type.PRODUCT_BASED_COLLECTION_INVALID_BRAND),
                case("ARCHIVED missing image", state = ARCHIVED, image = null, expectedType = Type.PRODUCT_BASED_COLLECTION_INVALID_IMAGE),
                case("PUBLISHED missing image", state = PUBLISHED, image = null, expectedType = Type.PRODUCT_BASED_COLLECTION_INVALID_IMAGE),
            )
        }
    }
}
