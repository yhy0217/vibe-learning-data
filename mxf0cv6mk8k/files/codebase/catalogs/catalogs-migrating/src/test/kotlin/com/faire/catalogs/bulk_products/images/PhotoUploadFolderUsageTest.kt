package com.faire.catalogs.bulk_products.images

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class PhotoUploadFolderUsageTest {

    @Test
    fun `starts from the listing's totals and names`() {
        val usage = PhotoUploadFolderUsage(listOf(PhotoUploadObject("a.jpg", 10), PhotoUploadObject("b.jpg", 20)))

        assertThat(usage.photoCount).isEqualTo(2)
        assertThat(usage.bytes).isEqualTo(30)
        assertThat("a.jpg" in usage).isTrue()
        assertThat("c.jpg" in usage).isFalse()
    }

    @Test
    fun `add counts a new name once and leaves a listed name alone`() {
        val usage = PhotoUploadFolderUsage(listOf(PhotoUploadObject("a.jpg", 10)))

        usage.add("b.jpg", 5)
        usage.add("b.jpg", 5)
        usage.add("a.jpg", 10)

        assertThat(usage.photoCount).isEqualTo(2)
        assertThat(usage.bytes).isEqualTo(15)
    }

    @Test
    fun `fits allows a photo up to the photo cap and no further`() {
        val listing = List(PhotoUploads.MAX_PHOTOS_PER_FOLDER - 1) { PhotoUploadObject("photo-$it.jpg", 1) }
        val usage = PhotoUploadFolderUsage(listing)

        assertThat(usage.fits(1)).isTrue()
        usage.add("last.jpg", 1)
        assertThat(usage.fits(1)).isFalse()
    }

    @Test
    fun `fits allows bytes up to the byte cap and no further`() {
        val usage = PhotoUploadFolderUsage(listOf(PhotoUploadObject("big.jpg", PhotoUploads.MAX_BYTES_PER_FOLDER - 10)))

        assertThat(usage.fits(10)).isTrue()
        assertThat(usage.fits(11)).isFalse()
    }
}
