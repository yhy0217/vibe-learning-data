# Which channel answers which question

Neither is primary. Choose per check, and name the one you used in `evidence`.

| Hierarchy (`inspect_screen`)                                                                          | Frame (image)                                                                      |
| ----------------------------------------------------------------------------------------------------- | ---------------------------------------------------------------------------------- |
| geometry — `b` bounds: does this box overlap that one, is the footer the same height before and after | appearance — corner radius, shadow, elevation, colour, contrast                    |
| identity and state — `rid`, `txt`, `enabled`, `selected`, `checked`                                   | **z-order** — which element is drawn _in front_, which bounds cannot tell you      |
| presence or absence in the tree                                                                       | truncation, clipping, overlap that looks wrong                                     |
| exact strings for authoring selectors                                                                 | anything the tree omits — an element with no semantics, a purely visual affordance |

A single check often needs both. "Drawn in front of the footer, overlapping it" splits
cleanly: bounds prove the overlap, the image proves which one is on top. "A rounded,
raised card" is purely visual — the hierarchy has nothing to say about a corner radius.
"The buttons stay at exactly the same height" is purely geometric, and eyeballing that
from two images is the sloppy judgment bounds arithmetic exists to replace.

Where the two disagree, trust the hierarchy for structure and the image for appearance
— and record the disagreement. An element present in the tree but invisible on screen
is a real finding, not noise to resolve away.
