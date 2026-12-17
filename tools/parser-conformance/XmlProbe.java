import it.skrape.internal.parser.nodes.XmlInfoset;
import java.io.*;
import java.util.List;

// Separate sink for XML consumers. Never used by the HTML conformance run.
public class XmlProbe {
    @SuppressWarnings("unchecked")
    public static void main(String[] args) throws Exception {
        var input=new BufferedReader(new InputStreamReader(System.in));
        var adapter=XmlInfoset.INSTANCE;
        for(String line;(line=input.readLine())!=null;) {
            var response=Probe.probe(line.split("\t",-1),"");
            for(var item:(List<List<Object>>)response.get(1)){
                switch((String)item.get(0)) {
                    case "Comment" -> item.set(1,adapter.comment((String)item.get(1)));
                    case "Character" -> item.set(1,adapter.text((String)item.get(1)));
                    case "StartTag" -> {
                        for(var attr:(List<List<Object>>)item.get(2))
                            attr.set(1,adapter.text((String)attr.get(1)));
                    }
                }
            }
            System.out.println(Probe.json(response));
        }
    }
}
