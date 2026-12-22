# Architecture Documents

An architecture document goes over the structure of a product area from a backend
perspective and is comprised of five key sections:

- Subject matter experts
  - People that are highly knowledgeable about this product area so that others know who
    to go to with questions.
- Overview
  - A high-level summary of what this product area is and what it's used for.
  - The overview section should be simple enough that it makes sense to a product manager
    and also a new employee that just started a few days ago.
- Schema
  - High-level diagram of the database entities that this product area relies on:
    - Essential database entities that directly support this product area
      - There are generally 2 types of "essential" entities. There are entities that were
        created for that product area and there are entities in other product areas that
        have relationships with the entities that were created for the product area in
        the architecture document. For example, brand orders and order items belong in a
        brand orders architecture document because they were created for that product
        area. Products should also be on the brand orders architecture document since it
        is an entity which relates to brand orders.
      - Include core fields that are the essence of what drives each entity along with
        references to other entities. Please only include what is absolutely necessary
        as it is preferable to have no fields instead of unnecessary ones.
        - These references shouldn't go too many degrees away from the core entities of
          the product area. For example, for brand orders, we should show the
          relationship between order items and products but not the relationship between
          products and physical measurements.
      - Exclude book-keeping fields like id, token, created_at, updated_at, version,
        is_deleted, etc.
      - Write out descriptions for entities when it's not obvious (ex. it is obvious what
        a brand and retailer are but it's not obvious what an order item is)
  - A section for each entity explaining what its purpose is and how it's used for this
    product area.
- Flow walk-through
  - Diagram showing the key flows of this product area from the perspective of the user
    along with explanations of the transitions and how the associated entities are
    affected.
    - Note that the user in this case can mean a brand/retailer or it can mean an
      external system in the case of services like retailers-pos
  - Don't get too granular so don't mention function names but feel free to mention
    APIs or endpoints along with key parts of the system such as any jobs that support
    the flow.
- Key files

  - The important (to be clear, important means that it is relevant for the main flow of
    the product area) files that this product area relies on (not exhaustive):
    - APIs
    - Jobs
    - Tasks
    - Services
  - Brief summary of each file explaining its purpose. Combine similar files together
    and include a single summary for all of them.
  - This should be flat list rather than a hierarchical one
  - Include the file name without any direct links to any files as moving files would
    break links and searching by name is easy.

- Caveats and considerations
  - Caveats, gotchas, and considerations that would surprise someone that's not
    familiar with this product area.

## Instructions

1. Create an **architecture** directory in the backend repo inside the package where
   the main part of this product area resides.
   - This will typically reside beside the main API of this product area.
2. Copy [this template][architecture-template-url] into the new **architecture**
   directory and update the content using [markdown][markdown-url].
   - The file should be named **\<ProductArea\>Architecture.md** (Eg. **BrandOrderArchitecture.md**).
3. Use [Graphviz][graphviz-url] for diagrams as this makes it easy to update diagrams
   and review changes. It also allows us to standardize the tooling and make it easier
   for others to enhance.
   1. Create a **resources** directory inside the **architecture** directory
   2. Copy the [schema template][schema-template-url] file into the resources folder
   3. Fill out the schema according to the guidelines earlier
   4. Call `dot -Tsvg <insert schema filename here>.dot -o <insert schema filename
here>.svg` in your resources folder to generate the schema SVG
   5. Copy the [flow template][flow-template-url] into the resources folder
   6. Write out the list of user actions for the flow that most users go through for a
      code area
   7. Transcribe the user actions into the flow DOT file with a brief description of
      each action
   8. Call `dot -Tsvg <insert flow filename here>.dot -o <insert flow filename
here>.svg` in your resources folder to generate the flow SVG

## Diagramming Tips

- You can use [Edotor][edotor-url] to have a web-based interactive editor for your DOT
  files
- You can use the [Graphviz Interactive Preview][graphviz-interactive-preview-url]
  extension for VS Code to have an easy way to preview your DOT files right in VS
  Code.

## Rendered Schema Template

![Schema][schema-svg-url]

## Rendered Flow Template

![Flow][flow-svg-url]

[architecture-template-url]: architecture-template.md
[graphviz-url]: https://graphviz.org/
[markdown-url]: https://www.markdownguide.org/cheat-sheet/
[schema-template-url]: schema.dot
[flow-template-url]: flow.dot
[edotor-url]: https://edotor.net/
[graphviz-interactive-preview-url]: https://marketplace.visualstudio.com/items?itemName=tintinweb.graphviz-interactive-preview
[flow-svg-url]: flow.svg
[schema-svg-url]: schema.svg
