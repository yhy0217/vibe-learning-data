package com.faire.catalogs.inventory.actions

import com.faire.api.isConflict
import com.faire.catalogs.inventory.api.InventoryAndStateUpdate
import com.faire.catalogs.inventory.api.InventoryProductOptionRef
import com.faire.catalogs.inventory.api.InventoryProductOptionReferenceFetcher
import com.faire.catalogs.inventory.api.InventoryProductOptionStates
import com.faire.catalogs.inventory.api.ProductInventoryManager
import com.faire.catalogs.inventory.endpoint.UpdateOptionInventoriesAction
import com.faire.catalogs.inventory.jobs.BulkOnHandInventoryUpdateJob
import com.faire.catalogs.inventory.jobs.BulkOnHandInventoryUpdateJob.OptionOnHandUpdate
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.BULK_ON_HAND_INVENTORY_UPDATE_BACKGROUND_ROW_THRESHOLD
import com.faire.cluster.lock.GlobalLock
import com.faire.cluster.lock.wrapper.LockMigrationWorkload
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.CoreSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.persistence.NoopGlobalLock
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.product.ProductCreationSource
import com.faire.product.ProductCreationSourceTracker
import com.faire.product.ProductOwnershipChecker
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.UpdateOptionInventoriesRequest
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.INVENTORY)
internal class UpdateOptionInventoriesActionLockTest {
    private val productOwnershipChecker = mockk<ProductOwnershipChecker>()
    private val sessionDataProvider = mockk<SessionDataProvider>()
    private val productCreationSourceTracker = mockk<ProductCreationSourceTracker>(relaxed = true)
    private val settings = mockk<Settings>()
    private val transactor = mockk<Transactor>()
    private val publishedJobs = mutableListOf<BulkOnHandInventoryUpdateJob>()
    private val jobPublisher = mockk<JobPublisher> {
        every { publishInBatch(any<List<BulkOnHandInventoryUpdateJob>>()) } answers {
            publishedJobs += firstArg<List<BulkOnHandInventoryUpdateJob>>()
        }
    }

    @Test
    fun `returns conflict when bulk update lock is already held for the brand`() {
        val brandToken = Token.generate<BRAND>()
        val optionToken = Token.generate<PRODUCT_OPTION>()
        val recordingManager = RecordingProductInventoryManager()
        val action = createAction(
            brandToken = brandToken,
            globalLock = FakeGlobalLock(lockedLockNames = setOf(bulkUpdateLockName(brandToken))),
            productInventoryManager = recordingManager,
        )

        every {
            productOwnershipChecker.areProductOptionsOwnedByBrand(brandToken, setOf(optionToken))
        } returns true

        assertThatThrownBy {
            action.updateOptionInventories(onHandUpdateRequest(optionToken))
        }.isConflict("An inventory update is already in progress for this brand")

        assertThat(recordingManager.updateOnHandInventoriesCallCount).isEqualTo(0)
    }

    @Test
    fun `runs on hand bulk update under a per-brand lock`() {
        val brandToken = Token.generate<BRAND>()
        val otherBrandToken = Token.generate<BRAND>()
        val optionToken = Token.generate<PRODUCT_OPTION>()
        val fakeGlobalLock = FakeGlobalLock(lockedLockNames = setOf(bulkUpdateLockName(otherBrandToken)))
        val recordingManager = RecordingProductInventoryManager()
        val action = createAction(brandToken, fakeGlobalLock, recordingManager)

        every {
            productOwnershipChecker.areProductOptionsOwnedByBrand(brandToken, setOf(optionToken))
        } returns true

        action.updateOptionInventories(onHandUpdateRequest(optionToken, quantity = 5))

        assertThat(recordingManager.updateOnHandInventoriesCallCount).isEqualTo(1)
        assertThat(recordingManager.lastOnHandUpdate).isEqualTo(
            mapOf(optionToken to InventoryQuantity.fromNullableLong(5)),
        )
        assertThat(fakeGlobalLock.lockNames).containsExactly(bulkUpdateLockName(brandToken))
    }

    @Test
    fun `does not take the bulk update lock for available inventory updates`() {
        val brandToken = Token.generate<BRAND>()
        val optionToken = Token.generate<PRODUCT_OPTION>()
        val fakeGlobalLock = FakeGlobalLock()
        val recordingManager = RecordingProductInventoryManager()
        val action = createAction(brandToken, fakeGlobalLock, recordingManager)

        every {
            productOwnershipChecker.areProductOptionsOwnedByBrand(brandToken, setOf(optionToken))
        } returns true

        action.updateOptionInventories(
            UpdateOptionInventoriesRequest(
                updatesByToken = mapOf(
                    optionToken.id to UpdateOptionInventoriesRequest.OptionUpdate(newQuantity = 3),
                ),
            ),
        )

        assertThat(recordingManager.updateAvailableInventoriesCallCount).isEqualTo(1)
        assertThat(fakeGlobalLock.lockNames).isEmpty()
    }

    @Test
    fun `saves a large on hand update in the background`() {
        val brandToken = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()
        val optionA = Token.generate<PRODUCT_OPTION>()
        val optionB = Token.generate<PRODUCT_OPTION>()
        val recordingManager = RecordingProductInventoryManager()
        val action = createAction(
            brandToken = brandToken,
            globalLock = FakeGlobalLock(),
            productInventoryManager = recordingManager,
            rowThreshold = 2,
            optionRefs = listOf(optionRef(optionA, productToken, brandToken), optionRef(optionB, productToken, brandToken)),
        )
        every {
            productOwnershipChecker.areProductOptionsOwnedByBrand(brandToken, setOf(optionA, optionB))
        } returns true

        val response = action.updateOptionInventories(onHandRequest(mapOf(optionA to 5L, optionB to 7L)))

        assertThat(response.savingInBackground).isTrue()
        assertThat(recordingManager.updateOnHandInventoriesCallCount).isEqualTo(0)
        with(publishedJobs.single()) {
            assertThat(this.brandToken).isEqualTo(brandToken)
            assertThat(onHandUpdates).containsExactlyInAnyOrder(
                OptionOnHandUpdate(optionToken = optionA, onHandQuantity = InventoryQuantity.fromNullableLong(5L)),
                OptionOnHandUpdate(optionToken = optionB, onHandQuantity = InventoryQuantity.fromNullableLong(7L)),
            )
        }
    }

    @Test
    fun `saves an on hand update inline when the row count is under the threshold`() {
        val brandToken = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()
        val optionA = Token.generate<PRODUCT_OPTION>()
        val optionB = Token.generate<PRODUCT_OPTION>()
        val recordingManager = RecordingProductInventoryManager()
        val action = createAction(
            brandToken = brandToken,
            globalLock = FakeGlobalLock(),
            productInventoryManager = recordingManager,
            rowThreshold = 3,
            optionRefs = listOf(optionRef(optionA, productToken, brandToken), optionRef(optionB, productToken, brandToken)),
        )
        every {
            productOwnershipChecker.areProductOptionsOwnedByBrand(brandToken, setOf(optionA, optionB))
        } returns true

        val response = action.updateOptionInventories(onHandRequest(mapOf(optionA to 5L, optionB to 7L)))

        assertThat(response.savingInBackground).isNull()
        assertThat(recordingManager.updateOnHandInventoriesCallCount).isEqualTo(1)
        assertThat(publishedJobs).isEmpty()
    }

    @Test
    fun `returns conflict and publishes nothing when the lock is held for a background update`() {
        val brandToken = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()
        val optionA = Token.generate<PRODUCT_OPTION>()
        val recordingManager = RecordingProductInventoryManager()
        val action = createAction(
            brandToken = brandToken,
            globalLock = FakeGlobalLock(lockedLockNames = setOf(bulkUpdateLockName(brandToken))),
            productInventoryManager = recordingManager,
            rowThreshold = 1,
            optionRefs = listOf(optionRef(optionA, productToken, brandToken)),
        )
        every {
            productOwnershipChecker.areProductOptionsOwnedByBrand(brandToken, setOf(optionA))
        } returns true

        assertThatThrownBy {
            action.updateOptionInventories(onHandRequest(mapOf(optionA to 5L)))
        }.isConflict("An inventory update is already in progress for this brand")

        assertThat(publishedJobs).isEmpty()
        assertThat(recordingManager.updateOnHandInventoriesCallCount).isEqualTo(0)
    }

    private fun createAction(
        brandToken: Token<BRAND>,
        globalLock: GlobalLock,
        productInventoryManager: ProductInventoryManager,
        rowThreshold: Int = 1000,
        optionRefs: List<InventoryProductOptionRef> = listOf(),
    ): UpdateOptionInventoriesAction {
        val sessionBrandToken = brandToken
        every { sessionDataProvider.getOrThrow() } returns mockk<CoreSessionData> {
            every { this@mockk.brandToken } returns sessionBrandToken
            every { editingAsBrandToken } returns null
        }
        every { settings.get(BULK_ON_HAND_INVENTORY_UPDATE_BACKGROUND_ROW_THRESHOLD) } returns rowThreshold
        every { transactor.callPrimaryReadOnly<Any?>(any(), any()) } answers {
            secondArg<(ReadSession) -> Any?>().invoke(mockk<ReadSession>())
        }
        return UpdateOptionInventoriesAction(
            sessionDataProvider = sessionDataProvider,
            productOwnershipChecker = productOwnershipChecker,
            productInventoryManager = productInventoryManager,
            productCreationSourceTracker = productCreationSourceTracker,
            globalLock = globalLock,
            settings = settings,
            transactor = transactor,
            productOptionReferenceFetcher = FakeInventoryProductOptionReferenceFetcher(optionRefs),
            jobPublisher = jobPublisher,
        )
    }

    private fun optionRef(
        optionToken: Token<PRODUCT_OPTION>,
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
    ): InventoryProductOptionRef {
        return InventoryProductOptionRef(
            token = optionToken,
            productToken = productToken,
            brandToken = brandToken,
            states = mockk<InventoryProductOptionStates>(relaxed = true),
        )
    }

    private fun onHandRequest(unitsByOption: Map<Token<PRODUCT_OPTION>, Long>): UpdateOptionInventoriesRequest {
        return UpdateOptionInventoriesRequest(
            onHandUpdatesByToken = unitsByOption.entries.associate { (optionToken, quantity) ->
                optionToken.id to UpdateOptionInventoriesRequest.OptionUpdate(newQuantity = quantity)
            },
        )
    }

    private fun onHandUpdateRequest(
        optionToken: Token<PRODUCT_OPTION>,
        quantity: Long = 1,
    ): UpdateOptionInventoriesRequest {
        return UpdateOptionInventoriesRequest(
            onHandUpdatesByToken = mapOf(
                optionToken.id to UpdateOptionInventoriesRequest.OptionUpdate(newQuantity = quantity),
            ),
        )
    }

    private fun bulkUpdateLockName(brandToken: Token<BRAND>): String {
        return "catalogs-inventory-bulk-update:$brandToken"
    }

    private class RecordingProductInventoryManager : ProductInventoryManager {
        var updateOnHandInventoriesCallCount = 0
        var updateAvailableInventoriesCallCount = 0
        var lastOnHandUpdate: Map<Token<PRODUCT_OPTION>, InventoryQuantity>? = null

        override fun updateOnHandInventory(
            productToken: Token<PRODUCT>,
            quantities: Map<Token<PRODUCT_OPTION>, InventoryQuantity>,
            changeSource: ProductCreationSource?,
        ) {
            throw UnsupportedOperationException()
        }

        override fun updateOnHandInventories(
            onHandUnitsByOptionTokens: Map<Token<PRODUCT_OPTION>, InventoryQuantity>,
            changeSource: ProductCreationSource?,
        ) {
            updateOnHandInventoriesCallCount++
            lastOnHandUpdate = onHandUnitsByOptionTokens
        }

        override fun resetInStockInventoryToUntracked(brandToken: Token<BRAND>) {
            throw UnsupportedOperationException()
        }

        override fun updateAvailableInventory(
            productToken: Token<PRODUCT>,
            quantities: Map<Token<PRODUCT_OPTION>, InventoryQuantity>,
            changeSource: ProductCreationSource?,
        ) {
            throw UnsupportedOperationException()
        }

        override fun updateAvailableInventories(
            availableUnitsByOptionTokens: Map<Token<PRODUCT_OPTION>, InventoryQuantity>,
            changeSource: ProductCreationSource?,
        ) {
            updateAvailableInventoriesCallCount++
        }

        override fun updateAvailableInventoryAndStates(
            session: WriteSession,
            inventoryUpdates: List<InventoryAndStateUpdate>,
            changeSource: ProductCreationSource?,
        ) {
            throw UnsupportedOperationException()
        }
    }

    private class FakeInventoryProductOptionReferenceFetcher(
        private val optionRefs: List<InventoryProductOptionRef>,
    ) : InventoryProductOptionReferenceFetcher {
        override fun findByToken(session: ReadSession, token: Token<PRODUCT_OPTION>): InventoryProductOptionRef {
            throw UnsupportedOperationException()
        }

        override fun findByTokens(
            session: ReadSession,
            tokens: Collection<Token<PRODUCT_OPTION>>,
        ): List<InventoryProductOptionRef> {
            throw UnsupportedOperationException()
        }

        override fun findByTokensAndAssociate(
            session: ReadSession,
            tokens: Collection<Token<PRODUCT_OPTION>>,
        ): Map<Token<PRODUCT_OPTION>, InventoryProductOptionRef> {
            return optionRefs.filter { it.token in tokens }.associateBy { it.token }
        }
    }

    private class FakeGlobalLock(
        private val lockedLockNames: Set<String> = setOf(),
    ) : GlobalLock by NoopGlobalLock() {
        val lockNames = mutableListOf<String>()

        override fun <T> tryRunWithLock(
            lockName: String,
            lockDurationMillis: Long,
            giveUpTimeMillis: Long?,
            lockValue: String,
            workload: LockMigrationWorkload,
            runnable: () -> T,
        ): GlobalLock.RunResult<T> {
            lockNames.add(lockName)
            if (lockedLockNames.contains(lockName)) {
                return GlobalLock.RunResult.CouldNotLock(lockAttemptsMade = 1)
            }
            val result = runnable()
            return GlobalLock.RunResult.Executed(result, lockAttemptsMade = 1)
        }
    }
}
