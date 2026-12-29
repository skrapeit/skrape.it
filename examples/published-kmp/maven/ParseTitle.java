import it.skrape.core.JsonLdKt;
import it.skrape.core.PageMetadataKt;
import it.skrape.core.ParserKt;

class ParseTitle {
    public static void main(String[] args) {
        var page = ParserKt.htmlDocument(
                "<title>Maven consumer</title><script type='application/ld+json'>{}</script>", "");
        var title = page.getTitleText();
        if (!"Maven consumer".equals(title)) {
            throw new AssertionError("Unexpected title: " + title);
        }
        var preview = PageMetadataKt.getPageMetadata().invoke(page);
        if (!title.equals(preview.getTitle())) {
            throw new AssertionError("Mismatched preview title");
        }
        var block = JsonLdKt.getJsonLdBlocks().invoke(page).get(0);
        if (block.getScriptIndex() != 0 || !"{}".equals(block.getRaw())) {
            throw new AssertionError("Unexpected JSON-LD script");
        }
    }
}
