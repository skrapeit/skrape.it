import it.skrape.browser.BrowserBackend;
import it.skrape.browser.blood.BloodBrowserBackend;
import java.nio.file.Path;
import java.util.List;

class BloodPreview {
    public static void main(String[] args) {
        BrowserBackend managed = new BloodBrowserBackend();
        BrowserBackend supplied = new BloodBrowserBackend(Path.of("caller-supplied"));
        for (BrowserBackend backend : List.of(managed, supplied)) {
            var capabilities = backend.capabilities(List.of());
            if (!"Blood Browser CDP".equals(capabilities.getBackend()) || capabilities.getProxy().getSocks5()) {
                throw new AssertionError("Unexpected Blood Browser capabilities");
            }
        }
    }
}
