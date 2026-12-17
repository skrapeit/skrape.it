import it.skrape.internal.parser.nodes.Document;
import it.skrape.internal.parser.nodes.Element;
import java.io.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import static java.nio.charset.StandardCharsets.UTF_8;

// Only called by run.py on pinned, reviewed test inputs. Not a general JavaScript sandbox.
final class ScriptProbe {
    static String execute(Document document, Element script) {
        var elements = new ArrayList<Element>();
        var snapshot = new ArrayList<List<Object>>();
        var stack = new ArrayDeque<Element>();
        stack.push(document);
        while (!stack.isEmpty()) {
            Element parent = stack.pop();
            if (parent != document) {
                elements.add(parent);
                snapshot.add(Probe.row(parent.tagName(), parent.attr("id")));
            }
            for (int i = parent.childNodeSize() - 1; i >= 0; i--) {
                if (parent.childNode(i) instanceof Element child) stack.push(child);
            }
        }

        try {
            Process host = new ProcessBuilder("node", "host.mjs").redirectError(ProcessBuilder.Redirect.INHERIT).start();
            try {
                try (var input = host.getOutputStream()) {
                    input.write(Probe.json(Probe.row(script.data(), snapshot)).getBytes(UTF_8));
                }
                if (!host.waitFor(5, TimeUnit.SECONDS) || host.exitValue() != 0) {
                    throw new AssertionError("Fixture script failed");
                }
                StringBuilder markup = new StringBuilder();
                try (var output = host.inputReader(UTF_8)) {
                    for (String line; (line = output.readLine()) != null;) {
                        var args = line.split(" ", -1);
                        if (args[0].equals("write")) {
                            markup.append(decode(args[1]));
                            continue;
                        }
                        var element = elements.get(Integer.parseInt(args[1]));
                        switch (args[0]) {
                            case "attr" -> element.attr(decode(args[2]), decode(args[3]));
                            case "remove" -> element.remove();
                            case "append" -> document.appendChild(element);
                            default -> throw new AssertionError(line);
                        }
                    }
                }
                return markup.toString();
            } finally {
                host.destroyForcibly();
            }
        } catch (IOException | InterruptedException error) {
            throw new AssertionError(error);
        }
    }

    private static String decode(String encoded) {
        return new String(Base64.getDecoder().decode(encoded), UTF_8);
    }
}
