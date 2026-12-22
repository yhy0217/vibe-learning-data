package com.faire.shipping.fulfillment.persistence.queries

import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_PRODUCT_VENDOR_MATCHES
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.FaireCockroachDbPersistenceTestRule
import com.faire.persistence.TestCrdbDefaultCustomModuleAddOn
import com.faire.persistence.Transactor
import com.faire.shipments.ShippingAppName.SHIPPING_CRDB_MIGRATION_PATH
import com.faire.shipments.ShippingCrdbSchemaSuppressionsModule
import com.faire.shipping.fulfillment.persistence.FulfillmentProductVendorMatchDbSeeder
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentProductVendorMatches
import com.faire.shipping.fulfillment.persistence.entities.FulfillmentEntitiesModule
import com.faire.shipping.fulfillment.persistence.entities.PrepackRecipe
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentProductVendorMatchesQueriesTest {
    @get:Rule
    val rule = FaireCockroachDbPersistenceTestRule.Builder()
        .withMigrationResourcePath(SHIPPING_CRDB_MIGRATION_PATH)
        .extraModules(
            TestCrdbDefaultCustomModuleAddOn,
            FulfillmentEntitiesModule,
            ShippingCrdbSchemaSuppressionsModule,
        )
        .build()

    @Inject
    private lateinit var dbFulfillmentProductVendorMatchesFactory: DbFulfillmentProductVendorMatches.Factory

    @Inject
    private lateinit var vendorMatchSeeder: FulfillmentProductVendorMatchDbSeeder

    @Inject
    @CrdbDefaultCustom
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun `returns persisted matches only for requested product options and vendor`() {
        val mappedOption = Token.generate<PRODUCT_OPTION>()
        val unmappedOption = Token.generate<PRODUCT_OPTION>()
        val unrelatedOption = Token.generate<PRODUCT_OPTION>()
        val vendorMatch = vendorMatchSeeder.seed(
            vendorInventoryId = mappedOption.id,
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            productOptionToken = mappedOption,
        )
        vendorMatchSeeder.seed(vendorInventoryId = unrelatedOption.id, productOptionToken = unrelatedOption)

        transactor.callPrimaryReadOnly { session ->
            assertThat(
                FulfillmentProductVendorMatchesQueries.findTokensByProductOptionTokensAndVendor(
                    session = session,
                    productOptionTokens = listOf(mappedOption, unmappedOption),
                    fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                ),
            ).containsExactlyEntriesOf(mapOf(mappedOption to vendorMatch))
            assertThat(
                FulfillmentProductVendorMatchesQueries.findTokensByProductOptionTokensAndVendor(
                    session = session,
                    productOptionTokens = listOf(mappedOption),
                    fulfillmentVendor = FulfillmentVendor.FULFILLMENT_VENDOR_UNKNOWN,
                ),
            ).isEmpty()
        }
    }

    @Test
    fun `base product queries exclude prepack rows and do not throw NonUniqueResultException`() {
        val productToken = Token.generate<PRODUCT>()
        val prepackOnlyProductToken = Token.generate<PRODUCT>()
        val optionToken1 = Token.generate<PRODUCT_OPTION>()
        val optionToken2 = Token.generate<PRODUCT_OPTION>()
        val preGeneratedToken = Token.generate<FULFILLMENT_PRODUCT_VENDOR_MATCHES>()
        val recipe1 = PrepackRecipe(mapOf(optionToken1 to 2L, optionToken2 to 4L))
        val recipe2 = PrepackRecipe(mapOf(optionToken1 to 1L, optionToken2 to 1L))
        val now = clock.currentDateTime()

        lateinit var baseMatch: DbFulfillmentProductVendorMatches
        lateinit var optionMatch: DbFulfillmentProductVendorMatches
        lateinit var prepackMatch1: DbFulfillmentProductVendorMatches
        lateinit var prepackMatch2: DbFulfillmentProductVendorMatches
        lateinit var deletedPrepackMatch: DbFulfillmentProductVendorMatches
        lateinit var prepackOnlyMatch: DbFulfillmentProductVendorMatches

        transactor.callPrimary { session ->
            baseMatch = dbFulfillmentProductVendorMatchesFactory.create(
                session = session,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                productToken = productToken,
                productOptionToken = null,
                vendorProductId = "base-prod-1",
                vendorInventoryId = "base-inv-1",
                syncedAt = now,
            )
            optionMatch = dbFulfillmentProductVendorMatchesFactory.create(
                session = session,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                productToken = productToken,
                productOptionToken = optionToken1,
                vendorProductId = "opt-prod-1",
                vendorInventoryId = "opt-inv-1",
                syncedAt = now,
            )
            prepackMatch1 = dbFulfillmentProductVendorMatchesFactory.create(
                session = session,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                productToken = productToken,
                productOptionToken = null,
                vendorProductId = "pack-prod-1",
                vendorInventoryId = "pack-inv-1",
                syncedAt = now,
                token = preGeneratedToken,
                prepackRecipe = recipe1,
            )
            prepackMatch2 = dbFulfillmentProductVendorMatchesFactory.create(
                session = session,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                productToken = productToken,
                productOptionToken = null,
                vendorProductId = "pack-prod-2",
                vendorInventoryId = "pack-inv-2",
                syncedAt = now,
                prepackRecipe = recipe2,
            )
            deletedPrepackMatch = dbFulfillmentProductVendorMatchesFactory.create(
                session = session,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                productToken = productToken,
                productOptionToken = null,
                vendorProductId = "pack-prod-deleted",
                vendorInventoryId = "pack-inv-deleted",
                syncedAt = now,
                prepackRecipe = recipe2,
            )
            dbFulfillmentProductVendorMatchesFactory.delete(session, deletedPrepackMatch)
            prepackOnlyMatch = dbFulfillmentProductVendorMatchesFactory.create(
                session = session,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                productToken = prepackOnlyProductToken,
                productOptionToken = null,
                vendorProductId = "pack-prod-3",
                vendorInventoryId = "pack-inv-3",
                syncedAt = now,
                prepackRecipe = recipe1,
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val singleBase = FulfillmentProductVendorMatchesQueries.singleOrNullByProductAndOption(
                session = session,
                productToken = productToken,
                productOptionToken = null,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            )
            assertThat(singleBase!!.token).isEqualTo(baseMatch.token)

            val singleOption = FulfillmentProductVendorMatchesQueries.singleOrNullByProductAndOption(
                session = session,
                productToken = productToken,
                productOptionToken = optionToken1,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            )
            assertThat(singleOption!!.token).isEqualTo(optionMatch.token)

            val vendorProductId = FulfillmentProductVendorMatchesQueries.findVendorProductIdByTokenAndVendor(
                session = session,
                productToken = productToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            )
            assertThat(vendorProductId).isEqualTo("base-prod-1")

            assertThat(
                FulfillmentProductVendorMatchesQueries.existsByProductToken(session, productToken),
            ).isTrue()
            assertThat(
                FulfillmentProductVendorMatchesQueries.existsByProductToken(session, prepackOnlyProductToken),
            ).isFalse()

            assertThat(
                FulfillmentProductVendorMatchesQueries.existsByProductTokens(
                    session = session,
                    fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                    productTokens = listOf(productToken, prepackOnlyProductToken),
                ),
            ).containsExactly(productToken)

            val defaultListed = FulfillmentProductVendorMatchesQueries.listByProductTokens(
                session = session,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                productTokens = listOf(productToken, prepackOnlyProductToken),
            )
            assertThat(defaultListed.map { it.token }).containsExactlyInAnyOrder(baseMatch.token, optionMatch.token)

            val listedWithPrepacks = FulfillmentProductVendorMatchesQueries.listByProductTokens(
                session = session,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                productTokens = listOf(productToken, prepackOnlyProductToken),
                includePrepacks = true,
            )
            assertThat(listedWithPrepacks.map { it.token }).containsExactlyInAnyOrder(
                baseMatch.token,
                optionMatch.token,
                prepackMatch1.token,
                prepackMatch2.token,
                prepackOnlyMatch.token,
            )

            val prepackMatchesByProduct = FulfillmentProductVendorMatchesQueries.findPrepackMatchesByProductTokens(
                session = session,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                productTokens = listOf(productToken),
            )
            assertThat(prepackMatchesByProduct.map { it.token })
                .containsExactlyInAnyOrder(prepackMatch1.token, prepackMatch2.token)
            val loadedPrepack1 = prepackMatchesByProduct.single { it.token == preGeneratedToken }
            assertThat(loadedPrepack1.prepackRecipe).isEqualTo(recipe1)

            val allPrepackMatchesByProduct = FulfillmentProductVendorMatchesQueries.findPrepackMatchesByProductTokens(
                session = session,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                productTokens = listOf(productToken),
                includeDeleted = true,
            )
            assertThat(allPrepackMatchesByProduct.map { it.token })
                .containsExactlyInAnyOrder(prepackMatch1.token, prepackMatch2.token, deletedPrepackMatch.token)

            assertThat(
                FulfillmentProductVendorMatchesQueries.findPrepackMatchesByProductTokens(
                    session = session,
                    fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                    productTokens = listOf(),
                ),
            ).isEmpty()
        }
    }

    @Test
    fun `prepack vendor match can be soft-deleted and restored`() {
        val productToken = Token.generate<PRODUCT>()
        val optionToken = Token.generate<PRODUCT_OPTION>()
        val recipe = PrepackRecipe(mapOf(optionToken to 2L))
        val createdAt = clock.currentDateTime()

        val matchToken = transactor.callPrimary { session ->
            dbFulfillmentProductVendorMatchesFactory.create(
                session = session,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                productToken = productToken,
                productOptionToken = null,
                vendorProductId = "pack-prod-restore",
                vendorInventoryId = "pack-inv-restore",
                syncedAt = createdAt,
                prepackRecipe = recipe,
            ).token
        }

        transactor.callPrimary { session ->
            val dbMatch = FulfillmentProductVendorMatchesQueries.findByToken(session, matchToken)
            dbMatch.softDeletePrepack()
            session.update(dbMatch)
        }

        transactor.callPrimaryReadOnly { session ->
            val dbDeletedMatch = FulfillmentProductVendorMatchesQueries.findByToken(session, matchToken)
            with(dbDeletedMatch) {
                assertThat(isDeleted).isTrue()
                assertThat(prepackRecipe).isEqualTo(recipe)
            }
        }

        val restoredAt = createdAt.plusMinutes(5)
        transactor.callPrimary { session ->
            val dbMatch = FulfillmentProductVendorMatchesQueries.findByToken(session, matchToken)
            dbMatch.restorePrepack(restoredAt)
            session.update(dbMatch)
        }

        transactor.callPrimaryReadOnly { session ->
            val dbRestoredMatch = FulfillmentProductVendorMatchesQueries.findByToken(session, matchToken)
            with(dbRestoredMatch) {
                assertThat(isDeleted).isFalse()
                assertThat(lastSyncedAt).isEqualTo(restoredAt)
                assertThat(prepackRecipe).isEqualTo(recipe)
            }
        }
    }
}
