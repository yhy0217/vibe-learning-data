package com.faire.catalogs.product_change_history

import com.faire.api.isIllegalArgumentException
import com.faire.api.isIllegalStateException
import com.faire.catalogs.product_change_history.service.ActionScopedProductChangeSourceContext
import com.faire.catalogs.product_change_history.service.ProductCreationSourceHolder
import com.faire.core.inject.ActionScoper
import com.faire.core.inject.typeLiteral
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.product.ProductCreationSource
import com.faire.proto.data.Product
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import misk.scope.ActionScopedProviderModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.Rule
import org.junit.Test
import java.util.Optional
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@TagProductArea(ProductArea.PRODUCT_CHANGE_HISTORY)
internal class ActionScopedProductChangeSourceContextComponentTest {

    @get:Rule
    val rule: FaireTestRule = FaireTestRule.Builder()
        .extraModules(
            object : KAbstractModule() {
                override fun configure() {
                    install(object : ActionScopedProviderModule() {
                        override fun configureProviders() {
                            bindProvider(typeLiteral<Optional<ProductCreationSourceHolder>>()) {
                                Optional.of(ProductCreationSourceHolder())
                            }
                        }
                    })
                }
            },
        )
        .build()

    @Inject
    private lateinit var context: ActionScopedProductChangeSourceContext

    @Inject
    private lateinit var actionScoper: ActionScoper

    @Test
    fun `get returns null when no value is set`() {
        actionScoper.with(mapOf()) {
            assertThat(context.get()).isNull()
        }
    }

    @Test
    fun `set and get return the same value`() {
        actionScoper.with(mapOf()) {
            val changeSource = createChangeSource(Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT)

            context.set(changeSource)

            assertThat(context.get()).isEqualTo(changeSource)
        }
    }

    @Test
    fun `set overwrites previous value`() {
        actionScoper.with(mapOf()) {
            val firstSource = createChangeSource(Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT)
            val secondSource = createChangeSource(Product.CreatedWith.BRAND_PORTAL_MULTIPLE_PRODUCTS)

            context.set(firstSource)
            context.set(secondSource)

            assertThat(context.get()).isEqualTo(secondSource)
        }
    }

    @Test
    fun `set accepts null value`() {
        actionScoper.with(mapOf()) {
            val changeSource = createChangeSource(Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT)

            context.set(changeSource)
            assertThat(context.get()).isEqualTo(changeSource)

            context.set(null)
            assertThat(context.get()).isNull()
        }
    }

    @Test
    fun `clear removes the value`() {
        actionScoper.with(mapOf()) {
            val changeSource = createChangeSource(Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT)

            context.set(changeSource)
            context.clear()

            assertThat(context.get()).isNull()
        }
    }

    @Test
    fun `withChangeSource sets value temporarily and restores null`() {
        actionScoper.with(mapOf()) {
            val changeSource = createChangeSource(Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT)

            assertThat(context.get()).isNull()

            val result = context.withChangeSource(changeSource) {
                assertThat(context.get()).isEqualTo(changeSource)
                "test-result"
            }

            assertThat(result).isEqualTo("test-result")
            assertThat(context.get()).isNull()
        }
    }

    @Test
    fun `withChangeSource with null sets value to null temporarily and restores previous`() {
        actionScoper.with(mapOf()) {
            val previousSource = createChangeSource(Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT)
            context.set(previousSource)

            context.withChangeSource(null) {
                assertThat(context.get()).isNull()
            }

            assertThat(context.get()).isEqualTo(previousSource)
        }
    }

    @Test
    fun `withChangeSource with null when context is empty executes block without setting value`() {
        actionScoper.with(mapOf()) {
            assertThat(context.get()).isNull()

            context.withChangeSource(null) {
                assertThat(context.get()).isNull()
            }

            assertThat(context.get()).isNull()
        }
    }

    @Test
    fun `withChangeSource sets value temporarily and restores previous value`() {
        actionScoper.with(mapOf()) {
            val previousSource = createChangeSource(Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT)
            val temporarySource = createChangeSource(Product.CreatedWith.BRAND_PORTAL_MULTIPLE_PRODUCTS)

            context.set(previousSource)

            context.withChangeSource(temporarySource) {
                assertThat(context.get()).isEqualTo(temporarySource)
            }

            assertThat(context.get()).isEqualTo(previousSource)
        }
    }

    @Test
    fun `withChangeSource restores previous value even when block throws exception`() {
        actionScoper.with(mapOf()) {
            val previousSource = createChangeSource(Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT)
            val temporarySource = createChangeSource(Product.CreatedWith.BRAND_PORTAL_MULTIPLE_PRODUCTS)

            context.set(previousSource)

            assertThatThrownBy {
                context.withChangeSource(temporarySource) {
                    assertThat(context.get()).isEqualTo(temporarySource)
                    error("Test exception")
                }
            }.isIllegalStateException("Test exception")

            assertThat(context.get()).isEqualTo(previousSource)
        }
    }

    @Test
    fun `withChangeSource clears value when previous was null and block throws exception`() {
        actionScoper.with(mapOf()) {
            val temporarySource = createChangeSource(Product.CreatedWith.BRAND_PORTAL_MULTIPLE_PRODUCTS)

            assertThat(context.get()).isNull()

            assertThatThrownBy {
                context.withChangeSource(temporarySource) {
                    assertThat(context.get()).isEqualTo(temporarySource)
                    error("Test exception")
                }
            }.isIllegalStateException("Test exception")

            assertThat(context.get()).isNull()
        }
    }

    @Test
    fun `withChangeSource supports nested calls`() {
        actionScoper.with(mapOf()) {
            val outerSource = createChangeSource(Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT)
            val innerSource = createChangeSource(Product.CreatedWith.BRAND_PORTAL_MULTIPLE_PRODUCTS)

            context.withChangeSource(outerSource) {
                assertThat(context.get()).isEqualTo(outerSource)

                context.withChangeSource(innerSource) {
                    assertThat(context.get()).isEqualTo(innerSource)
                }

                assertThat(context.get()).isEqualTo(outerSource)
            }

            assertThat(context.get()).isNull()
        }
    }

    @Test
    fun `withChangeSource returns block result`() {
        actionScoper.with(mapOf()) {
            val changeSource = createChangeSource(Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT)

            val result = context.withChangeSource(changeSource) {
                42
            }

            assertThat(result).isEqualTo(42)
        }
    }

    @Test
    fun `withChangeSource propagates exceptions from block`() {
        actionScoper.with(mapOf()) {
            val changeSource = createChangeSource(Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT)

            assertThatThrownBy {
                context.withChangeSource(changeSource) {
                    throw IllegalArgumentException("Test error")
                }
            }.isIllegalArgumentException("Test error")
        }
    }

    @Test
    fun `multiple action scopes can use withChangeSource concurrently`() {
        val threadCount = 3
        val executor = Executors.newFixedThreadPool(threadCount)
        val latch = CountDownLatch(threadCount)
        val results = mutableListOf<Pair<Int, ProductCreationSource?>>()

        repeat(threadCount) { index ->
            executor.submit {
                actionScoper.with(mapOf()) {
                    val changeSource = createChangeSource(Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT)
                    context.withChangeSource(changeSource) {
                        val retrieved = context.get()
                        synchronized(results) {
                            results.add(index to retrieved)
                        }
                    }
                }
                latch.countDown()
            }
        }

        latch.await(5, TimeUnit.SECONDS)
        executor.shutdown()

        assertThat(results).hasSize(threadCount)
        for ((_, retrieved) in results) {
            assertThat(retrieved).isNotNull()
            assertThat(retrieved?.createdWith).isEqualTo(Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT)
        }
    }

    @Test
    fun `get returns null when outside action scope`() {
        assertThat(context.get()).isNull()
    }

    @Test
    fun `set logs warning when outside action scope`() {
        val changeSource = createChangeSource(Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT)

        context.set(changeSource)

        assertThat(context.get()).isNull()
    }

    @Test
    fun `clear is safe when outside action scope`() {
        context.clear()
    }

    private fun createChangeSource(createdWith: Product.CreatedWith): ProductCreationSource {
        return ProductCreationSource(
            createdBy = Product.CreatedBy.BRAND,
            createdByUserToken = null,
            createdWith = createdWith,
        )
    }
}
