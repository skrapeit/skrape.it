# Turn a website into a JSON API

A scheduled feed separates collection from delivery. This hosted recipe requires an existing Cloud account to save and deploy.

**Example.** You run a city guide. The local events calendar publishes a web page. Your app
needs an event name, city and date. Extract the calendar once a day and give your
app a private URL that serves the latest successful result.

## Preview the calendar

Open the [public playground](https://cloud.skrape.it/#playground), choose **Upcoming events**
and run the example. No key is required. Each listing on the [sample page](https://cloud.skrape.it/samples/events)
has its own `li` element. Read all three fields inside that element to keep each event together.

| Output field | Selector inside `li` | First value |
| --- | --- | --- |
| `event` | `a` | Design Assembly |
| `city` | `span` | Berlin |
| `date` | `time` | May 03 |

## Save a daily refresh

The following steps require an existing Cloud account. Registration opens soon.

1. Open [Extraction Studio](https://cloud.skrape.it/console#new) and load **Events**.
2. Use `li` for the repeating selector and the three text fields above. Run a preview and check for three rows.
3. Choose a daily refresh. Select **Save & run**, then **Deploy API** after the first successful result.
4. Save the private URL and its read-only key on your server. Only this feed is available through the key.

## Read the result

Set `DEPLOYMENT_ID` from the URL and `FEED_KEY` from the key you saved. Run this from
your server or terminal. Keep the key out of client-side JavaScript and mobile apps.

```sh
curl --fail "https://api.skrape.it/v1/$DEPLOYMENT_ID" \
  -H "Authorization: Bearer $FEED_KEY"
```

Look for `rows`, `updatedAt` and `stale`. The sample’s first row should match this object.

```json
{"event":"Design Assembly","city":"Berlin","date":"May 03"}
```

Reading the endpoint never reloads the calendar. If a refresh fails, show when the last
successful result was collected and mark the data as stale. For a live extraction on
each request, use [the extraction API](https://docs.skrape.it/cloud#extract-rows).

[Feed recovery](https://docs.skrape.it/feeds#recover-from-a-page-change) · [Manage the endpoint](https://docs.skrape.it/ktserve) · [Connect an AI assistant](aidata.md)
