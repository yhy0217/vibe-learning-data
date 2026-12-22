package com.faire.catalogs.bulk_products

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.images.PassPhotoAssignmentPlanner
import com.faire.catalogs.bulk_products.images.PassPhotoPlan
import com.faire.catalogs.bulk_products.images.PhotoSheetProduct
import com.faire.catalogs.bulk_products.images.PhotoSheetRow
import com.faire.catalogs.bulk_products.images.PhotoSheetView
import com.faire.catalogs.bulk_products.service.ProductOrOptionDataRow
import com.faire.catalogs.bulk_products.service.key
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.core.cache.UncachedWireAdapter
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val OPTION_IMAGE_CELL = "Green Saucer.jpg"
private const val OPTION_IMAGE_KEY = "green_saucer.jpg"
private val LISTING = setOf(
    OPTION_IMAGE_KEY,
    "blue_mug.jpg",
    "red-cup.png",
    "plate.jpg",
    "bowl.jpeg",
    "https-photo.jpg",
    "never-named.jpg",
)
private val IMAGE_CELLS = listOf(
    "Blue Mug.jpg",
    "red-cup",
    "plate.jpg, bowl.jpeg",
    "https://cdn.example.com/https-photo.jpg",
    "N/A",
)
private val FOLDED_LISTING = setOf(
    "img_1.jpg",
    "shoot_b____img_1.jpg",
    "shoot_a____img_1.jpg",
    "shoot_a____blue_mug.jpg",
    "a____b____img_2.jpg",
    "shoot_a____never_named.jpg",
)
private val FOLDED_IMAGE_CELLS = listOf("IMG_1.jpg", "Shoot B    IMG_1.jpg", "Blue Mug.jpg", "img_2")

private object PassPhotoExplicitKeysParityTestModule : KAbstractModule() {
    override fun configure() {
        install(
            Modules.override(TestCatalogsAppModule).with(
                object : KAbstractModule() {
                    override fun configure() {
                        bind<WireAdapter>().to<UncachedWireAdapter>()
                    }
                },
            ),
        )
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class PassPhotoExplicitKeysParityTest {
    @MiskTestModule
    private val module = PassPhotoExplicitKeysParityTestModule

    @Inject
    private lateinit var fixture: BulkImportImageMatcherTestFixture

    @Inject
    private lateinit var planner: PassPhotoAssignmentPlanner

    @Test
    fun `the photos the planner keeps for image cells are exactly the photos the job resolves from those cells`() {
        val brandToken = fixture.seedBrandWithOwner()

        val productImageRows = IMAGE_CELLS.map { cell -> listOf(fixture.imageRow(productImages = cell.split(' '))) }
        val optionImageRows = listOf(
            fixture.imageRow(productImages = listOf()),
            fixture.imageRow(productImages = listOf(), optionImage = OPTION_IMAGE_CELL).copy(rowNumber = 1),
        )
        val keysTheJobResolves = (productImageRows + listOf(optionImageRows)).flatMapTo(mutableSetOf()) { rows ->
            keysTheJobMoves(brandToken, rows, LISTING)
        }
        val sheetView = PhotoSheetView(
            IMAGE_CELLS.mapIndexed { index, cell ->
                PhotoSheetProduct(
                    firstRowNumber = index + 1,
                    isUpdate = false,
                    name = null,
                    rows = listOf(PhotoSheetRow(rowNumber = index + 1, sku = null, imageCells = listOf(cell))),
                )
            } + PhotoSheetProduct(
                firstRowNumber = IMAGE_CELLS.size + 1,
                isUpdate = false,
                name = null,
                rows = listOf(
                    PhotoSheetRow(rowNumber = IMAGE_CELLS.size + 1, sku = null, imageCells = listOf()),
                    PhotoSheetRow(rowNumber = IMAGE_CELLS.size + 2, sku = null, imageCells = listOf(OPTION_IMAGE_CELL)),
                ),
            ),
        )
        val plan = planner.plan(brandToken, sheetView, LISTING) as PassPhotoPlan.Resolved
        val decidedKeys = plan.audit.assignedImagesByRowNumber.values.flatten().map { it.key } +
            plan.audit.unassignedImages.map { it.key }

        assertThat(LISTING - decidedKeys.toSet()).isEqualTo(keysTheJobResolves)
        assertThat(keysTheJobResolves)
            .containsExactlyInAnyOrder(OPTION_IMAGE_KEY, "blue_mug.jpg", "red-cup.png", "plate.jpg", "bowl.jpeg")
        assertThat(decidedKeys).doesNotContain(OPTION_IMAGE_KEY)
    }

    @Test
    fun `the planner and the job agree on the photos image cells name inside a dropped folder`() {
        assertThat(keysTheCellsName(FOLDED_LISTING, FOLDED_IMAGE_CELLS, setOf("shoot_a____img_1.jpg"))).containsExactlyInAnyOrder(
            "img_1.jpg",
            "shoot_b____img_1.jpg",
            "shoot_a____blue_mug.jpg",
            "a____b____img_2.jpg",
        )
    }

    @Test
    fun `a full folded name in a cell leaves the same-named photo of another folder to the rules`() {
        val listing = setOf("shoot_a____img_1.jpg", "shoot_b____img_1.jpg")

        assertThat(keysTheCellsName(listing, listOf("Shoot B    IMG_1.jpg"))).containsExactly("shoot_b____img_1.jpg")
    }

    @Test
    fun `a cell naming a root photo also keeps the same-named folder photo from the rules`() {
        val listing = setOf("img_1.jpg", "shoot_a____img_1.jpg")

        assertThat(keysTheCellsName(listing, listOf("IMG_1.jpg"), alsoReserved = setOf("shoot_a____img_1.jpg")))
            .containsExactly("img_1.jpg")
    }

    private fun keysTheCellsName(listing: Set<String>, cells: List<String>, alsoReserved: Set<String> = setOf()): Set<String> {
        val brandToken = fixture.seedBrandWithOwner()
        val keysTheJobResolves = cells.flatMapTo(mutableSetOf()) { cell ->
            val productImages = cell.split(' ').filter { it.isNotEmpty() }
            keysTheJobMoves(brandToken, listOf(fixture.imageRow(productImages = productImages)), listing)
        }
        val products = (cells.map { listOf(it) } + listOf(listOf())).mapIndexed { index, imageCells ->
            val sku = "IMG_1".takeIf { imageCells.isEmpty() }
            val rows = listOf(PhotoSheetRow(rowNumber = index + 1, sku = sku, imageCells = imageCells))
            PhotoSheetProduct(firstRowNumber = index + 1, isUpdate = false, name = null, rows = rows)
        }
        val plan = planner.plan(brandToken, PhotoSheetView(products), listing) as PassPhotoPlan.Resolved
        val decidedKeys = plan.audit.assignedImagesByRowNumber.values.flatten().map { it.key } +
            plan.audit.unassignedImages.map { it.key }

        assertThat(listing - decidedKeys.toSet()).isEqualTo(keysTheJobResolves + alsoReserved)
        return keysTheJobResolves
    }

    private fun keysTheJobMoves(brandToken: Token<BRAND>, rows: List<ProductOrOptionDataRow>, listing: Set<String>): List<String> {
        val importRunToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()
        val movedKeys = mutableListOf<String>()
        val matcher = fixture.buildMatcher(
            brandToken = brandToken,
            importRunToken = importRunToken,
            uploadedImageKeys = listing,
            movedKeys = movedKeys,
            coreImprovementsEnabled = true,
        )
        fixture.reconcileNewProduct(matcher, brandToken, importRunToken, rows, RecordingImportLogger())
        return movedKeys
    }
}
