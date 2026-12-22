package com.faire.catalogs.bulk_products.images

import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.ENABLE_BULK_IMAGE_MATCH_BY_PRODUCT_NAME_260728
import com.faire.catalogs.bulk_products.metrics.BulkImageUnassignedMetric
import com.faire.catalogs.bulk_products.settings.BulkImageMatcher
import com.faire.catalogs.bulk_products.settings.BulkImageMatcherConfig
import com.faire.catalogs.bulk_products.settings.BulkImageMatcherConfigResolver
import com.faire.common.TokenType.BRAND
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.proto.data.BulkImageMatcherBehaviour.Delivery
import com.faire.proto.data.BulkImageMatcherBehaviour.StatusBehaviour
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

private val ATTACH = BulkImageMatcherConfig(Delivery.ATTACH, StatusBehaviour.KEEP_TEMPLATE)
private val LOG_ONLY = BulkImageMatcherConfig(Delivery.LOG_ONLY, StatusBehaviour.KEEP_TEMPLATE)
private val BEHAVIOURS = BulkImageMatcher.entries.associateWith { ATTACH } + (BulkImageMatcher.STYLE_CODE to LOG_ONLY)
private const val SUMMARY_MESSAGE = "Resolved the photos of a bulk upload pass"

private val EVERY_REASON_SHEET = PhotoSheetView(
    listOf(
        product(1, skus = listOf("CV5000")),
        product(2, name = "Mug", skus = listOf("MG5000")),
        product(3, isUpdate = true, skus = listOf("UP5000")),
        product(4, skus = listOf("IC5000"), imageCells = listOf("other.jpg")),
        product(5, skus = listOf("AM5000")),
        product(6, skus = listOf("AM5000")),
        product(7, skus = listOf("123")),
        product(8, skus = listOf("AB")),
        product(9, skus = listOf("ST5000-RED", "ST5000-BLUE")),
        product(10),
    ),
)
private val EVERY_REASON_LISTING = (1..10).mapToSet { "cv5000-$it.jpg" } + setOf(
    "cv5000.jpg",
    "mug.jpg",
    "mg5000.jpg",
    "up5000.jpg",
    "ic5000.jpg",
    "other.jpg",
    "am5000.jpg",
    "123.jpg",
    "ab-9.jpg",
    "st5000.jpg",
    "lifestyle.jpg",
)

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
@ExtendWith(TestMetricsExtension::class)
internal class PassPhotoAssignmentPlannerTest {
    private val brandToken = "b_test".toToken<BRAND>()
    private val settings: Settings = mockk()
    private val bulkImageMatcherConfigResolver: BulkImageMatcherConfigResolver = mockk()
    private val planner = PassPhotoAssignmentPlanner(bulkImageMatcherConfigResolver, settings)

    @BeforeEach
    fun setUp() {
        Logger.addExternalLoggerFactory(TestInfoAppender.getFactory())
        Logger.addExternalLoggerFactory(TestErrorAppender.getFactory())
        TestInfoAppender.reset()
        TestErrorAppender.reset()
        every { bulkImageMatcherConfigResolver.resolve(brandToken) } returns BEHAVIOURS
        every { settings.get(brandToken, ENABLE_BULK_IMAGE_MATCH_BY_PRODUCT_NAME_260728) } returns true
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(PhotoResolver)
    }

    @Test
    fun `plan should give each product the photos the resolver assigns it`() {
        val sheetView = PhotoSheetView(listOf(product(3, skus = listOf("CV5000")), product(5)))

        val plan = planner.plan(brandToken, sheetView, setOf("cv5000.jpg", "cv5000-2.jpg"))

        assertThat(plan.assignedImagesOf(3)).containsExactly(
            AssignedImage(
                key = "cv5000.jpg",
                rowNumber = 3,
                slot = AssignedImage.PRODUCT_SLOT,
                matcherName = BulkImageMatcher.SKU.name,
                stayDraft = false,
            ),
            AssignedImage(
                key = "cv5000.jpg",
                rowNumber = 3,
                slot = AssignedImage.OPTION_SLOT,
                matcherName = BulkImageMatcher.SKU.name,
                stayDraft = false,
            ),
            AssignedImage(
                key = "cv5000-2.jpg",
                rowNumber = 3,
                slot = AssignedImage.PRODUCT_SLOT,
                matcherName = BulkImageMatcher.IDENTIFIER_SUFFIX.name,
                stayDraft = false,
            ),
        )
        assertThat(plan.assignedImagesOf(5)).isEmpty()
    }

    @Test
    fun `plan should leave a job whose first row is not a product of the sheet to in-job matching`() {
        val sheetView = PhotoSheetView(listOf(product(3, skus = listOf("CV5000")), product(5)))

        val plan = planner.plan(brandToken, sheetView, setOf("cv5000.jpg"))

        assertThat(plan.assignedImagesOf(99)).isNull()
        assertThat(plan.assignedImagesOf(3)).containsExactly(
            AssignedImage(
                key = "cv5000.jpg",
                rowNumber = 3,
                slot = AssignedImage.PRODUCT_SLOT,
                matcherName = BulkImageMatcher.SKU.name,
                stayDraft = false,
            ),
            AssignedImage(
                key = "cv5000.jpg",
                rowNumber = 3,
                slot = AssignedImage.OPTION_SLOT,
                matcherName = BulkImageMatcher.SKU.name,
                stayDraft = false,
            ),
        )
    }

    @Test
    fun `plan should equal the resolver on the sheet with an entry for every product`() {
        val plan = planner.plan(brandToken, EVERY_REASON_SHEET, EVERY_REASON_LISTING)

        val resolution = PhotoResolver.resolve(
            sheetView = EVERY_REASON_SHEET,
            listing = EVERY_REASON_LISTING,
            behaviours = BEHAVIOURS,
            matchByProductName = true,
        )
        assertThat(plan).isEqualTo(PassPhotoPlan.Resolved.of(EVERY_REASON_SHEET, resolution))
        val resolved = plan as PassPhotoPlan.Resolved
        assertThat(resolved.assignedImagesByRowNumber.keys).containsExactly(1, 2, 3, 4, 5, 6, 7, 8, 9, 10)
        assertThat(resolved.audit).isEqualTo(PhotoAssignmentAudit.of(resolution))
    }

    @Test
    fun `plan should report every unassigned reason the resolver gives`() {
        val plan = planner.plan(brandToken, EVERY_REASON_SHEET, EVERY_REASON_LISTING) as PassPhotoPlan.Resolved

        assertThat(plan.unassigned.map { it.reason })
            .containsExactlyInAnyOrderElementsOf(UnassignedPhotoReason.entries)
        assertThat(plan.unassigned.single { it.reason == UnassignedPhotoReason.OVER_CAP }.key).startsWith("cv5000")
        assertThat(plan.assignedImagesOf(1)!!.filter { it.slot == AssignedImage.PRODUCT_SLOT }).hasSize(10)
        assertThat(plan.assignedImagesOf(2)!!.map { it.key }).containsExactly("mug.jpg")
    }

    @Test
    fun `plan should log one summary of counts without file names`() {
        planner.plan(brandToken, EVERY_REASON_SHEET, EVERY_REASON_LISTING)

        val summary = TestInfoAppender.takeLastEntriesContaining { it.message == SUMMARY_MESSAGE }.single()
        assertThat(summary.metadata)
            .containsEntry("product-count", 10)
            .containsEntry("assigned-photo-count", 11)
            .containsEntry("assigned-option-count", 1)
            .containsEntry(
                "assigned-photos-by-matcher-and-tier",
                mapOf(
                    "SKU" to mapOf("EXACT" to 1, "LIKELY" to 0),
                    "STYLE_CODE" to mapOf("EXACT" to 0, "LIKELY" to 0),
                    "IDENTIFIER_SUFFIX" to mapOf("EXACT" to 0, "LIKELY" to 9),
                    "NORMALISED_PRODUCT_NAME" to mapOf("EXACT" to 0, "LIKELY" to 0),
                    AssignedImage.PRODUCT_NAME_MATCHER_NAME to mapOf("EXACT" to 1, "LIKELY" to 0),
                ),
            )
            .containsEntry("unassigned-photo-count", UnassignedPhotoReason.entries.size)
            .containsEntry("unassigned-photos-by-reason", UnassignedPhotoReason.entries.associate { it.name to 1 })
        assertThat(summary.metadata.values.map { it.toString() }).noneMatch { value ->
            EVERY_REASON_LISTING.any { key -> value.contains(key.substringBeforeLast('.')) }
        }
    }

    @Test
    fun `plan should leave the legacy name match off when the setting is off`() {
        every { settings.get(brandToken, ENABLE_BULK_IMAGE_MATCH_BY_PRODUCT_NAME_260728) } returns false
        val sheetView = PhotoSheetView(listOf(product(1, isUpdate = true, name = "Mug")))

        val plan = planner.plan(brandToken, sheetView, setOf("mug.jpg")) as PassPhotoPlan.Resolved

        assertThat(plan.assignedImagesOf(1)).isEmpty()
        assertThat(plan.unassigned)
            .containsExactly(UnassignedPhoto("mug.jpg", UnassignedPhotoReason.UPDATE_ROW_ONLY, candidateCount = 1))
    }

    @Test
    fun `plan should apply the legacy name match when the setting is on`() {
        val sheetView = PhotoSheetView(listOf(product(1, isUpdate = true, name = "Mug")))

        val plan = planner.plan(brandToken, sheetView, setOf("mug.jpg"))

        assertThat(plan.assignedImagesOf(1)).containsExactly(
            AssignedImage(
                key = "mug.jpg",
                rowNumber = 1,
                slot = AssignedImage.PRODUCT_SLOT,
                matcherName = AssignedImage.PRODUCT_NAME_MATCHER_NAME,
                stayDraft = false,
            ),
        )
    }

    @Test
    fun `plan should return the failed plan and log an error without file names when the resolver fails`() {
        mockkObject(PhotoResolver)
        every { PhotoResolver.resolve(any(), any(), any(), any()) } throws
            IllegalArgumentException("A photo is assigned to more than one product")

        val plan = planner.plan(brandToken, EVERY_REASON_SHEET, EVERY_REASON_LISTING)

        assertThat(plan).isEqualTo(PassPhotoPlan.Failed)
        assertThat(plan.assignedImagesOf(1)).isNull()
        val error = TestErrorAppender.takeEntries().single()
        assertThat(error.metadata)
            .containsEntry("product-count", 10)
            .containsEntry("photo-count", EVERY_REASON_LISTING.size)
            .containsEntry("exception-class", IllegalArgumentException::class.java.name)
        assertThat(TestInfoAppender.takeLastEntriesContaining { it.message == SUMMARY_MESSAGE }).isEmpty()
        assertNoUnassignedPhotoRecorded()
    }

    @ParameterizedTest
    @EnumSource(UnassignedPhotoReason::class)
    fun `plan should count each unassigned photo once under its reason`(reason: UnassignedPhotoReason) {
        planner.plan(brandToken, EVERY_REASON_SHEET, EVERY_REASON_LISTING)

        assertThatMetric(BulkImageUnassignedMetric)
            .withLabels(BulkImageUnassignedMetric.Labels.REASON withValue reason)
            .hasCountOf(1)
    }

    @Test
    fun `plan should not count a photo named in an image cell`() {
        val sheetView = PhotoSheetView(listOf(product(1, skus = listOf("IC5000"), imageCells = listOf("other.jpg"))))

        val plan = planner.plan(brandToken, sheetView, setOf("other.jpg")) as PassPhotoPlan.Resolved

        assertThat(plan.unassigned).isEmpty()
        assertNoUnassignedPhotoRecorded()
    }

    private fun assertNoUnassignedPhotoRecorded() {
        UnassignedPhotoReason.entries.forEach { reason ->
            assertThatMetric(BulkImageUnassignedMetric)
                .withLabels(BulkImageUnassignedMetric.Labels.REASON withValue reason)
                .recordedNoMetrics()
        }
    }
}

private fun product(
    firstRowNumber: Int,
    isUpdate: Boolean = false,
    name: String? = "Product $firstRowNumber",
    skus: List<String?> = listOf(null),
    imageCells: List<String> = listOf(),
): PhotoSheetProduct {
    return PhotoSheetProduct(
        firstRowNumber = firstRowNumber,
        isUpdate = isUpdate,
        name = name,
        rows = skus.mapIndexed { index, sku ->
            PhotoSheetRow(
                rowNumber = firstRowNumber + index,
                sku = sku,
                imageCells = if (index == 0) imageCells else listOf(),
            )
        },
    )
}
