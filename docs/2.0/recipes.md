# Web scraping recipes

Start with the result you want. Each recipe shows the input, the extraction and a way to check the output.

[New to scraping?](basics.md) · [How it works](architecture.md) · [Install the release candidate](install.md)

## Read a website

| Build | What you’ll learn |
| --- | --- |
| [A Hacker News reading list](README.md) | Fetch five headlines and resolve links. Run live or on a saved page. |
| [Tomorrow’s cinema schedule](recipes/javascript.md) | Click a button, wait for JavaScript and skip sold-out shows. |
| [A price alert](recipes/prices.md) | Compare two prices for the same item and detect a threshold crossing. |
| [A job aggregator](recipes/jobs.md) | Combine postings from different page layouts and remove duplicate links. |

## Use the data

| Build | What you’ll learn |
| --- | --- |
| [A private JSON API](recipes/feedapi.md) | Publish an event calendar that refreshes on a schedule. |
| [A source for an AI assistant](recipes/aidata.md) | Give an agent a read-only feed and check when the data was refreshed. |
| [An Android and iOS scraper](recipes/mobile.md) | Share one extractor and use each device’s browser. |
| [A test for an HTML response](recipes/webtests.md) | Check what users see in Ktor and Spring MockMvc. |

The Kotlin examples use [the release candidate](install.md). You can run the local examples
without an account. The hosted recipes explain which steps require [Cloud access](https://docs.skrape.it/cloud).
