package com.faire.catalogs.products.inventory

import com.faire.common.Token
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.env.ConfigVars
import com.faire.core.env.FakeConfigVars
import com.faire.core.gson.GsonModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.InventoryQuantityAdaptersModule
import com.google.gson.Gson
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/**
 * Validates that [ResetProductInventoryJob] can be properly serialized and deserialized with Gson.
 *
 * This is a regression test for when [InventoryQuantityAdaptersModule] was missing from
 * [InventoryServiceClientDetailsModule], causing Gson deserialization failures when the job
 * was processed by catalogs after being published from shipping (FBF inventory sync).
 */
@MiskTest(startService = false)
@TagProductArea(ProductArea.INVENTORY)
internal class ResetProductInventoryJobGsonSerializationTest {
    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            bind<ConfigVars>().toInstance(FakeConfigVars())
            install(object : GsonModule() {
                override fun configureGson() {
                    // This module is what InventoryServiceClientDetailsModule installs to provide
                    // the Gson TypeAdapter for InventoryQuantity
                    install(InventoryQuantityAdaptersModule)
                }
            })
        }
    }

    @Inject
    private lateinit var gson: Gson

    @Test
    fun `ResetProductInventoryJob serializes and deserializes correctly`() {
        val productToken = Token.generate<PRODUCT>()
        val productOptionToken = Token.generate<PRODUCT_OPTION>()

        val originalJob = ResetProductInventoryJob(
            productToken = productToken,
            quantities = listOf(
                InventoryServiceClient.OptionQuantity(
                    productOptionToken = productOptionToken,
                    onHandQuantity = InventoryQuantity.Quantity(100),
                    committedQuantity = InventoryQuantity.Quantity(25),
                ),
            ),
            idempotenceToken = "test-idempotence-token",
        )

        val json = gson.toJson(originalJob)
        val deserializedJob = gson.fromJson(json, ResetProductInventoryJob::class.java)

        assertThat(deserializedJob.productToken).isEqualTo(originalJob.productToken)
        assertThat(deserializedJob.idempotenceToken).isEqualTo(originalJob.idempotenceToken)
        assertThat(deserializedJob.quantities).hasSize(1)

        with(deserializedJob.quantities[0]) {
            assertThat(productOptionToken).isEqualTo(originalJob.quantities[0].productOptionToken)
            assertThat(onHandQuantity).isEqualTo(InventoryQuantity.Quantity(100))
            assertThat(committedQuantity).isEqualTo(InventoryQuantity.Quantity(25))
        }
    }

    @Test
    fun `ResetProductInventoryJob with Untracked quantity serializes and deserializes correctly`() {
        val productToken = Token.generate<PRODUCT>()
        val productOptionToken = Token.generate<PRODUCT_OPTION>()

        val originalJob = ResetProductInventoryJob(
            productToken = productToken,
            quantities = listOf(
                InventoryServiceClient.OptionQuantity(
                    productOptionToken = productOptionToken,
                    onHandQuantity = InventoryQuantity.Untracked,
                    committedQuantity = null,
                ),
            ),
            idempotenceToken = "test-idempotence-token",
        )

        val json = gson.toJson(originalJob)
        val deserializedJob = gson.fromJson(json, ResetProductInventoryJob::class.java)

        assertThat(deserializedJob.productToken).isEqualTo(originalJob.productToken)
        assertThat(deserializedJob.idempotenceToken).isEqualTo(originalJob.idempotenceToken)
        assertThat(deserializedJob.quantities).hasSize(1)

        with(deserializedJob.quantities[0]) {
            assertThat(productOptionToken).isEqualTo(originalJob.quantities[0].productOptionToken)
            assertThat(onHandQuantity).isEqualTo(InventoryQuantity.Untracked)
            assertThat(committedQuantity).isNull()
        }
    }

    @Test
    fun `ResetProductInventoryJob round-trips its inventory location token`() {
        val inventoryLocationToken = Token.generate<INVENTORY_LOCATION>()
        val originalJob = ResetProductInventoryJob(
            productToken = Token.generate<PRODUCT>(),
            quantities = listOf(
                InventoryServiceClient.OptionQuantity(
                    productOptionToken = Token.generate<PRODUCT_OPTION>(),
                    onHandQuantity = InventoryQuantity.Quantity(5),
                    committedQuantity = null,
                ),
            ),
            idempotenceToken = "test-idempotence-token",
            inventoryLocationToken = inventoryLocationToken,
        )

        val deserializedJob = gson.fromJson(gson.toJson(originalJob), ResetProductInventoryJob::class.java)

        assertThat(deserializedJob.inventoryLocationToken).isEqualTo(inventoryLocationToken)
    }

    @Test
    fun `ResetProductInventoryJob without an inventory location token deserializes it as null`() {
        val originalJob = ResetProductInventoryJob(
            productToken = Token.generate<PRODUCT>(),
            quantities = listOf(
                InventoryServiceClient.OptionQuantity(
                    productOptionToken = Token.generate<PRODUCT_OPTION>(),
                    onHandQuantity = InventoryQuantity.Quantity(5),
                    committedQuantity = null,
                ),
            ),
            idempotenceToken = "test-idempotence-token",
        )

        val deserializedJob = gson.fromJson(gson.toJson(originalJob), ResetProductInventoryJob::class.java)

        assertThat(deserializedJob.inventoryLocationToken).isNull()
    }
}
