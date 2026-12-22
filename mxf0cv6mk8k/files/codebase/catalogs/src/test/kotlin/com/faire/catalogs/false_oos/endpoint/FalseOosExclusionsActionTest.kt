package com.faire.catalogs.false_oos.endpoint

import com.faire.api.ApiException
import com.faire.api.ForbiddenException
import com.faire.catalogs.false_oos.persistence.entities.FalseOosExclusionReason
import com.faire.catalogs.false_oos.persistence.queries.BrandProductOptionExclusionKey
import com.faire.catalogs.false_oos.service.FalseOosExclusionService
import com.faire.catalogs.proto.DeleteFalseOosExclusionsRequest
import com.faire.catalogs.proto.FalseOosExclusionEntry
import com.faire.catalogs.proto.UpsertFalseOosExclusionsRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.product.ProductOwnershipChecker
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import com.faire.catalogs.proto.FalseOosExclusionReason as FalseOosExclusionReasonProto

@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
internal class FalseOosExclusionsActionTest {
    private val sessionDataProvider = mockk<SessionDataProvider>()
    private val productOwnershipChecker = FakeProductOwnershipChecker()
    private val falseOosExclusionService = FakeFalseOosExclusionService()

    private val brandToken = Token.generate<BRAND>()
    private val productOptionToken1 = Token.generate<PRODUCT_OPTION>()
    private val productOptionToken2 = Token.generate<PRODUCT_OPTION>()

    private lateinit var action: FalseOosExclusionsAction

    @BeforeEach
    fun setUp() {
        action = FalseOosExclusionsAction(
            sessionDataProvider = sessionDataProvider,
            productOwnershipChecker = productOwnershipChecker.instance,
            falseOosExclusionService = falseOosExclusionService.instance,
        )
    }

    @Test
    fun `upsert with valid entries delegates to service and returns response`() {
        givenBrandSession(brandToken)
        productOwnershipChecker.ownershipResult = true
        falseOosExclusionService.upsertReturnValue = 2

        action.upsertExclusions(
            UpsertFalseOosExclusionsRequest(
                entries = listOf(
                    FalseOosExclusionEntry(
                        productOptionToken = productOptionToken1.id,
                        reason = FalseOosExclusionReasonProto.FALSE_OOS_EXCLUSION_REASON_OUT_OF_STOCK,
                        reasonText = null,
                    ),
                    FalseOosExclusionEntry(
                        productOptionToken = productOptionToken2.id,
                        reason = FalseOosExclusionReasonProto.FALSE_OOS_EXCLUSION_REASON_OTHER,
                        reasonText = "brand-typed",
                    ),
                ),
            ),
        )

        assertThat(falseOosExclusionService.upsertCalls.single()).containsExactly(
            FalseOosExclusionService.ExclusionEntry(
                brandToken = brandToken,
                productOptionToken = productOptionToken1,
                reason = FalseOosExclusionReason.OUT_OF_STOCK,
                reasonText = null,
            ),
            FalseOosExclusionService.ExclusionEntry(
                brandToken = brandToken,
                productOptionToken = productOptionToken2,
                reason = FalseOosExclusionReason.OTHER,
                reasonText = "brand-typed",
            ),
        )
    }

    @Test
    fun `upsert verifies ownership against the calling brand`() {
        givenBrandSession(brandToken)
        productOwnershipChecker.ownershipResult = true

        action.upsertExclusions(
            UpsertFalseOosExclusionsRequest(
                entries = listOf(
                    FalseOosExclusionEntry(
                        productOptionToken = productOptionToken1.id,
                        reason = FalseOosExclusionReasonProto.FALSE_OOS_EXCLUSION_REASON_OUT_OF_STOCK,
                    ),
                ),
            ),
        )

        assertThat(productOwnershipChecker.ownershipCalls).containsExactly(
            FakeProductOwnershipChecker.OwnershipCall(
                brandToken = brandToken,
                productOptionTokens = setOf(productOptionToken1),
            ),
        )
    }

    @Test
    fun `delete with valid product options delegates to service`() {
        givenBrandSession(brandToken)
        productOwnershipChecker.ownershipResult = true

        action.deleteExclusions(
            DeleteFalseOosExclusionsRequest(
                productOptionTokens = listOf(productOptionToken1.id, productOptionToken2.id),
            ),
        )

        assertThat(falseOosExclusionService.deleteCalls).hasSize(1)
        assertThat(falseOosExclusionService.deleteCalls.single().toSet()).isEqualTo(
            setOf(
                BrandProductOptionExclusionKey(brandToken, productOptionToken1),
                BrandProductOptionExclusionKey(brandToken, productOptionToken2),
            ),
        )
    }

    @Test
    fun `upsert dedupes repeated productOptionTokens, last-write-wins`() {
        givenBrandSession(brandToken)
        productOwnershipChecker.ownershipResult = true
        falseOosExclusionService.upsertReturnValue = 2

        // Three entries, two for productOptionToken1 (the second should win) and one for productOptionToken2.
        action.upsertExclusions(
            UpsertFalseOosExclusionsRequest(
                entries = listOf(
                    FalseOosExclusionEntry(
                        productOptionToken = productOptionToken1.id,
                        reason = FalseOosExclusionReasonProto.FALSE_OOS_EXCLUSION_REASON_OUT_OF_STOCK,
                        reasonText = null,
                    ),
                    FalseOosExclusionEntry(
                        productOptionToken = productOptionToken1.id,
                        reason = FalseOosExclusionReasonProto.FALSE_OOS_EXCLUSION_REASON_DISCONTINUED,
                        reasonText = null,
                    ),
                    FalseOosExclusionEntry(
                        productOptionToken = productOptionToken2.id,
                        reason = FalseOosExclusionReasonProto.FALSE_OOS_EXCLUSION_REASON_OUT_OF_STOCK,
                        reasonText = null,
                    ),
                ),
            ),
        )

        val upsertedEntries = falseOosExclusionService.upsertCalls.single()
        assertThat(upsertedEntries.map { it.productOptionToken })
            .containsExactly(productOptionToken1, productOptionToken2)
        // Last-write-wins: productOptionToken1 should carry DISCONTINUED (the second entry), not OUT_OF_STOCK.
        assertThat(upsertedEntries.single { it.productOptionToken == productOptionToken1 }.reason)
            .isEqualTo(FalseOosExclusionReason.DISCONTINUED)
    }

    @Test
    fun `upsert drops reasonText for non-OTHER reasons even if the client sent text`() {
        givenBrandSession(brandToken)
        productOwnershipChecker.ownershipResult = true
        falseOosExclusionService.upsertReturnValue = 2

        action.upsertExclusions(
            UpsertFalseOosExclusionsRequest(
                entries = listOf(
                    FalseOosExclusionEntry(
                        productOptionToken = productOptionToken1.id,
                        reason = FalseOosExclusionReasonProto.FALSE_OOS_EXCLUSION_REASON_OUT_OF_STOCK,
                        reasonText = "should be dropped",
                    ),
                    FalseOosExclusionEntry(
                        productOptionToken = productOptionToken2.id,
                        reason = FalseOosExclusionReasonProto.FALSE_OOS_EXCLUSION_REASON_DISCONTINUED,
                        reasonText = "also dropped",
                    ),
                ),
            ),
        )

        // reasonText is only meaningful when reason == OTHER per the proto contract; the action drops
        // brand-supplied text at the boundary for any other reason.
        assertThat(falseOosExclusionService.upsertCalls.single().map { it.reasonText })
            .containsExactly(null, null)
    }

    @Test
    fun `upsert with reason=null persists with no reason text and default reason`() {
        givenBrandSession(brandToken)
        productOwnershipChecker.ownershipResult = true
        falseOosExclusionService.upsertReturnValue = 1

        action.upsertExclusions(
            UpsertFalseOosExclusionsRequest(
                entries = listOf(
                    FalseOosExclusionEntry(
                        productOptionToken = productOptionToken1.id,
                        reason = null,
                        reasonText = null,
                    ),
                ),
            ),
        )

        val entry = falseOosExclusionService.upsertCalls.single().single()
        assertThat(entry.reasonText).isNull()
        // Reason is not nullable in the domain — null reasons surface as the OUT_OF_STOCK default
        // while keeping the service contract unchanged.
        assertThat(entry.reason).isEqualTo(FalseOosExclusionReason.OUT_OF_STOCK)
    }

    @Test
    fun `upsert maps the reserved-for reasons to their domain values`() {
        givenBrandSession(brandToken)
        productOwnershipChecker.ownershipResult = true
        falseOosExclusionService.upsertReturnValue = 2

        action.upsertExclusions(
            UpsertFalseOosExclusionsRequest(
                entries = listOf(
                    FalseOosExclusionEntry(
                        productOptionToken = productOptionToken1.id,
                        reason = FalseOosExclusionReasonProto.FALSE_OOS_EXCLUSION_REASON_RESERVED_FOR_DTC,
                        reasonText = null,
                    ),
                    FalseOosExclusionEntry(
                        productOptionToken = productOptionToken2.id,
                        reason = FalseOosExclusionReasonProto.FALSE_OOS_EXCLUSION_REASON_RESERVED_FOR_OTHER_WHOLESALE,
                        reasonText = null,
                    ),
                ),
            ),
        )

        val upsertedEntries = falseOosExclusionService.upsertCalls.single()
        assertThat(upsertedEntries.single { it.productOptionToken == productOptionToken1 }.reason)
            .isEqualTo(FalseOosExclusionReason.RESERVED_FOR_DTC)
        assertThat(upsertedEntries.single { it.productOptionToken == productOptionToken2 }.reason)
            .isEqualTo(FalseOosExclusionReason.RESERVED_FOR_OTHER_WHOLESALE)
    }

    @Test
    fun `upsert maps the low-inventory reason to its domain value`() {
        givenBrandSession(brandToken)
        productOwnershipChecker.ownershipResult = true
        falseOosExclusionService.upsertReturnValue = 1

        action.upsertExclusions(
            UpsertFalseOosExclusionsRequest(
                entries = listOf(
                    FalseOosExclusionEntry(
                        productOptionToken = productOptionToken1.id,
                        reason = FalseOosExclusionReasonProto.FALSE_OOS_EXCLUSION_REASON_LOW_INVENTORY,
                        reasonText = null,
                    ),
                ),
            ),
        )

        assertThat(falseOosExclusionService.upsertCalls.single().single().reason)
            .isEqualTo(FalseOosExclusionReason.LOW_INVENTORY)
    }

    @Test
    fun `upsert without a brand in session throws forbidden`() {
        val sessionData = mockk<SessionData> {
            every { brandToken } returns null
            every { editingAsBrandToken } returns null
        }
        every { sessionDataProvider.getOrThrow() } returns sessionData

        assertThatThrownBy {
            action.upsertExclusions(
                UpsertFalseOosExclusionsRequest(
                    entries = listOf(
                        FalseOosExclusionEntry(
                            productOptionToken = productOptionToken1.id,
                            reason = FalseOosExclusionReasonProto.FALSE_OOS_EXCLUSION_REASON_OUT_OF_STOCK,
                        ),
                    ),
                ),
            )
        }.isInstanceOf(ForbiddenException::class.java)
            .matches { (it as ApiException).statusCode == 403 }

        assertThat(falseOosExclusionService.upsertCalls).isEmpty()
    }

    @Test
    fun `delete without a brand in session throws forbidden`() {
        val sessionData = mockk<SessionData> {
            every { brandToken } returns null
            every { editingAsBrandToken } returns null
        }
        every { sessionDataProvider.getOrThrow() } returns sessionData

        assertThatThrownBy {
            action.deleteExclusions(
                DeleteFalseOosExclusionsRequest(productOptionTokens = listOf(productOptionToken1.id)),
            )
        }.isInstanceOf(ForbiddenException::class.java)
            .matches { (it as ApiException).statusCode == 403 }

        assertThat(falseOosExclusionService.deleteCalls).isEmpty()
    }

    @Test
    fun `upsert throws forbidden when brand does not own the product option`() {
        givenBrandSession(brandToken)
        productOwnershipChecker.ownershipResult = false

        assertThatThrownBy {
            action.upsertExclusions(
                UpsertFalseOosExclusionsRequest(
                    entries = listOf(
                        FalseOosExclusionEntry(
                            productOptionToken = productOptionToken1.id,
                            reason = FalseOosExclusionReasonProto.FALSE_OOS_EXCLUSION_REASON_OUT_OF_STOCK,
                        ),
                    ),
                ),
            )
        }.isInstanceOf(ForbiddenException::class.java)
            .matches { (it as ApiException).statusCode == 403 }

        assertThat(falseOosExclusionService.upsertCalls).isEmpty()
    }

    @Test
    fun `delete throws forbidden when brand does not own the product option`() {
        givenBrandSession(brandToken)
        productOwnershipChecker.ownershipResult = false

        assertThatThrownBy {
            action.deleteExclusions(
                DeleteFalseOosExclusionsRequest(productOptionTokens = listOf(productOptionToken1.id)),
            )
        }.isInstanceOf(ForbiddenException::class.java)
            .matches { (it as ApiException).statusCode == 403 }

        assertThat(falseOosExclusionService.deleteCalls).isEmpty()
    }

    @Test
    fun `editingAsBrandToken from session is honored when brandToken is null`() {
        val sessionData = mockk<SessionData> {
            every { brandToken } returns null
            every { editingAsBrandToken } returns this@FalseOosExclusionsActionTest.brandToken
        }
        every { sessionDataProvider.getOrThrow() } returns sessionData
        productOwnershipChecker.ownershipResult = true

        action.upsertExclusions(
            UpsertFalseOosExclusionsRequest(
                entries = listOf(
                    FalseOosExclusionEntry(
                        productOptionToken = productOptionToken1.id,
                        reason = FalseOosExclusionReasonProto.FALSE_OOS_EXCLUSION_REASON_OUT_OF_STOCK,
                    ),
                ),
            ),
        )

        assertThat(falseOosExclusionService.upsertCalls).hasSize(1)
    }

    @Test
    fun `upsert with empty entries skips ownership check`() {
        givenBrandSession(brandToken)

        action.upsertExclusions(UpsertFalseOosExclusionsRequest(entries = listOf()))

        assertThat(productOwnershipChecker.ownershipCalls).isEmpty()
    }

    private fun givenBrandSession(brand: Token<BRAND>) {
        val sessionData = mockk<SessionData> {
            every { brandToken } returns brand
            every { editingAsBrandToken } returns null
        }
        every { sessionDataProvider.getOrThrow() } returns sessionData
    }

    /**
     * Records inputs to `areProductOptionsOwnedByBrand(...)` and lets each test seed the boolean
     * result returned to the action.
     *
     * Wraps a relaxed [io.mockk.mockk] of the [ProductOwnershipChecker] interface and stubs the
     * single method the action calls with `every { } answers { }` — no `verify`, `slot`, or
     * `confirmVerified`.
     */
    private class FakeProductOwnershipChecker {
        val instance: ProductOwnershipChecker = mockk(relaxed = true)

        val ownershipCalls: MutableList<OwnershipCall> = mutableListOf()
        var ownershipResult: Boolean = false

        init {
            every {
                instance.areProductOptionsOwnedByBrand(any(), any())
            } answers {
                ownershipCalls += OwnershipCall(
                    brandToken = arg(0),
                    productOptionTokens = arg<Collection<Token<PRODUCT_OPTION>>>(1).toSet(),
                )
                ownershipResult
            }
        }

        data class OwnershipCall(
            val brandToken: Token<BRAND>,
            val productOptionTokens: Set<Token<PRODUCT_OPTION>>,
        )
    }

    /**
     * Records inputs to `upsertExclusions(...)` and `deleteExclusions(...)` and lets each test seed
     * the return value of `upsertExclusions(...)`.
     *
     * Wraps a relaxed [io.mockk.mockk] of the final [FalseOosExclusionService] (the production
     * class is final and cannot be subclassed) and stubs both methods with `every { } answers { }`
     * — no `verify`, `slot`, or `confirmVerified`.
     */
    private class FakeFalseOosExclusionService {
        val instance: FalseOosExclusionService = mockk(relaxed = true)

        val upsertCalls: MutableList<Collection<FalseOosExclusionService.ExclusionEntry>> = mutableListOf()
        val deleteCalls: MutableList<Collection<BrandProductOptionExclusionKey>> = mutableListOf()
        var upsertReturnValue: Int = 0

        init {
            every { instance.upsertExclusions(any()) } answers {
                upsertCalls += arg<Collection<FalseOosExclusionService.ExclusionEntry>>(0)
                upsertReturnValue
            }
            every { instance.deleteExclusions(any()) } answers {
                deleteCalls += arg<Collection<BrandProductOptionExclusionKey>>(0)
                0
            }
        }
    }
}
