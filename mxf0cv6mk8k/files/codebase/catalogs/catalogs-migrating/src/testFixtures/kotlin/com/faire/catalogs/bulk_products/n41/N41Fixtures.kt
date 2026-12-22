package com.faire.catalogs.bulk_products.n41

/**
 * Synthetic N41 exports for the layouts no real brand file has shown yet. The N41 parser was built from a single
 * real export, so these fixtures pin what it does with the other shapes brands are likely to send: extra columns,
 * unknown size scales, mixed bundles, preorder dates, title bands, alias headers and other ERPs' exports.
 *
 * Every row is made up: styles use `ZZ` codes and no fixture holds real brand data. Each fixture is CSV text, the
 * format brands upload most, so it also exercises the CSV rule that the canonical header sits on the first row.
 */
object N41Fixtures {
    /** A full export as N41 writes it: a blank first row, columns the parser ignores, and Excel serial dates. */
    val CORE_EXPORT: String = """
        ,,,,,,,,,,,,,
        Style,Color,Size Cat.,Bundle,Description,Price1,MSRP,Avail. Date,COO,Fab. Content,Season,HSTariffNo,Division,Qty
        ZZ1001,Navy,S-L,2-2-2,Cotton Crew Tee,12.50,25.00,46447,CHN,100% Cotton,SS27,6109.10,WOMENS,120
        ZZ1001,Red,S-L,2-2-2,Cotton Crew Tee,12.50,25.00,46447,CHN,100% Cotton,SS27,6109.10,WOMENS,80
        ZZ1002,Natural,ONE SIZE,,Canvas Tote,6.00,15.00,46447,USA,Canvas,SS27,4202.92,ACCESSORIES,40
        ZZ1003,Black,XS-XL,,Rib Knit Dress,22.00,48.00,46447,PER,Cotton Blend,SS27,6104.42,WOMENS,15
    """.trimIndent()

    /** The smallest export the parser accepts: only the style, color and size category columns. */
    val REQUIRED_COLUMNS_ONLY: String = """
        Style,Color,Size Cat.
        ZZ1001,Navy,S-L
        ZZ1001,Red,S-L
        ZZ1002,Natural,ONE SIZE
    """.trimIndent()

    /** One style per size category shape: dashed ranges, numeric runs, slash lists and codes outside the scale. */
    val SIZE_SCALES: String = """
        Style,Color,Size Cat.,Description
        ZZ1001,Navy,S-L,Cotton Crew Tee
        ZZ1002,Navy,2-4-6,Kids Jogger
        ZZ1003,Navy,XS/S/M,Rib Tank
        ZZ1004,Navy,PETITE,Petite Blazer
        ZZ1005,Navy,XSP-XLP,Petite Trouser
    """.trimIndent()

    /** Bundles that fit their size scale, one that doesn't, a size-prefixed bundle and one that skips a size. */
    val BUNDLES: String = """
        Style,Color,Size Cat.,Bundle,Description
        ZZ1001,Navy,S-L,2-2-2,Cotton Crew Tee
        ZZ1001,Red,S-L,2-2-2,Cotton Crew Tee
        ZZ1002,Navy,S-L,2-2-2,Wool Blend Scarf
        ZZ1002,Red,S-L,4,Wool Blend Scarf
        ZZ1003,Navy,S-L,S-L 1-2-1,Linen Shirt
        ZZ1004,Navy,S-L,1-0-1,Denim Jacket
    """.trimIndent()

    /** Every combination of a present, missing and zero wholesale `Price1` and retail `MSRP`. */
    val PRICES: String = """
        Style,Color,Size Cat.,Description,Price1,MSRP
        ZZ1001,Navy,ONE SIZE,Both Prices,12.50,25.00
        ZZ1002,Navy,ONE SIZE,No Msrp,8.00,
        ZZ1003,Navy,ONE SIZE,No Wholesale,,30.00
        ZZ1004,Navy,ONE SIZE,Zero Msrp,10.00,0
        ZZ1005,Navy,ONE SIZE,Zero Wholesale,0,20.00
        ZZ1006,Navy,ONE SIZE,No Prices,,
    """.trimIndent()

    /** Styles that share a base code and description and differ only by a suffix, as N41 writes variants. */
    val SUFFIXED_STYLES: String = """
        Style,Color,Size Cat.,Description
        ZZ1001,Navy,S-L,Cotton Crew Tee
        ZZ1001P,Navy,S-L,Cotton Crew Tee
        ZZ1001-B,Navy,S-L,Cotton Crew Tee
    """.trimIndent()

    /** Blank spacer rows and a totals row without a style, placed between styles as a report export does. */
    val TOTALS_AND_BLANK_ROWS: String = """
        Style,Color,Size Cat.,Description,Price1
        ZZ1001,Navy,S-L,Cotton Crew Tee,12.50
        ,,,,
        ,,,Totals,12.50
        ,,,,
        ZZ1002,Natural,ONE SIZE,Canvas Tote,6.00
    """.trimIndent()

    /**
     * Available dates in every supported format, plus a past date and an unsupported one. Pair it with a clock on
     * 2026-11-18, before every future date here.
     */
    val PREORDER_DATES: String = """
        Style,Color,Size Cat.,Description,Avail. Date
        ZZ1001,Navy,S-L,Cotton Crew Tee,2027-01-15
        ZZ1001,Red,S-L,Cotton Crew Tee,2/1/2027
        ZZ1002,Natural,ONE SIZE,Canvas Tote,46447
        ZZ1003,Black,S-L,Rib Tank,2026-10-01
        ZZ1004,Black,S-L,Linen Shirt,Jan 15 2027
    """.trimIndent()

    /** An export that spans several divisions, with the same description used in two of them. */
    val MULTIPLE_DIVISIONS: String = """
        Style,Color,Size Cat.,Description,Division
        ZZ1001,Navy,S-L,Cotton Crew Tee,WOMENS
        ZZ2001,Navy,S-L,Cotton Crew Tee,MENS
        ZZ3001,Navy,2-4-6,Kids Jogger,KIDS
    """.trimIndent()

    /** The canonical header below a three-row title band, as some N41 report templates print it. */
    val HEADER_BELOW_THREE_TITLE_ROWS: String = """
        Acme Apparel Style List,,
        Printed 11/18/2026,,
        Season SS27,,
        Style,Color,Size Cat.
        ZZ1001,Navy,S-L
    """.trimIndent()

    /** The canonical header below a six-row title band, deeper than the XLSX header search reaches. */
    val HEADER_BELOW_SIX_TITLE_ROWS: String = """
        Acme Apparel Style List,,
        Printed 11/18/2026,,
        Season SS27,,
        Division ALL,,
        Warehouse MAIN,,
        Currency USD,,
        Style,Color,Size Cat.
        ZZ1001,Navy,S-L
    """.trimIndent()

    /** The required columns under the alias names the parser accepts in an XLSX header. */
    val ALIAS_HEADERS: String = """
        Style #,Colour,Size Scale,Wholesale Price,MSRP
        ZZ1001,Navy,S-L,12.50,25.00
    """.trimIndent()

    /** A grid with one quantity column per size instead of a size category. */
    val ONE_COLUMN_PER_SIZE: String = """
        Style,Color,Description,XS,S,M,L,XL,Price1
        ZZ1001,Navy,Cotton Crew Tee,0,2,2,2,0,12.50
    """.trimIndent()

    /** One row per UPC with a single size each and no size category. */
    val UPC_LIST: String = """
        UPC,Style,Color,Size,Description,Price1
        000000000017,ZZ1001,Navy,S,Cotton Crew Tee,12.50
        000000000024,ZZ1001,Navy,M,Cotton Crew Tee,12.50
    """.trimIndent()

    /** A NuORDER-style product export, the layout brands moving from NuORDER may send instead. */
    val NUORDER_EXPORT: String = """
        Style Number,Name,Color,Sizes,Wholesale (USD),Retail (USD),Season,Category
        ZZ1001,Cotton Crew Tee,Navy,S/M/L,12.50,25.00,SS27,Tops
    """.trimIndent()

    /**
     * An export with accented text, to be uploaded encoded as Windows-1252, the default encoding of CSVs saved from
     * Excel on Windows.
     */
    val WINDOWS_1252: String = """
        Style,Color,Size Cat.,Description
        ZZ1001,Crème,S-L,Café Crew Tee
    """.trimIndent()
}
