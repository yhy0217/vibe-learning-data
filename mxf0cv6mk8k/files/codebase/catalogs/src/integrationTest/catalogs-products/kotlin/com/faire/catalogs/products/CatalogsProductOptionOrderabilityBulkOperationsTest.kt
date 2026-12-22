package com.faire.catalogs.products

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.toIso8601
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.events.TestEventRecorder
import com.faire.product.ProductBuilder
import com.faire.product.getOption
import com.faire.product.getOptions
import com.faire.product.setTimeForPreorderDates
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductOption.OrderabilityType.IMMEDIATE
import com.faire.proto.data.ProductOption.OrderabilityType.PREORDER
import com.faire.proto.data.ProductVariation
import com.faire.proto.product.SubmitProductBatchUpdateRequest
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.Days
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PREORDERS)
internal class CatalogsProductOptionOrderabilityBulkOperationsTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var eventRecorder: TestEventRecorder

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    private lateinit var brandUser: BrandUserTester
    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setup() {
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand)
    }

    @Test
    @RunJobs
    fun `batch product update converts ats product to mixed shipping`() {
        val expectedShipDateToUse = clock.currentDateTime().plusDays(30)
        val orderByDateToUse = clock.currentDateTime().plusDays(1)
        val expectedShipWindowDaysToUse = 5

        val atsProductToMakeMixed = productBuilderProvider.get().apply {
            for (size in listOf("S", "M", "L")) {
                addOrderabilityProductOption(
                    productVariants = listOf(ProductVariation("Size", size)),
                    orderabilityType = IMMEDIATE,
                )
            }
        }.build(brand)
        with(brandUser.getProduct(atsProductToMakeMixed.token!!)) {
            assertThat(hasMixedShipDates!!).isFalse()
            for (option in options) {
                validateImmediateOption(option)
            }
        }

        runBatchProductUpdate(
            SubmitProductBatchUpdateRequest.ProductUpdate(
                token = atsProductToMakeMixed.token,
                options = listOf(
                    preorderUpdateRequestFromOption(
                        atsProductToMakeMixed.getOption("S"),
                        expectedShipDateToUse,
                        orderByDateToUse,
                        expectedShipWindowDaysToUse,
                    ),
                ) + atsProductToMakeMixed.getOptions("M", "L").toUnchangedRequest(),
            ),
        )

        with(brandUser.getProduct(atsProductToMakeMixed.token!!)) {
            validatePreorderOption(
                option = getOption("S"),
                expectedShipDateToUse = expectedShipDateToUse,
                expectedShipWindowDaysToUse = expectedShipWindowDaysToUse,
                orderByDateToUse = orderByDateToUse,
            )
            getOptions("M", "L").forEach {
                validateImmediateOption(it)
            }

            assertThat(preorderable).isTrue()
            assertThat(expectedShipDate).isEqualTo(expectedShipDateToUse.setTimeForPreorderDates().millis)
            assertThat(expectedShipWindowDays!!).isEqualTo(expectedShipWindowDaysToUse.toLong())
        }
    }

    @Test
    @RunJobs
    fun `batch product update modifies option and product orderabilities for preorder`() {
        val expectedShipDateToUse = clock.currentDateTime().plusDays(30)
        val orderByDateToUse = clock.currentDateTime().plusDays(1)
        val expectedShipWindowDaysToUse = 5

        val preorderProductToMakeMixed = productBuilderProvider.get().apply {
            for (size in listOf("S", "M", "L")) {
                addOrderabilityProductOption(
                    productVariants = listOf(ProductVariation("Size", size)),
                    orderabilityType = PREORDER,
                    expectedShipDate = expectedShipDateToUse,
                    expectedShipWindowDays = expectedShipWindowDaysToUse,
                    stopSellingAt = orderByDateToUse,
                )
            }
        }.build(brand)
        with(brandUser.getProduct(preorderProductToMakeMixed.token!!)) {
            assertThat(hasMixedShipDates!!).isFalse()
            for (option in options) {
                validatePreorderOption(
                    option = option,
                    expectedShipDateToUse = expectedShipDateToUse,
                    expectedShipWindowDaysToUse = expectedShipWindowDaysToUse,
                    orderByDateToUse = orderByDateToUse,
                )
            }
        }

        runBatchProductUpdate(
            SubmitProductBatchUpdateRequest.ProductUpdate(
                token = preorderProductToMakeMixed.token,
                options = listOf(immediateUpdateRequestFromOption(preorderProductToMakeMixed.getOption("S"))) +
                    preorderProductToMakeMixed.getOptions("M", "L").toUnchangedRequest(),
            ),
        )

        with(brandUser.getProduct(preorderProductToMakeMixed.token!!)) {
            validateImmediateOption(getOption("S"))

            getOptions("M", "L").forEach { option ->
                validatePreorderOption(
                    option = option,
                    expectedShipDateToUse = expectedShipDateToUse,
                    expectedShipWindowDaysToUse = expectedShipWindowDaysToUse,
                    orderByDateToUse = orderByDateToUse,
                )
            }

            assertThat(preorderable).isTrue()
            assertThat(expectedShipDate).isEqualTo(expectedShipDateToUse.setTimeForPreorderDates().millis)
            assertThat(expectedShipWindowDays!!).isEqualTo(expectedShipWindowDaysToUse.toLong())
        }
    }

    @Test
    @RunJobs
    fun `batch product update correctly adjust product-level dates for varying ship windows between options`() {
        val earlierExpectedShipDateToUse = clock.currentDateTime().plusDays(30)
        val laterExpectedShipDateToUse = clock.currentDateTime().plusDays(35)
        val orderByDateToUse = clock.currentDateTime().plusDays(1)
        val expectedShipWindowDaysToUse = 5

        val product = productBuilderProvider.get().apply {
            for (size in listOf("S", "M", "L")) {
                addOrderabilityProductOption(
                    productVariants = listOf(ProductVariation("Size", size)),
                    orderabilityType = PREORDER,
                    expectedShipDate = earlierExpectedShipDateToUse,
                    expectedShipWindowDays = expectedShipWindowDaysToUse,
                    stopSellingAt = orderByDateToUse,
                )
            }
        }.build(brand)

        val option = product.getOption("S")

        val request = SubmitProductBatchUpdateRequest(
            products = listOf(
                SubmitProductBatchUpdateRequest.ProductUpdate(
                    token = product.token,
                    options = listOf(
                        SubmitProductBatchUpdateRequest.ProductOptionUpdate(
                            token = option.token,
                            expectedShipDate = laterExpectedShipDateToUse.millis,
                            patchExpectedShipDate = true,
                        ),
                    ),
                ),
            ),
        )

        brandUser.submitBatchProductUpdate(request)

        with(brandUser.getProduct(product.token!!)) {
            assertThat(preorderable).isTrue()
            assertThat(expectedShipDate!!).isEqualTo(earlierExpectedShipDateToUse.setTimeForPreorderDates().millis)

            val datesDifference = Days.daysBetween(
                earlierExpectedShipDateToUse,
                laterExpectedShipDateToUse,
            ).days
            assertThat(expectedShipWindowDays!!).isEqualTo(expectedShipWindowDaysToUse.toLong() + datesDifference)
        }
    }

    @Test
    @RunJobs
    fun `batch product update modifies option and product orderabilities for mixed to preorder`() {
        val expectedShipDateToUse = clock.currentDateTime().plusDays(30)
        val orderByDateToUse = clock.currentDateTime().plusDays(1)
        val expectedShipWindowDaysToUse = 5

        val mixedProductToMakeAllPreorder = productBuilderProvider.get()
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("Size", "S")),
                orderabilityType = PREORDER,
                expectedShipDate = expectedShipDateToUse,
                expectedShipWindowDays = expectedShipWindowDaysToUse,
                stopSellingAt = orderByDateToUse,
            )
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("Size", "M")),
                orderabilityType = PREORDER,
                expectedShipDate = expectedShipDateToUse,
                expectedShipWindowDays = expectedShipWindowDaysToUse,
                stopSellingAt = orderByDateToUse,
            )
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("Size", "L")),
                orderabilityType = IMMEDIATE,
            )
            .build(brand)
        with(eventRecorder.lastRecordedEvent()!!) {
            assertThat(brandToken).isEqualTo(brandUser.brandToken)
            assertThat(productToken).isEqualTo(mixedProductToMakeAllPreorder.token)
            assertThat(path)
                .isEqualTo("/create-mixed-shipping-product/${brandUser.brandToken}/${mixedProductToMakeAllPreorder.token}")
        }

        with(brandUser.getProduct(mixedProductToMakeAllPreorder.token!!)) {
            assertThat(hasMixedShipDates!!).isTrue()
            getOptions("S", "M").forEach {
                validatePreorderOption(it, expectedShipDateToUse, expectedShipWindowDaysToUse, orderByDateToUse)
            }
            validateImmediateOption(getOption("L"))
        }

        eventRecorder.clearAll()
        runBatchProductUpdate(
            SubmitProductBatchUpdateRequest.ProductUpdate(
                token = mixedProductToMakeAllPreorder.token,
                options = listOf(
                    preorderUpdateRequestFromOption(
                        mixedProductToMakeAllPreorder.getOption("L"),
                        expectedShipDateToUse,
                        orderByDateToUse,
                        expectedShipWindowDaysToUse,
                    ),
                ) + mixedProductToMakeAllPreorder.getOptions("S", "M").toUnchangedRequest(),
            ),
        )
        with(brandUser.getProduct(mixedProductToMakeAllPreorder.token!!)) {
            for (it in options) {
                validatePreorderOption(it, expectedShipDateToUse, expectedShipWindowDaysToUse, orderByDateToUse)
            }

            assertThat(preorderable).isTrue()
            assertThat(expectedShipDate).isEqualTo(expectedShipDateToUse.setTimeForPreorderDates().millis)
            assertThat(expectedShipWindowDays!!).isEqualTo(expectedShipWindowDaysToUse.toLong())
        }
        assertThat(eventRecorder.allRecordedEvents()).isEmpty()
    }

    @Test
    @RunJobs
    fun `batch product update modifies option and product orderabilities for mixed to immediate`() {
        val expectedShipDateToUse = clock.currentDateTime().plusDays(30)
        val orderByDateToUse = clock.currentDateTime().plusDays(1)
        val expectedShipWindowDaysToUse = 5

        val mixedProductToMakeAllImmediate = productBuilderProvider.get()
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("Size", "S")),
                orderabilityType = PREORDER,
                expectedShipDate = expectedShipDateToUse,
                expectedShipWindowDays = expectedShipWindowDaysToUse,
                stopSellingAt = orderByDateToUse,
            )
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("Size", "M")),
                orderabilityType = PREORDER,
                expectedShipDate = expectedShipDateToUse,
                expectedShipWindowDays = expectedShipWindowDaysToUse,
                stopSellingAt = orderByDateToUse,
            )
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("Size", "L")),
                orderabilityType = IMMEDIATE,
            )
            .build(brand)

        with(eventRecorder.lastRecordedEvent()!!) {
            assertThat(brandToken).isEqualTo(brandUser.brandToken)
            assertThat(productToken).isEqualTo(mixedProductToMakeAllImmediate.token!!)
            assertThat(path)
                .isEqualTo("/create-mixed-shipping-product/${brandUser.brandToken}/${mixedProductToMakeAllImmediate.token}")
        }

        with(brandUser.getProduct(mixedProductToMakeAllImmediate.token!!)) {
            assertThat(hasMixedShipDates!!).isTrue()
            getOptions("S", "M").forEach {
                validatePreorderOption(it, expectedShipDateToUse, expectedShipWindowDaysToUse, orderByDateToUse)
            }
            validateImmediateOption(getOption("L"))
        }

        eventRecorder.clearAll()
        runBatchProductUpdate(
            SubmitProductBatchUpdateRequest.ProductUpdate(
                token = mixedProductToMakeAllImmediate.token,
                options = mixedProductToMakeAllImmediate.getOptions("S", "M")
                    .map { immediateUpdateRequestFromOption(it) } +
                    listOf(mixedProductToMakeAllImmediate.getOption("L")).toUnchangedRequest(),
            ),
        )

        with(brandUser.getProduct(mixedProductToMakeAllImmediate.token!!)) {
            for (option in options) {
                validateImmediateOption(option)
            }

            assertThat(preorderable).isFalse()
            assertThat(expectedShipDate).isNull()
            assertThat(expectedShipWindowDays).isNull()
        }
        assertThat(eventRecorder.allRecordedEvents()).isEmpty()
    }

    @Test
    @RunJobs
    fun `batch product update correctly handles missing fields for option orderability`() {
        val expectedShipDateToUse = clock.currentDateTime().plusDays(30)
        val orderByDateToUse = clock.currentDateTime().plusDays(1)
        val expectedShipWindowDaysToUse = 0

        val product = productBuilderProvider.get()
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("Size", "S")),
                orderabilityType = PREORDER,
                expectedShipDate = expectedShipDateToUse,
                expectedShipWindowDays = expectedShipWindowDaysToUse,
                stopSellingAt = orderByDateToUse,
            )
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("Size", "M")),
                orderabilityType = PREORDER,
                expectedShipDate = expectedShipDateToUse,
                expectedShipWindowDays = expectedShipWindowDaysToUse,
                stopSellingAt = orderByDateToUse,
            )
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("Size", "L")),
                orderabilityType = IMMEDIATE,
            )
            .build(brand)

        val requestExpectedShipDateMissing = SubmitProductBatchUpdateRequest(
            products = listOf(
                SubmitProductBatchUpdateRequest.ProductUpdate(
                    token = product.token,
                    options = listOf(
                        SubmitProductBatchUpdateRequest.ProductOptionUpdate(
                            token = product.getOption("L").token,
                            orderabilityType = PREORDER,
                            patchOrderabilityType = true,
                            expectedShipWindowDays = expectedShipWindowDaysToUse.toLong(),
                            patchExpectedShipWindowDays = true,
                            stopSellingAt = orderByDateToUse.millis,
                            patchStopSellingAt = true,
                        ),
                    ),
                ),
            ),
        )
        val responseExpectedShipDateMissing = brandUser.submitBatchProductUpdate(requestExpectedShipDateMissing)

        // TODO FD-147266: implement batch operations in catalogs
        if (false) {
            val resultsExpectedShipDateMissing = brandUser.getBatchResults(
                responseExpectedShipDateMissing.batchOperationToken!!,
            ).results

            with(resultsExpectedShipDateMissing.single()) {
                assertThat(completedAt).isEqualTo(clock.currentDateTime().toIso8601())
                assertThat(resultUrl).isNull()
                assertThat(errorMessage).isEqualTo("Product that is preorderable needs an expected ship date")
            }
        }

        with(brandUser.getProduct(product.token!!)) {
            val largeOption = getOption("L")
            assertThat(largeOption.orderabilityType)
                .isEqualTo(IMMEDIATE)
            assertThat(largeOption.expectedShipDate).isNull()
            assertThat(largeOption.expectedShipWindowDays).isNull()

            assertThat(preorderable).isTrue()
            assertThat(expectedShipDate).isEqualTo(expectedShipDateToUse.setTimeForPreorderDates().millis)
            assertThat(expectedShipWindowDays).isEqualTo(0)
        }

        val requestExpectedShipWindowDaysMissing = SubmitProductBatchUpdateRequest(
            products = listOf(
                SubmitProductBatchUpdateRequest.ProductUpdate(
                    token = product.token,
                    options = product.getOptions("S", "M").map {
                        SubmitProductBatchUpdateRequest.ProductOptionUpdate(token = it.token)
                    } + listOf(
                        SubmitProductBatchUpdateRequest.ProductOptionUpdate(
                            token = product.getOption("L").token,
                            orderabilityType = PREORDER,
                            patchOrderabilityType = true,
                            expectedShipDate = expectedShipDateToUse.millis,
                            patchExpectedShipDate = true,
                        ),
                    ),
                ),
            ),
        )

        brandUser.submitBatchProductUpdate(requestExpectedShipWindowDaysMissing)

        with(brandUser.getProduct(product.token!!)) {
            assertThat(options).allMatch { it.orderabilityType == PREORDER }
            assertThat(options)
                .allMatch { it.expectedShipDate == expectedShipDateToUse.setTimeForPreorderDates().millis }
            assertThat(options).allMatch { it.expectedShipWindowDays!! == 0L }

            assertThat(preorderable).isTrue()
            assertThat(expectedShipDate).isEqualTo(expectedShipDateToUse.setTimeForPreorderDates().millis)
            assertThat(expectedShipWindowDays).isEqualTo(0)
        }
    }

    private fun runBatchProductUpdate(update: SubmitProductBatchUpdateRequest.ProductUpdate) {
        val response = brandUser.submitBatchProductUpdate(
            SubmitProductBatchUpdateRequest(
                products = listOf(update),
            ),
        )

        // TODO FD-147266: implement batch operations in catalogs
        if (false) {
            val results = brandUser.getBatchResults(response.batchOperationToken!!).results
            assertThat(results.map { it.itemToken }).containsExactly(update.token!!)
            assertThat(results).allMatch {
                it.errorMessage == null && it.completedAt == clock.currentDateTime().toIso8601()
            }
        }
    }

    private fun validatePreorderOption(
        option: ProductOption,
        expectedShipDateToUse: DateTime,
        expectedShipWindowDaysToUse: Int,
        orderByDateToUse: DateTime,
    ) {
        assertThat(option.orderabilityType).isEqualTo(PREORDER)
        assertThat(option.stopSellingAt).isEqualTo(orderByDateToUse.setTimeForPreorderDates().millis)
        assertThat(option.expectedShipDate).isEqualTo(expectedShipDateToUse.setTimeForPreorderDates().millis)
        assertThat(option.expectedShipWindowDays).isEqualTo(expectedShipWindowDaysToUse.toLong())
    }

    private fun validateImmediateOption(option: ProductOption) {
        assertThat(option.orderabilityType).isEqualTo(IMMEDIATE)
        assertThat(option.stopSellingAt).isNull()
        assertThat(option.expectedShipDate).isNull()
        assertThat(option.expectedShipWindowDays).isNull()
    }

    private fun preorderUpdateRequestFromOption(
        option: ProductOption,
        expectedShipDateToUse: DateTime,
        orderByDateToUse: DateTime,
        expectedShipWindowDaysToUse: Int,
    ): SubmitProductBatchUpdateRequest.ProductOptionUpdate {
        return SubmitProductBatchUpdateRequest.ProductOptionUpdate(
            token = option.token,
            orderabilityType = PREORDER,
            patchOrderabilityType = true,
            expectedShipDate = expectedShipDateToUse.millis,
            patchExpectedShipDate = true,
            expectedShipWindowDays = expectedShipWindowDaysToUse.toLong(),
            patchExpectedShipWindowDays = true,
            stopSellingAt = orderByDateToUse.millis,
            patchStopSellingAt = true,
        )
    }

    private fun immediateUpdateRequestFromOption(option: ProductOption): SubmitProductBatchUpdateRequest.ProductOptionUpdate {
        return SubmitProductBatchUpdateRequest.ProductOptionUpdate(
            token = option.token,
            orderabilityType = IMMEDIATE,
            patchOrderabilityType = true,
            expectedShipDate = null,
            patchExpectedShipDate = true,
            expectedShipWindowDays = null,
            patchExpectedShipWindowDays = true,
            stopSellingAt = null,
            patchStopSellingAt = true,
        )
    }

    private fun List<ProductOption>.toUnchangedRequest(): List<SubmitProductBatchUpdateRequest.ProductOptionUpdate> =
        map { option -> SubmitProductBatchUpdateRequest.ProductOptionUpdate(token = option.token) }
}
