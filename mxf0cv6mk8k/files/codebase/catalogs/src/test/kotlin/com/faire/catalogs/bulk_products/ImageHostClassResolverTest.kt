package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.metrics.BulkImageDownloadMetric.HostClass
import com.faire.catalogs.bulk_products.service.ImageHostClassResolver
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class ImageHostClassResolverTest {
    @ParameterizedTest
    @CsvSource(
        "https://www.dropbox.com/scl/fi/abc/photo.jpg?dl=0, DROPBOX",
        "https://dropbox.com/s/abc/photo.jpg, DROPBOX",
        "https://dl.dropboxusercontent.com/s/abc/photo.jpg, DROPBOX",
        "https://drive.google.com/file/d/abc/view, GOOGLE_DRIVE",
        "https://docs.google.com/uc?id=abc, GOOGLE_DRIVE",
        "https://drive.usercontent.google.com/download?id=abc, GOOGLE_DRIVE",
        "https://cdn.shopify.com/s/files/1/photo.jpg, SHOPIFY_CDN",
        "https://i.etsystatic.com/123/r/il/photo.jpg, ETSY_CDN",
        "https://wsrv.nl/?url=example.com/photo.jpg, IMAGE_PROXY",
        "https://images.weserv.nl/?url=example.com/photo.jpg, IMAGE_PROXY",
        "https://wetransfer.com/downloads/abc/def, WETRANSFER",
        "https://brand.wetransfer.com/downloads/abc, WETRANSFER",
        "https://we.tl/t-abc, WETRANSFER",
        "https://1drv.ms/i/s!abc, ONEDRIVE_SHAREPOINT",
        "https://onedrive.live.com/?cid=abc&id=def, ONEDRIVE_SHAREPOINT",
        "https://contoso.sharepoint.com/:i:/g/abc, ONEDRIVE_SHAREPOINT",
        "https://contoso-my.sharepoint.com/personal/abc/photo.jpg, ONEDRIVE_SHAREPOINT",
        "https://box.com/s/abc, BOX",
        "https://app.box.com/s/abc, BOX",
        "https://public.boxcloud.com/api/2.0/files/abc/content, BOX",
        "https://u.pcloud.link/publink/show?code=abc, PCLOUD",
        "https://my.pcloud.com/publink/show?code=abc, PCLOUD",
        "https://filedn.com/abc/photo.jpg, PCLOUD",
        "https://filedn.eu/abc/photo.jpg, PCLOUD",
        "https://photos.google.com/share/abc, GOOGLE_PHOTOS",
        "https://photos.app.goo.gl/abc, GOOGLE_PHOTOS",
        "https://icloud.com/photos/#abc, ICLOUD",
        "https://www.icloud.com/sharedalbum/#abc, ICLOUD",
        "https://cvws.icloud-content.com/B/abc/photo.jpg, OTHER",
        "https://www.canva.com/design/abc/view, CANVA",
        "https://canva.link/abc, CANVA",
        "https://brand.my.canva.site/photo.jpg, CANVA",
        "https://sharepoint.com/photo.jpg, OTHER",
        "https://pcloud.link/photo.jpg, OTHER",
        "https://my.canva.site/photo.jpg, OTHER",
        "https://notbox.com/photo.jpg, OTHER",
        "https://lh3.googleusercontent.com/abc=w1200, OTHER",
        "HTTPS://WWW.DROPBOX.COM/s/abc/photo.jpg, DROPBOX",
        "https://notdropbox.com/photo.jpg, OTHER",
        "https://dropbox.com.example.com/photo.jpg, OTHER",
        "https://sheets.google.com/photo.jpg, OTHER",
        "https://cdn.example.com/photo.jpg, OTHER",
        "photo.jpg, OTHER",
    )
    fun `classifies the host of the cell url`(cellUrl: String, expected: HostClass) {
        assertThat(ImageHostClassResolver.resolve(cellUrl)).isEqualTo(expected)
    }
}
