package com.faire.product.translation

import app.cash.backfila.embedded.Backfila
import app.cash.backfila.embedded.createDryRun
import app.cash.backfila.embedded.createWetRun
import com.faire.backfila.client.BackfillModule
import com.faire.backfila.client.FakeFaireBackfilaModule
import com.faire.brand.BrandDbSeeder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocalizableStringIdentifier
import com.faire.persistence.Transactor
import com.faire.product.ProductComponentTestFixture
import com.faire.proto.data.Product.LifecycleState
import com.faire.test.BackendComponentTestRule
import com.faire.test.BackendDbInfraTestModule
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.TRANSLATIONS)
internal class BackendProductLocalizationKeyIndexBackfillTest {
    @get:Rule
    val rule: FaireTestRule = BackendComponentTestRule.Builder()
        .addModules(
            BackendDbInfraTestModule,
            FakeFaireBackfilaModule,
            BackfillModule.create<BackendProductLocalizationKeyIndexBackfill>(),
        )
        .withClassUnderTest(BackendProductLocalizationKeyIndexBackfill::class)
        .build()

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var brandDbSeeder: BrandDbSeeder

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var store: BackendProductLocalizationKeyIndexStore

    @Test
    fun `stores the index of a published product`() {
        val nameStringId = LocalizableStringIdentifier.generate()
        val productToken = createProduct(LifecycleState.PUBLISHED, nameStringId)

        backfila.createWetRun<BackendProductLocalizationKeyIndexBackfill>().execute()

        val index = store.getAll(listOf(productToken)).getValue(productToken)
        assertThat(index.productName!!.stringId).isEqualTo(nameStringId.value)
    }

    @Test
    fun `skips products that are not published`() {
        val productTokens = listOf(LifecycleState.DRAFT, LifecycleState.UNPUBLISHED, LifecycleState.SOFT_DELETED)
            .map { createProduct(it, LocalizableStringIdentifier.generate()) }

        backfila.createWetRun<BackendProductLocalizationKeyIndexBackfill>().execute()

        assertThat(store.getAll(productTokens)).isEmpty()
    }

    @Test
    fun `a dry run stores nothing`() {
        val productToken = createProduct(LifecycleState.PUBLISHED, LocalizableStringIdentifier.generate())

        backfila.createDryRun<BackendProductLocalizationKeyIndexBackfill>().execute()

        assertThat(store.getAll(listOf(productToken))).isEmpty()
    }

    private fun createProduct(
        lifecycleState: LifecycleState,
        nameStringId: LocalizableStringIdentifier,
    ): Token<PRODUCT> {
        val brandToken = brandDbSeeder.seed()
        return transactor.callPrimary { session ->
            ProductComponentTestFixture.create(
                session = session,
                brandToken = brandToken,
                lifecycleState = lifecycleState,
                nameLocalizableStringId = nameStringId,
            )
        }.token
    }
}
