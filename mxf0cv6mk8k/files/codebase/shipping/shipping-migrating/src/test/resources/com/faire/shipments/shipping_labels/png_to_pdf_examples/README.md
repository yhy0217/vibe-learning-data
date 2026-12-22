# PNG-to-PDF label converter examples

**All inputs are synthetic, not real EasyPost labels.** Each is drawn by a scratch probe: solid black border, red
square in the top-left corner (so rotation is visible), "TOP" arrow, green circle, blue rectangle, bars and address
text (so placement is visible). The text on each says "SYNTHETIC - NOT A REAL LABEL".

Output came from the real `RealShippingLabelPdfConverter.convertLabelUrlsToPdf` (PNG decode, flatten, PDF page, then
`ShippingLabelPdfLayoutBuilder.layout`), with the download faked. The probe was a scratch unit test and is not part of
the repo.

Every `.pdf` named in the table is the converter output. Two-up cases with one input use the same PNG under two
different URLs.

The PNG-to-PDF step ignores dpi. The page is always 288 pt (4 in) wide, and its height follows the pixel aspect ratio.

| Case | Input                                                     | Params                    | Output page                    | Files                                   |
| ---- | --------------------------------------------------------- | ------------------------- | ------------------------------ | --------------------------------------- |
| 1a   | 4x6 PNG, 812x1218 px, 203 dpi                             | `LETTER`                  | 612x792 pt (8.5x11 in), 1 page | `png-4x6-203dpi-letter-oneup`           |
| 1b   | same PNG twice                                            | `LETTER` + `TWO_PER_PAGE` | 612x792 pt, 1 page             | `png-4x6-203dpi-letter-two-per-page`    |
| 1c   | 4x6 PNG, 812x1218 px                                      | omit / `STANDARD`         | 288x432 pt (4x6 in), 1 page    | `png-4x6-203dpi-standard`               |
| 2a   | 4x7 PNG, 812x1421 px, 203 dpi                             | `LETTER`                  | 612x792 pt, 1 page             | `png-4x7-203dpi-letter-oneup`           |
| 2b   | same PNG twice                                            | `LETTER` + `TWO_PER_PAGE` | 612x792 pt, 1 page             | `png-4x7-203dpi-letter-two-per-page`    |
| 2c   | 4x7 PNG, 812x1421 px                                      | omit / `STANDARD`         | 288x504 pt (4x7 in), 1 page    | `png-4x7-203dpi-standard`               |
| 3    | 4x7 PNG, 1200x2100 px, 300 dpi                            | `LETTER`                  | 612x792 pt, 1 page             | `png-4x7-300dpi-letter-oneup`           |
| 4    | one 4x6 PNG (812x1218) + one 4x6 PDF (288x432 pt, vector) | `LETTER` + `TWO_PER_PAGE` | 612x792 pt, 1 page             | `mixed-png-pdf-4x6-letter-two-per-page` |
| 5a   | transparent (ARGB) 4x6 PNG, 812x1218 px                   | omit / `STANDARD`         | 288x432 pt, 1 page             | `png-4x6-transparent-standard`          |
| 5b   | same transparent PNG                                      | `LETTER`                  | 612x792 pt, 1 page             | `png-4x6-transparent-letter-oneup`      |

Inputs: `png-4x6-203dpi-input.png`, `png-4x7-203dpi-input.png`, `png-4x7-300dpi-input.png`,
`png-4x6-transparent-input.png`, `mixed-pdf-4x6-input.pdf` (the PDF half of case 4; the PNG half is
`png-4x6-203dpi-input.png`).

## Placement

- One-up: the label is rotated -90 (original top faces right) with its lower-left at (78, 454.5). A 4x6 label occupies
  432x288 pt. A 4x7 label occupies 504x288 pt, so it reaches x=582.
- Two-up: lower-left at (0, 504) and (0, 180), flush left, with a 36 pt gap.
- Standard: the converted PDF is returned as is.

## Observations

- Case 5: the converter flattens transparent areas onto white. In the render the transparent background and margins are
  white, and the 50% blue box is light blue. The raw RGB under the transparent pixels is black, so a naive flatten would
  have shown black.
- A 4x7 PNG keeps its aspect ratio (standard page 288x504, 7x4 in landscape on letter). It is not squashed to 4x6.
- Two-up labels touch the top and left page edges (zero margin). This is the existing layout geometry, not PNG-specific.
