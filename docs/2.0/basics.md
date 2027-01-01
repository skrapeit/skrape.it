# What is web scraping?

Web scraping turns part of a document into a value a program can use. The original
document might come from an HTTP response, a browser or a test. You can develop
the extraction rule on a saved copy before giving it network access.

## What does a program see?

HTML describes elements, their attributes and the text they contain. A parser
arranges those elements in a tree called the Document Object Model (DOM).
A CSS selector describes which elements to read. A selector can match zero, one
or many elements. Decide which counts are valid before you use their values.

| Term | What it controls |
| --- | --- |
| Source | Where the document came from and which base URL resolves relative links |
| Scope | The part of the tree a query can search |
| Selector | The elements inside that scope that match a tag, attribute or relationship |
| Extraction rule | How to turn matches into text, links, numbers or structured rows |
| Assertion | What must be true before you accept the result |

## Example of a selector

In `<article><h1>First light</h1></article>`, `article h1` matches the
heading. Reading its text returns `First light`. A second heading **outside**
the article would not match. A second one **inside** it would give two results.
[Try this example](first-value.md) in Kotlin or a terminal.

## Read your first page

1. **Get the document.** Use a saved response if you have one. For a URL, check
   the status, content type and final URL before reading its body.
2. **Find a stable boundary.** Select the parent that represents one record.
   Read each field inside it. Separate lists can get out of step when a field is missing.
3. **Choose a result shape.** Require exactly one match for an identifier, allow
   an absent optional field and collect repeated items in document order.
4. **Test a change.** Remove a field or duplicate a row in a fixture and check
   what happens. A plausible value from the wrong row is harder to detect than a failed lookup.

## When the page changes after a click

The response body and the current DOM may differ. Inspect the response first.
If the value is already there, use [HTTP](fetch.md). If a script creates it,
reuse a rendered capture or [choose a browser](browser.md). After an action,
wait for a change that identifies the state you need. A container that existed
before the click can satisfy a presence check too early.

## Where to go next

- [Understand the architecture](architecture.md) and choose where to run the extraction.
- [Write a Kotlin selector](dsl.md) or [run a CLI command](../cli/first-job.md).
- [Browse recipes](recipes.md) for complete programs with inputs and expected results.

Use permitted sources, prefer an available data API and keep only the inputs you can safely store.
