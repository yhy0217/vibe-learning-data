package com.faire.catalogs.bulk_products.n41

object N41SampleRows {
    const val EXPECTED_PRODUCTS = 7

    val STYLES = listOf("ZZ1001", "ZZ1002", "ZZ1003", "ZZ1004", "ZZ1005", "ZZ1006", "ZZ1006-VR")

    val CSV: String = """
        Style,Color,Size Cat.,Bundle,Description,Price1,MSRP,Avail. Date,COO,Fab. Content,Season,HSTariffNo
        ZZ1001,Navy,S-L,2-2-2,Cotton Crew Tee,12.50,25.00,2027-03-01,CHN,100% Cotton,SS27,6109.10
        ZZ1001,Red,S-L,2-2-2,Cotton Crew Tee,12.50,25.00,2027-03-01,CHN,100% Cotton,SS27,6109.10
        ZZ1002,Navy,S-L,2-2-2,Wool Blend Scarf,8.00,,2026-10-01,PER,Wool,FW26,6214.11
        ZZ1002,Red,S-L,4,Wool Blend Scarf,8.00,,2026-10-01,PER,Wool,FW26,6214.11
        ZZ1003,Natural,ONE SIZE,,Canvas Tote,6.00,15.00,,USA,Canvas,ALL,4202.92
        ZZ1004,Navy,S-L,2-2-2,Cotton Crew Tee,12.50,25.00,2027-04-01,CHN,100% Cotton,SS27,6109.10
        ZZ1004,Sand,S-L,2-2-2,Cotton Crew Tee,12.50,25.00,2027-04-01,CHN,100% Cotton,SS27,6109.10
        ZZ1005,Natural,ONE SIZE,,Linen Napkin,,30.00,,USA,Linen,ALL,6302.51
        ZZ1006,Natural,ONE SIZE,,Linen Shirt,12.50,25.00,,USA,Linen,SS27,6205.90
        ZZ1006-VR,Natural,ONE SIZE,,Linen Shirt,12.50,25.00,,USA,Linen,SS27,6205.90
        ,,,,,,,,,,,
    """.trimIndent()
}
