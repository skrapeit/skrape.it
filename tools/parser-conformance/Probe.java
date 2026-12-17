import it.skrape.internal.parser.nodes.*;
import it.skrape.internal.parser.*;
import java.util.*;
import java.io.*;
import java.lang.reflect.*;
import java.nio.charset.StandardCharsets;

// Same source for all three class paths. Preserve the Java UTF-16 units, even isolated surrogates.
public class Probe {
    static Field field(Class<?> owner, String name) {
        try {
            var f=owner.getDeclaredField(name);
            f.setAccessible(true);
            return f;
        } catch (ReflectiveOperationException e) { throw new ExceptionInInitializerError(e); }
    }
    static final Field last=field(Tokeniser.class,"lastStartTag");
    static final Field chars=field(Token.Character.class,"data");
    static final Field doctypeName=field(Token.Doctype.class,"name");
    static final Field pub=field(Token.Doctype.class,"publicIdentifier");
    static final Field sys=field(Token.Doctype.class,"systemIdentifier");
    static final Method init=Arrays.stream(HtmlTreeBuilder.class.getMethods())
        .filter(m->m.getName().equals("initialiseParse") && m.getParameterCount()==3)
        .findFirst().orElseThrow();

    static String decode(String hex) {
        if(hex.equals("-"))return null;
        if(hex.length()%4!=0) throw new IllegalArgumentException("wire format");
        StringBuilder s=new StringBuilder(hex.length()/4);
        for(int i=0;i<hex.length();i+=4) s.append((char)Integer.parseInt(hex,i,i+4,16));
        return s.toString();
    }

    static String json(Object x) {
        if (x==null || x instanceof Boolean || x instanceof Number) return String.valueOf(x);
        if (x instanceof Iterable<?> list) {
            StringJoiner out=new StringJoiner(",","[","]");
            for (var item:list) out.add(json(item));
            return out.toString();
        }
        String s=(String)x;
        StringBuilder out=new StringBuilder("\"");
        for (int i=0;i<s.length();i++) {
            char c=s.charAt(i);
            if(c<' '||c>126||c=='"'||c=='\\')out.append("\\u").append(HexFormat.of().toHexDigits(c));
            else out.append(c);
        }
        return out.append('"').toString();
    }
    static List<Object> row(Object... args){return Arrays.asList(args);}
    static final Method namespace=Arrays.stream(Attribute.class.getMethods())
        .filter(m->m.getName().equals("getNamespaceUri")).findFirst().orElse(null);
    static List<Object> attrs(Attributes attributes) {
        List<Object> list=new ArrayList<>();
        if (attributes!=null) for (Attribute a:attributes) {
            try {
                String uri=namespace==null?null:(String)namespace.invoke(a);
                if (uri==null) list.add(row(a.getKey(),a.getValue()));
                else list.add(row(a.getKey(),a.getValue(),uri,piField(a,"getLocalName")));
            } catch(ReflectiveOperationException e) {throw new AssertionError(e);}
        }
        return list;
    }
    static String id(Token token,Field f)throws Exception {
        var data=(TokenData)f.get(token);
        return data.hasData()?data.value():null;
    }
    // Older parser builds have no processing instruction class. Read only the new token's own fields.
    static String piField(Object item,String property) {
        try { return (String)item.getClass().getMethod(property).invoke(item); }
        catch(ReflectiveOperationException e) { throw new AssertionError(e); }
    }

    static List<Object> tokenize(HtmlTreeBuilder b,Parser p,String src,String state,String prior)throws Exception {
        init.invoke(b,init.getParameterTypes()[0]==String.class ? (Object)src : new StringReader(src),"",p);
        Tokeniser t=b.getTokeniser();
        t.transition(TokeniserState.valueOf(state));
        if(prior!=null)last.set(t,prior);
        List<Object> result=new ArrayList<>();
        try {
            for(int i=0;i<8192;i++) {
                Token tok=t.read();
                if (tok.isEOF())return result;
                if(tok.isCharacter())result.add(row("Character",id(tok,chars)));
                else if(tok.isStartTag()){
                    var tag=tok.asStartTag();
                    result.add(row("StartTag",tag.name(),attrs(tag.getAttributes()),tag.getSelfClosing()));
                } else if(tok.isEndTag())result.add(row("EndTag",tok.asEndTag().name()));
                else if(tok.getType().name().equals("ProcessingInstruction"))
                    result.add(row("ProcessingInstruction",piField(tok,"getTarget"),piField(tok,"getData")));
                else if(tok.isComment())result.add(row("Comment",tok.asComment().getData()));
                else if(tok.isDoctype())result.add(row("DOCTYPE",id(tok,doctypeName),id(tok,pub),id(tok,sys),!tok.asDoctype().getForceQuirks()));
                else result.add(row("Other",tok.getType().name(),tok.toString()));
                tok.reset();
            }
            throw new IllegalStateException("token limit");
        } finally {b.completeParse();}
    }
    static void walk(List<Object> out,Node node,int depth) {
        if(depth>1024 || out.size()>30000)throw new IllegalStateException("tree limit");
        if(node instanceof Element el) {
            out.add(row("element",depth,el.tagName(),el.getTag().getNamespace(),attrs(el.attributes())));
            for(var n:el.childNodes()) walk(out,n,depth+1);
            // Older parsers have ordinary Elements. Never infer a fragment from the tag name.
            if(el.getClass().getSimpleName().equals("TemplateElement")) {
                try {
                    Node fragment=(Node)el.getClass().getMethod("getContent").invoke(el);
                    if(!fragment.nodeName().equals("#document-fragment") || fragment.parentNode()!=null ||
                        el.childNodeSize()!=0 || fragment.getClass().getMethod("getHost").invoke(fragment)!=el)
                        throw new AssertionError("Invalid template fragment");
                    out.add(row("content",depth+1));
                    for (Node child:fragment.childNodes()) {
                        if(child.parentNode()!=fragment) throw new AssertionError("Wrong fragment parent");
                        walk(out,child,depth+2);
                    }
                } catch(ReflectiveOperationException e) { throw new AssertionError(e); }
            }
        } else if(node instanceof TextNode t) out.add(row(node instanceof CDataNode?"cdata":"text",depth,t.getWholeText()));
        else if(node instanceof DataNode t) out.add(row("data",depth,t.getWholeData()));
        else if(node.getClass().getSimpleName().equals("ProcessingInstruction"))
            out.add(row("pi",depth,piField(node,"getTarget"),piField(node,"getData")));
        else if(node instanceof Comment c) out.add(row("comment",depth,c.getData()));
        else if(node instanceof DocumentType dt) out.add(row("doctype",depth,dt.name(),dt.publicId(),dt.systemId()));
        else out.add(row("other",depth,node.getClass().getName(),node.outerHtml()));
    }
    static List<Object> parse(Parser p,String src,String context){
        List<Object> result=new ArrayList<>();
        List<Node> nodes;
        if(context==null)nodes=p.parseInput(src,"").childNodes();
        else {
            var name=context.split(" ",2);
            String ns=name.length==1?Parser.NAMESPACE_HTML:switch(name[0]){
                case "math"->Parser.NAMESPACE_MATHML;
                case "svg"->Parser.NAMESPACE_SVG;
                default->throw new IllegalArgumentException("bad context");
            };
            var ctx=new Element(new Tag(name[name.length-1],ns),"");
            nodes=p.parseFragmentInput(src,ctx,"");
        }
        for(var node:nodes)walk(result,node,0);
        return result;
    }

    static List<Object> probe(String[] f,String mode)throws Exception {
        String src=decode(f[3]),aux=decode(f[2]);
        var b=new HtmlTreeBuilder();
        var p=new Parser(b);
        p.setScriptingEnabled(mode.startsWith("enabled"));
        if (mode.equals("enabled-host")) p.setScriptHandler(ScriptProbe::execute);
        if (mode.endsWith("candidate")) p.setErrorLimit(10000);
        var output=f[0].equals("tree")?parse(p,src,aux):tokenize(b,p,src,f[1],aux);
        List<Object> errors=null;
        if(mode.endsWith("candidate")) {
            errors=new ArrayList<>();
            for(var e:(Iterable<?>)Parser.class.getMethod("getErrors").invoke(p)) {
                var cls=e.getClass();
                errors.add(row(cls.getMethod("getCode").invoke(e), cls.getMethod("getLine").invoke(e),
                    cls.getMethod("getColumn").invoke(e),cls.getMethod("getEndLine").invoke(e),
                    cls.getMethod("getEndColumn").invoke(e)));
            }
        }
        return row("OK",output,errors);
    }
    public static void main(String[] args)throws Exception {
        String tracking=args.length==0?"":args[0];
        var in=new BufferedReader(new InputStreamReader(System.in,StandardCharsets.US_ASCII));
        for(String line;(line=in.readLine())!=null;) {
            try {
                System.out.println(json(probe(line.split("\t",-1),tracking)));
            } catch (Exception | StackOverflowError | AssertionError e) {
                Throwable t=e instanceof InvocationTargetException ? e.getCause():e;
                System.out.println(json(row("EXCEPTION",t.toString(),t.getStackTrace().length==0?"":t.getStackTrace()[0].toString())));
            }
        }
    }
}
