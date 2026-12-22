package com.faire.vendor.ups

import org.joda.time.format.DateTimeFormat
import org.joda.time.format.DateTimeFormatter

object UpsDateFormatters {
    val SFTP_FILE_NAME_FORMATTER: DateTimeFormatter = DateTimeFormat.forPattern("yyyy-MM-dd'T'HH_mm_ss'Z'")
}
