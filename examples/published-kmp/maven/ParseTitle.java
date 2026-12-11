import it.skrape.core.ParserKt;

class ParseTitle {
    public static void main(String[] args) {
        var title = ParserKt.htmlDocument("<title>Maven consumer</title>", "").getTitleText();
        if (!"Maven consumer".equals(title)) {
            throw new AssertionError("Unexpected title: " + title);
        }
    }
}
