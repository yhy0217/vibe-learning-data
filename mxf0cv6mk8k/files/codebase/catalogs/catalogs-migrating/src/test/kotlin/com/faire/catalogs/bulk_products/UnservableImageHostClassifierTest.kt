package com.faire.catalogs.bulk_products

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class UnservableImageHostClassifierTest {
    @ParameterizedTest
    @CsvSource(
        "https://we.tl/t-example, WeTransfer",
        "https://wetransfer.com/downloads/abc/def, WeTransfer",
        "https://www.wetransfer.com/downloads/abc/def, WeTransfer",
        "https://team.wetransfer.com/downloads/abc/def, WeTransfer",
        "https://icloud.com/iclouddrive/abc, iCloud",
        "https://icloud.com/photos/abc, iCloud",
        "https://share.icloud.com/photos/abc, iCloud",
        "https://www.icloud.com/sharedalbum/#abc, iCloud",
        "https://icloud.com/sharedalbum/abc, iCloud",
        "https://canva.com/design/abc/def/view?utm_source=share, Canva",
        "https://www.canva.com/design/abc/edit/, Canva",
        "https://canva.link/abc, Canva",
        "https://studio.my.canva.site/, Canva",
        "https://studio.my.canva.site/about, Canva",
        "https://photos.google.com/share/abc, Google Photos",
        "https://PHOTOS.GOOGLE.COM/photo/abc, Google Photos",
        "https://box.com/s/abc, Box",
        "https://app.box.com/s/abc, Box",
        "https://box.com/file/123, Box",
        "https://box.com/folder/123, Box",
        "https://1drv.ms/f/s!abc, OneDrive",
        "https://1drv.ms/f/c/abc, OneDrive",
        "https://onedrive.live.com/:f:/g/abc, OneDrive",
        "https://contoso.sharepoint.com/:f:/s/abc, SharePoint",
        "https://contoso-my.sharepoint.com/:f:/g/personal/abc, SharePoint",
        "https://u.pcloud.link/publink/show?code=abc, pCloud",
        "https://e.pcloud.link/publink/show?ref=share&code=abc, pCloud",
        "https://my.pcloud.com/publink/show?code=abc, pCloud",
    )
    fun `names the service for a known share page`(url: String, hostName: String) {
        assertThat(UnservableImageHostClassifier.classify(url)).isEqualTo(hostName)
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "https://filedn.com/abc/image.jpg",
            "https://filedn.eu/abc/image.jpg",
            "https://app.box.com/shared/static/abc.jpg",
            "https://box.com/shared/static/abc.jpg",
            "https://cdn.example.com/image.jpg",
            "https://lh3.googleusercontent.com/abc",
            "https://photos.app.goo.gl/abc",
            "https://studio.my.canva.site/_assets/media/abc.png",
            "https://1drv.ms/:f:/s/abc",
            "https://1drv.ms/:i:/s/abc",
            "https://1drv.ms/u/s!abc",
            "https://1drv.ms/t/c/abc",
            "https://onedrive.live.com/:i:/g/abc",
            "https://onedrive.live.com/?cid=abc&id=def",
            "https://contoso.sharepoint.com/:i:/g/abc",
            "https://contoso.sharepoint.com/sites/abc/:f:/s/abc",
            "https://wetransfer.com/downloads-other/abc",
            "https://team.wetransfer.com/image.jpg",
            "https://nested.team.wetransfer.com/downloads/abc",
            "https://canva.com/design/abc/preview",
            "https://canva.com/design/view",
            "https://canva.com/design/abc/view/image.jpg",
            "https://canva.com/design/abc/editing",
            "https://my.canva.site/image.jpg",
            "https://box.com/files/abc",
            "https://share.icloud.com/sharedalbum/abc",
            "https://icloud.com/photo/abc",
            "https://photos.google.com/search/abc",
            "https://u.pcloud.link/publink/show?other=abc",
            "https://u.pcloud.link/publink/show?code=",
            "https://u.pcloud.link/publink/show/extra?code=abc",
            "https://other.pcloud.link/publink/show?code=abc",
            "https://notwetransfer.com/downloads/abc",
            "https://team.wetransfer.com.example.com/downloads/abc",
            "https://studio.notmy.canva.site/",
            "https://contoso.notsharepoint.com/:f:/s/abc",
            "https://we.tl.example.com/t-example",
            "https://we.tl@cdn.example.com/t-example",
            "ftp://wetransfer.com/downloads/abc",
            "wetransfer.com/downloads/abc",
            "not a url",
        ],
    )
    fun `leaves other URLs alone`(url: String) {
        assertThat(UnservableImageHostClassifier.classify(url)).isNull()
    }
}
