package com.faire.catalogs.bulk_products.images

import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.common.TokenType.DOCUMENT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import org.junit.jupiter.params.provider.ValueSource

private val FIRST_DOCUMENT = "d_abcde12345".toToken<DOCUMENT>()
private val SECOND_DOCUMENT = "d_fghij67890".toToken<DOCUMENT>()

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class PhotoUploadsTest {

    @Test
    fun `parseDocumentPathToken should parse a valid document token`() {
        assertThat(PhotoUploads.parseDocumentPathToken("d_abcde12345")).isEqualTo(FIRST_DOCUMENT)
    }

    @ParameterizedTest
    @ValueSource(
        strings = ["d_a%2F..%2Fx", "d_a/../x", "d_abcde.12345", "p_abcde12345", "bipr_abcde12345", "", "d_", "d_ab"],
    )
    fun `parseDocumentPathToken should return null for anything but a plain valid document token`(raw: String) {
        assertThat(PhotoUploads.parseDocumentPathToken(raw)).isNull()
    }

    @Test
    fun `parseRunPathToken should parse a valid run token`() {
        assertThat(PhotoUploads.parseRunPathToken("bipr_abcde12345"))
            .isEqualTo("bipr_abcde12345".toToken<BULK_PRODUCT_IMPORT_RUN>())
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "p_abc",
            "bipr_x%2Fy",
            "bipr_x/../y",
            "bipr_abcde.12345",
            "bipr_abcde12345~signature",
            "d_abcde12345",
            "",
            "bipr_",
            "bipr_ab",
        ],
    )
    fun `parseRunPathToken should return null for anything but a plain valid run token`(raw: String) {
        assertThat(PhotoUploads.parseRunPathToken(raw)).isNull()
    }

    @Test
    fun `folderSubKey should hold the document id once and end with a slash`() {
        val subKey = PhotoUploads.folderSubKey(FIRST_DOCUMENT)

        assertThat(subKey).isEqualTo("photo-uploads/d_abcde12345/")
        assertThat(subKey.windowed(FIRST_DOCUMENT.id.length).count { it == FIRST_DOCUMENT.id }).isEqualTo(1)
    }

    @ParameterizedTest
    @MethodSource("rejectedNames")
    fun `checkName should reject an unsafe name`(name: String, reason: PhotoUploadNameRejection) {
        assertThat(PhotoUploads.checkName(name)).isEqualTo(PhotoUploadNameCheck.Rejected(reason))
    }

    @ParameterizedTest
    @MethodSource("acceptedNames")
    fun `checkName should accept a safe name in its normalized form`(name: String, expected: String) {
        assertThat(PhotoUploads.checkName(name)).isEqualTo(PhotoUploadNameCheck.Accepted(expected))
    }

    @Test
    fun `selectPhotosToCopy should keep folder and listing order and skip rejected and already kept names`() {
        val selection = PhotoUploads.selectPhotosToCopy(
            listOf(
                PhotoUploadFolderListing(documentToken = FIRST_DOCUMENT, names = listOf("b.jpg", "._a.jpg", "a.jpg")),
                PhotoUploadFolderListing(documentToken = SECOND_DOCUMENT, names = listOf("c.jpg", "a.jpg", " d.jpg")),
            ),
        )

        assertThat(selection.photos).containsExactly(
            FIRST_DOCUMENT to "b.jpg",
            FIRST_DOCUMENT to "a.jpg",
            SECOND_DOCUMENT to "c.jpg",
        )
        assertThat(selection.leftOutOverCaps).isEqualTo(0)
    }

    @Test
    fun `selectPhotosToCopy should stop a folder at the per-folder cap and count what it left out`() {
        val names = (1..PhotoUploads.MAX_PHOTOS_PER_FOLDER + 3).map { "photo-$it.jpg" }

        val selection = PhotoUploads.selectPhotosToCopy(
            listOf(PhotoUploadFolderListing(documentToken = FIRST_DOCUMENT, names = names)),
        )

        assertThat(selection.photos).hasSize(PhotoUploads.MAX_PHOTOS_PER_FOLDER)
        val lastKeptName = "photo-${PhotoUploads.MAX_PHOTOS_PER_FOLDER}.jpg"
        assertThat(selection.photos.last()).isEqualTo(FIRST_DOCUMENT to lastKeptName)
        assertThat(selection.leftOutOverCaps).isEqualTo(3)
    }

    @Test
    fun `selectPhotosToCopy should stop the run at the per-run cap across folders`() {
        val firstNames = (1..15_000).map { "first-$it.jpg" }
        val secondNames = (1..5_001).map { "second-$it.jpg" }

        val selection = PhotoUploads.selectPhotosToCopy(
            listOf(
                PhotoUploadFolderListing(documentToken = FIRST_DOCUMENT, names = firstNames),
                PhotoUploadFolderListing(documentToken = SECOND_DOCUMENT, names = secondNames),
            ),
        )

        assertThat(selection.photos).hasSize(PhotoUploads.MAX_PHOTOS_PER_RUN)
        assertThat(selection.photos.last()).isEqualTo(SECOND_DOCUMENT to "second-5000.jpg")
        assertThat(selection.leftOutOverCaps).isEqualTo(1)
    }

    companion object {
        @JvmStatic
        fun rejectedNames(): List<Arguments> = listOf(
            Arguments.of("", PhotoUploadNameRejection.EMPTY),
            Arguments.of("   ", PhotoUploadNameRejection.EMPTY),
            Arguments.of(".", PhotoUploadNameRejection.DOT_SEGMENT),
            Arguments.of("..", PhotoUploadNameRejection.DOT_SEGMENT),
            Arguments.of("a/b.jpg", PhotoUploadNameRejection.SLASH),
            Arguments.of("a\\b.jpg", PhotoUploadNameRejection.BACKSLASH),
            Arguments.of("a\u0000b.jpg", PhotoUploadNameRejection.CONTROL_CHARACTER),
            Arguments.of("a\u001Fb.jpg", PhotoUploadNameRejection.CONTROL_CHARACTER),
            Arguments.of("a\u007Fb.jpg", PhotoUploadNameRejection.CONTROL_CHARACTER),
            Arguments.of("a\u009Fb.jpg", PhotoUploadNameRejection.CONTROL_CHARACTER),
            Arguments.of("a\u061Cb.jpg", PhotoUploadNameRejection.BIDI_CONTROL),
            Arguments.of("a\u200Eb.jpg", PhotoUploadNameRejection.BIDI_CONTROL),
            Arguments.of("a\u200Fb.jpg", PhotoUploadNameRejection.BIDI_CONTROL),
            Arguments.of("a\u202Ab.jpg", PhotoUploadNameRejection.BIDI_CONTROL),
            Arguments.of("gpj.\u202Eb", PhotoUploadNameRejection.BIDI_CONTROL),
            Arguments.of("a\u2066b.jpg", PhotoUploadNameRejection.BIDI_CONTROL),
            Arguments.of("a\u2069b.jpg", PhotoUploadNameRejection.BIDI_CONTROL),
            Arguments.of("._front.jpg", PhotoUploadNameRejection.APPLE_DOUBLE_FILE),
            Arguments.of("a".repeat(252) + ".jpg", PhotoUploadNameRejection.TOO_LONG),
            Arguments.of("\u00E9".repeat(128), PhotoUploadNameRejection.TOO_LONG),
        )

        @JvmStatic
        fun acceptedNames(): List<Arguments> = listOf(
            Arguments.of("front.jpg", "front.jpg"),
            Arguments.of("e\u0301te\u0301.jpg", "\u00E9t\u00E9.jpg"),
            Arguments.of("  front.jpg  ", "front.jpg"),
            Arguments.of("AB1234    front.jpg", "AB1234    front.jpg"),
            Arguments.of("a".repeat(251) + ".jpg", "a".repeat(251) + ".jpg"),
            Arguments.of("\u00E9".repeat(127) + "a", "\u00E9".repeat(127) + "a"),
            Arguments.of("a._b.jpg", "a._b.jpg"),
        )
    }
}
