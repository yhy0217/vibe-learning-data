package com.faire.layout.persistence

import org.joda.time.DateTime

class PreorderDateCount {
    lateinit var expectedShipDate: DateTime
    var expectedShipWindowDays: Int = 0
    var productCount: Long = 0
}
