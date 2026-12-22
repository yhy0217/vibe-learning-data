package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.service.SaveImageResult

/** One uploaded photo, with its name already decoded to UTF-8 and the bytes the route read from the request. */
class PhotoUploadFile(val utf8FileName: String, val bytes: ByteArray)

class PhotoUploadFileResult(val utf8FileName: String, val result: SaveImageResult)
