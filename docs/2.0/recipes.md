# Web scraping recipes

Each recipe applies one technique to a concrete example. Choose by the task
you want to solve, then substitute your own page and fields.

For a first run without a website, [extract one value](first-value.md).
For a complete local job, [compare four saved pages](../cli/compare.md).

[New to scraping?](basics.md) · [How it works](architecture.md) · [Install the release candidate](install.md)

## Read a website

| Build | What you’ll learn |
| --- | --- |
| [A Hacker News reading list](README.md) | Fetch five headlines and resolve links. Run live or on a saved page. |
| [Tomorrow’s cinema schedule](recipes/javascript.md) | Click a button, wait for JavaScript and skip sold-out shows. |
| [A price alert](recipes/prices.md) | Compare two prices for the same item and detect a threshold crossing. |
| [A job aggregator](recipes/jobs.md) | Combine postings from different page layouts and remove duplicate links. |

## Work across clients

| Build | What you’ll learn |
| --- | --- |
| [Read the same offer in Kotlin, CLI and MCP](clients.md) | Compare selector scope, match counts and output types on one saved page. |
| [Compare four shops](../cli/compare.md) | Run a checked-in job, investigate a conflicting value and replay the evidence. |
| [Choose a variant with domBrowser](../cli/browser.md#try-a-scripted-shop-offline) | Run an action plan and verify the resulting row. |
| [Control two pages from one terminal](../cli/sessions.md#start-a-shell) | Choose actions per page without sharing state. |

## Use the data

| Build | What you’ll learn |
| --- | --- |
| [A private JSON API (Cloud)](recipes/feedapi.md) | Publish an event calendar that refreshes on a schedule. |
| [A source for an AI assistant (Cloud)](recipes/aidata.md) | Give an agent a read-only feed and check when the data was refreshed. |
| [An Android and iOS scraper](recipes/mobile.md) | Share one extractor and use each device’s browser. |
| [A test for an HTML response](recipes/webtests.md) | Check what users see in Ktor and Spring MockMvc. |

The Kotlin examples use [the release candidate](install.md). You can run the local examples
without an account. The hosted recipes explain which steps require [Cloud access](https://docs.skrape.it/cloud).
