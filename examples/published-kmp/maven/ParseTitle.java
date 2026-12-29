import it.skrape.core.PageMetadataKt;
import it.skrape.core.ParserKt;

class ParseTitle {
    public static void main(String[] args) {
        var page = ParserKt.htmlDocument("<title>Maven consumer</title>", "");
        var title = page.getTitleText();
        if (!"Maven consumer".equals(title)) {
            throw new AssertionError("Unexpected title: " + title);
        }
        var preview = PageMetadataKt.getPageMetadata().invoke(page);
        if (!title.equals(preview.getTitle())) {
            throw new AssertionError("Mismatched preview title");
        }
    }
}
