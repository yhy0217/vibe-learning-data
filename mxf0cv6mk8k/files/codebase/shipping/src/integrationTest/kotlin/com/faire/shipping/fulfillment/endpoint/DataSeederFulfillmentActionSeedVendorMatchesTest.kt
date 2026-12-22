package com.faire.shipping.fulfillment.endpoint

import com.faire.api.ApiException
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.env.Env.Companion.PRODUCTION
import com.faire.core.env.Env.Companion.STAGING2
import com.faire.core.env.FakeEnv
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.shipping.TestShippingCrdbAppModule
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentProductVendorMatchesTable
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentProductVendorMatchesQueries
import com.faire.shipping.proto.FulfillmentVendor
import com.faire.shipping.proto.SeedFulfillmentProductVendorMatchesRequest
import com.faire.shipping.proto.SeedProductOptionVendorMatch
import com.faire.shipping.proto.SeedProductVendorMatch
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class DataSeederFulfillmentActionSeedVendorMatchesTest {
    @MiskTestModule
    private val module = TestShippingCrdbAppModule()

    @Inject
    private lateinit var dataSeederFulfillmentAction: DataSeederFulfillmentAction

    @Inject
    @CrdbDefaultCustom
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var env: FakeEnv

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Test
    fun `seedProductVendorMatches creates product-level and option-level matches`() {
        val productToken = Token.generate<PRODUCT>()
        val optionToken = Token.generate<PRODUCT_OPTION>()

        env.of(STAGING2) {
            actionScopedRequestInformationProvider.enteringActionScope {
                dataSeederFulfillmentAction.seedProductVendorMatches(
                    SeedFulfillmentProductVendorMatchesRequest(
                        productMatches = listOf(
                            SeedProductVendorMatch(
                                productToken = productToken.id,
                                vendorId = "vendor-product-123",
                                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                                productOptionMatches = listOf(
                                    SeedProductOptionVendorMatch(
                                        productOptionToken = optionToken.id,
                                        vendorProductId = "vendor-option-456",
                                        vendorInventoryId = "vendor-inventory-789",
                                    ),
                                ),
                            ),
                        ),
                    ),
                )
            }
        }

        val productMatch = transactor.callPrimary { session ->
            FulfillmentProductVendorMatchesQueries.singleOrNullByProductAndOption(
                session = session,
                productToken = productToken,
                productOptionToken = null,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            )
        }

        assertThat(productMatch).isNotNull()
        assertThat(productMatch!!.vendorProductId).isEqualTo("vendor-product-123")
        assertThat(productMatch.vendorInventoryId).isEqualTo("vendor-product-123")

        val optionMatch = transactor.callPrimary { session ->
            FulfillmentProductVendorMatchesQueries.singleOrNullByProductAndOption(
                session = session,
                productToken = productToken,
                productOptionToken = optionToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            )
        }

        assertThat(optionMatch).isNotNull()
        assertThat(optionMatch!!.vendorProductId).isEqualTo("vendor-option-456")
        assertThat(optionMatch.vendorInventoryId).isEqualTo("vendor-inventory-789")
    }

    @Test
    fun `seedProductVendorMatches updates existing matches`() {
        val productToken = Token.generate<PRODUCT>()

        env.of(STAGING2) {
            actionScopedRequestInformationProvider.enteringActionScope {
                dataSeederFulfillmentAction.seedProductVendorMatches(
                    SeedFulfillmentProductVendorMatchesRequest(
                        productMatches = listOf(
                            SeedProductVendorMatch(
                                productToken = productToken.id,
                                vendorId = "original-vendor-id",
                                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                            ),
                        ),
                    ),
                )

                dataSeederFulfillmentAction.seedProductVendorMatches(
                    SeedFulfillmentProductVendorMatchesRequest(
                        productMatches = listOf(
                            SeedProductVendorMatch(
                                productToken = productToken.id,
                                vendorId = "updated-vendor-id",
                                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                            ),
                        ),
                    ),
                )
            }
        }

        val match = transactor.callPrimary { session ->
            FulfillmentProductVendorMatchesQueries.singleOrNullByProductAndOption(
                session = session,
                productToken = productToken,
                productOptionToken = null,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            )
        }

        assertThat(match).isNotNull()
        assertThat(match!!.vendorProductId).isEqualTo("updated-vendor-id")
        assertThat(match.vendorInventoryId).isEqualTo("updated-vendor-id")
    }

    @Test
    fun `seedProductVendorMatches reseeding an identical option match succeeds without a duplicate-key error`() {
        val productToken = Token.generate<PRODUCT>()
        val optionToken = Token.generate<PRODUCT_OPTION>()

        env.of(STAGING2) {
            val request = SeedFulfillmentProductVendorMatchesRequest(
                productMatches = listOf(
                    SeedProductVendorMatch(
                        productToken = productToken.id,
                        vendorId = "vendor-product-123",
                        fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                        productOptionMatches = listOf(
                            SeedProductOptionVendorMatch(
                                productOptionToken = optionToken.id,
                                vendorProductId = "vendor-option-456",
                                vendorInventoryId = "vendor-inventory-789",
                            ),
                        ),
                    ),
                ),
            )
            actionScopedRequestInformationProvider.enteringActionScope {
                dataSeederFulfillmentAction.seedProductVendorMatches(request)
                dataSeederFulfillmentAction.seedProductVendorMatches(request)
            }
        }

        val optionMatch = transactor.callPrimary { session ->
            FulfillmentProductVendorMatchesQueries.singleOrNullByProductAndOption(
                session = session,
                productToken = productToken,
                productOptionToken = optionToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            )
        }

        assertThat(optionMatch).isNotNull()
        assertThat(optionMatch!!.isDeleted).isFalse()
        assertThat(optionMatch.vendorProductId).isEqualTo("vendor-option-456")
    }

    @Test
    fun `seedProductVendorMatches removes stale matches sharing a vendor inventory id`() {
        val originalProductToken = Token.generate<PRODUCT>()
        val originalOptionToken = Token.generate<PRODUCT_OPTION>()
        val newProductToken = Token.generate<PRODUCT>()
        val newOptionToken = Token.generate<PRODUCT_OPTION>()

        env.of(STAGING2) {
            actionScopedRequestInformationProvider.enteringActionScope {
                dataSeederFulfillmentAction.seedProductVendorMatches(
                    SeedFulfillmentProductVendorMatchesRequest(
                        productMatches = listOf(
                            SeedProductVendorMatch(
                                productToken = originalProductToken.id,
                                vendorId = "shared-vendor-product",
                                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                                productOptionMatches = listOf(
                                    SeedProductOptionVendorMatch(
                                        productOptionToken = originalOptionToken.id,
                                        vendorProductId = "vendor-option-456",
                                        vendorInventoryId = "shared-vendor-inventory",
                                    ),
                                ),
                            ),
                        ),
                    ),
                )

                // Re-seed the same vendor inventory IDs onto fresh tokens.
                dataSeederFulfillmentAction.seedProductVendorMatches(
                    SeedFulfillmentProductVendorMatchesRequest(
                        productMatches = listOf(
                            SeedProductVendorMatch(
                                productToken = newProductToken.id,
                                vendorId = "shared-vendor-product",
                                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                                productOptionMatches = listOf(
                                    SeedProductOptionVendorMatch(
                                        productOptionToken = newOptionToken.id,
                                        vendorProductId = "vendor-option-456",
                                        vendorInventoryId = "shared-vendor-inventory",
                                    ),
                                ),
                            ),
                        ),
                    ),
                )
            }
        }

        val productMatches = transactor.callReplicaReadOnly { session ->
            FulfillmentProductVendorMatchesQueries.findByVendorInventoryIds(
                session = session,
                vendorInventoryIds = setOf("shared-vendor-product", "shared-vendor-inventory"),
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            )
        }

        // One match per vendor inventory id, pointing at the new tokens.
        assertThat(productMatches).hasSize(2)
        assertThat(productMatches.map { it.productToken }).containsOnly(newProductToken)
        assertThat(productMatches.mapNotNull { it.productOptionToken }).containsExactly(newOptionToken)

        val staleMatches = transactor.callReplicaReadOnly { session ->
            session.createYawnCriteria(DbFulfillmentProductVendorMatchesTable) { table ->
                addEq(table.fulfillmentVendor, FulfillmentVendor.SHIPBOB)
                addEq(table.productToken, originalProductToken)
            }.list()
        }
        assertThat(staleMatches).hasSize(2)
        assertThat(staleMatches).allMatch { it.isDeleted }
        // The option-level tombstone's option token is cleared so a later reseed of that same option token
        // (from a separate, later request) doesn't collide with it on unq_fulfillment_vendor__product_option_token.
        assertThat(staleMatches.mapNotNull { it.productOptionToken }).isEmpty()
    }

    @Test
    fun `seedProductVendorMatches reuses an option token that was superseded by an earlier separate reseed`() {
        val originalProductToken = Token.generate<PRODUCT>()
        val originalOptionToken = Token.generate<PRODUCT_OPTION>()
        val newProductToken = Token.generate<PRODUCT>()
        val newOptionToken = Token.generate<PRODUCT_OPTION>()

        env.of(STAGING2) {
            actionScopedRequestInformationProvider.enteringActionScope {
                // Call A: seed the original pair.
                dataSeederFulfillmentAction.seedProductVendorMatches(
                    SeedFulfillmentProductVendorMatchesRequest(
                        productMatches = listOf(
                            SeedProductVendorMatch(
                                productToken = originalProductToken.id,
                                vendorId = "call-a-vendor-product",
                                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                                productOptionMatches = listOf(
                                    SeedProductOptionVendorMatch(
                                        productOptionToken = originalOptionToken.id,
                                        vendorProductId = "vendor-option-456",
                                        vendorInventoryId = "call-a-vendor-inventory",
                                    ),
                                ),
                            ),
                        ),
                    ),
                )

                // Call B: a separate, later reseed supersedes it with fresh tokens, tombstoning the original.
                dataSeederFulfillmentAction.seedProductVendorMatches(
                    SeedFulfillmentProductVendorMatchesRequest(
                        productMatches = listOf(
                            SeedProductVendorMatch(
                                productToken = newProductToken.id,
                                vendorId = "call-a-vendor-product",
                                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                                productOptionMatches = listOf(
                                    SeedProductOptionVendorMatch(
                                        productOptionToken = newOptionToken.id,
                                        vendorProductId = "vendor-option-456",
                                        vendorInventoryId = "call-a-vendor-inventory",
                                    ),
                                ),
                            ),
                        ),
                    ),
                )

                // Call C: a much later, separate reseed resubmits the exact original, now-abandoned pair.
                dataSeederFulfillmentAction.seedProductVendorMatches(
                    SeedFulfillmentProductVendorMatchesRequest(
                        productMatches = listOf(
                            SeedProductVendorMatch(
                                productToken = originalProductToken.id,
                                vendorId = "call-c-vendor-product",
                                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                                productOptionMatches = listOf(
                                    SeedProductOptionVendorMatch(
                                        productOptionToken = originalOptionToken.id,
                                        vendorProductId = "vendor-option-789",
                                        vendorInventoryId = "call-c-vendor-inventory",
                                    ),
                                ),
                            ),
                        ),
                    ),
                )
            }
        }

        val optionMatch = transactor.callPrimary { session ->
            FulfillmentProductVendorMatchesQueries.singleOrNullByProductAndOption(
                session = session,
                productToken = originalProductToken,
                productOptionToken = originalOptionToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            )
        }

        assertThat(optionMatch).isNotNull()
        assertThat(optionMatch!!.isDeleted).isFalse()
        assertThat(optionMatch.vendorProductId).isEqualTo("vendor-option-789")
    }

    @Test
    fun `seedProductVendorMatches rejects invalid requests`() {
        env.of(STAGING2) {
            assertThatThrownBy {
                dataSeederFulfillmentAction.seedProductVendorMatches(
                    SeedFulfillmentProductVendorMatchesRequest(productMatches = listOf()),
                )
            }.isInstanceOf(ApiException::class.java)
                .hasMessageContaining("productMatches must not be empty")

            assertThatThrownBy {
                dataSeederFulfillmentAction.seedProductVendorMatches(
                    SeedFulfillmentProductVendorMatchesRequest(
                        productMatches = listOf(
                            SeedProductVendorMatch(
                                vendorId = "vendor-id",
                                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                            ),
                        ),
                    ),
                )
            }.isInstanceOf(ApiException::class.java)
                .hasMessageContaining("productToken is required")

            assertThatThrownBy {
                dataSeederFulfillmentAction.seedProductVendorMatches(
                    SeedFulfillmentProductVendorMatchesRequest(
                        productMatches = listOf(
                            SeedProductVendorMatch(
                                productToken = Token.generate<PRODUCT>().id,
                                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                            ),
                        ),
                    ),
                )
            }.isInstanceOf(ApiException::class.java)
                .hasMessageContaining("vendorId is required")

            assertThatThrownBy {
                dataSeederFulfillmentAction.seedProductVendorMatches(
                    SeedFulfillmentProductVendorMatchesRequest(
                        productMatches = listOf(
                            SeedProductVendorMatch(
                                productToken = Token.generate<PRODUCT>().id,
                                vendorId = "vendor-id",
                                fulfillmentVendor = FulfillmentVendor.FULFILLMENT_VENDOR_UNKNOWN,
                            ),
                        ),
                    ),
                )
            }.isInstanceOf(ApiException::class.java)
                .hasMessageContaining("fulfillmentVendor must not be UNKNOWN")

            assertThatThrownBy {
                dataSeederFulfillmentAction.seedProductVendorMatches(
                    SeedFulfillmentProductVendorMatchesRequest(
                        productMatches = listOf(
                            SeedProductVendorMatch(
                                productToken = Token.generate<PRODUCT>().id,
                                vendorId = "vendor-id",
                                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                                productOptionMatches = listOf(
                                    SeedProductOptionVendorMatch(
                                        productOptionToken = "invalid-token",
                                        vendorProductId = "vendor-product-id",
                                        vendorInventoryId = "vendor-inventory-id",
                                    ),
                                ),
                            ),
                        ),
                    ),
                )
            }.isInstanceOf(ApiException::class.java)
                .hasMessageContaining("productOptionToken must be a valid product option token")
        }
    }

    @Test
    fun `seedProductVendorMatches rejects request in production environment`() {
        env.of(PRODUCTION) {
            assertThatThrownBy {
                dataSeederFulfillmentAction.seedProductVendorMatches(
                    SeedFulfillmentProductVendorMatchesRequest(
                        productMatches = listOf(
                            SeedProductVendorMatch(
                                productToken = Token.generate<PRODUCT>().id,
                                vendorId = "vendor-id",
                                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                            ),
                        ),
                    ),
                )
            }.isInstanceOf(ApiException::class.java)
                .hasMessageContaining("only available in prerelease or staging environments")
        }
    }
}
