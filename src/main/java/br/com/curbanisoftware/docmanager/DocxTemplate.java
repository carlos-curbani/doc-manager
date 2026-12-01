package br.com.curbanisoftware.docmanager;

import org.apache.poi.openxml4j.exceptions.InvalidFormatException;
import org.apache.poi.openxml4j.opc.OPCPackage;
import org.apache.poi.openxml4j.opc.PackagePart;
import org.apache.poi.ooxml.util.DocumentHelper;
import org.apache.poi.util.XMLHelper;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.SAXException;

import javax.xml.XMLConstants;
import javax.xml.transform.TransformerException;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

final class DocxTemplate {
    private static final String WORD_NS = "http://schemas.openxmlformats.org/wordprocessingml/2006/main";
    private static final String STRICT_WORD_NS = "http://purl.oclc.org/ooxml/wordprocessingml/main";
    private static final String MIME_PREFIX = "application/vnd.openxmlformats-officedocument.wordprocessingml.";
    private static final String MAIN = MIME_PREFIX + "document.main+xml";
    private static final Set<String> EDITABLE_PARTS = Set.of(MAIN, MIME_PREFIX + "header+xml", MIME_PREFIX + "footer+xml");
    private static final Set<String> OTHER_PARTS = Set.of(
            MIME_PREFIX + "footnotes+xml", MIME_PREFIX + "endnotes+xml", MIME_PREFIX + "comments+xml");
    private static final Set<String> TEXT_BOUNDARIES = Set.of("p", "br", "cr", "tab", "ptab", "drawing", "pict",
            "object", "sym", "noBreakHyphen", "softHyphen", "fldChar", "instrText", "del", "moveFrom");
    private static final Pattern INLINE_SPACING = Pattern.compile("[\n\t]");

    private record Span(Element element, int start, int end) {}

    static DocumentBatch.Template read(byte[] contents) throws IOException {
        try (var packageFile = open(contents)) {
            List<Markers.Match> editable = new ArrayList<>();
            List<Markers.Match> outside = new ArrayList<>();
            for (PackagePart part : packageFile.getParts()) {
                String type = part.getContentType();
                if (EDITABLE_PARTS.contains(type)) {
                    editable.addAll(processPart(part, null));
                } else if (OTHER_PARTS.contains(type)) {
                    outside.addAll(processPart(part, null));
                }
            }
            return new DocumentBatch.Template(contents, ".docx", List.copyOf(editable), List.copyOf(outside));
        } catch (SAXException | InvalidFormatException | TransformerException | RuntimeException | IOException error) {
            throw new IOException("Não foi possível abrir o modelo .docx. Confira se é um arquivo Word sem senha.", error);
        }
    }

    static void fill(byte[] contents, ExcelRows.Entry entry, OutputStream output) throws IOException {
        try (var packageFile = open(contents)) {
            for (PackagePart part : packageFile.getParts()) {
                if (EDITABLE_PARTS.contains(part.getContentType())) {
                    processPart(part, entry);
                }
            }
            packageFile.save(output);
        } catch (SAXException | InvalidFormatException | TransformerException error) {
            throw new IOException("Não foi possível editar o modelo .docx.", error);
        }
    }

    private static OPCPackage open(byte[] contents) throws InvalidFormatException, IOException {
        var packageFile = OPCPackage.open(new ByteArrayInputStream(contents));
        if (packageFile.getPartsByContentType(MAIN).size() != 1) {
            packageFile.close();
            throw new IOException("O arquivo não contém um documento Word válido.");
        }
        return packageFile;
    }

    private static List<Markers.Match> processPart(PackagePart part, ExcelRows.Entry entry)
            throws IOException, SAXException, TransformerException {
        org.w3c.dom.Document xml;
        try (var input = part.getInputStream()) {
            xml = DocumentHelper.readDocument(input);
        }
        String namespace = xml.getDocumentElement().getNamespaceURI();
        if (!WORD_NS.equals(namespace) && !STRICT_WORD_NS.equals(namespace)) {
            throw new IOException("Formato XML do Word não reconhecido.");
        }
        var paragraphs = xml.getElementsByTagNameNS(namespace, "p");
        List<Markers.Match> partMatches = new ArrayList<>();
        for (int index = 0; index < paragraphs.getLength(); index++) {
            var text = new StringBuilder();
            List<Span> spans = new ArrayList<>();
            collectText(paragraphs.item(index), namespace, text, spans);
            var matches = Markers.findIn(text.toString());
            partMatches.addAll(matches);
            if (entry != null) {
                for (var match : matches.reversed()) {
                    replace(spans, match, DocumentBatch.wordValue(entry.value(match.key())));
                }
            }
        }
        if (entry != null && !partMatches.isEmpty()) {
            try (var output = part.getOutputStream()) {
                XMLHelper.newTransformer().transform(new DOMSource(xml), new StreamResult(output));
            }
        }
        return partMatches;
    }

    private static void collectText(Node parent, String namespace, StringBuilder text, List<Span> spans) {
        for (Node node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (!(node instanceof Element element)) {
                continue;
            }
            boolean wordElement = namespace.equals(element.getNamespaceURI());
            if (wordElement && "t".equals(element.getLocalName())) {
                int start = text.length();
                text.append(element.getTextContent());
                if (start < text.length()) {
                    spans.add(new Span(element, start, text.length()));
                }
            } else if (wordElement && TEXT_BOUNDARIES.contains(element.getLocalName())) {
                text.append('\n');
            } else {
                collectText(element, namespace, text, spans);
            }
        }
    }

    private static void replace(List<Span> spans, Markers.Match match, String value) {
        int startIndex = 0;
        while (spans.get(startIndex).end() <= match.start()) {
            startIndex++;
        }
        int endIndex = startIndex;
        while (spans.get(endIndex).end() < match.end()) {
            endIndex++;
        }
        Span first = spans.get(startIndex);
        Span last = spans.get(endIndex);
        String before = first.element().getTextContent().substring(0, match.start() - first.start());
        String after = last.element().getTextContent().substring(match.end() - last.start());
        // The replacement stays in the starting Word run and inherits its formatting.
        setRunText(first.element(), before + value + (first == last ? after : ""));
        for (int index = startIndex + 1; index < endIndex; index++) {
            spans.get(index).element().setTextContent("");
        }
        if (first != last) {
            setText(last.element(), after);
        }
    }

    private static void setRunText(Element first, String text) {
        var spacing = INLINE_SPACING.matcher(text);
        if (!spacing.find()) {
            setText(first, text);
            return;
        }
        setText(first, text.substring(0, spacing.start()));
        Node following = first.getNextSibling();
        int start;
        do {
            addRunElement(first, following, spacing.group().equals("\n") ? "br" : "tab");
            start = spacing.end();
            boolean more = spacing.find();
            int end = more ? spacing.start() : text.length();
            if (end > start) {
                setText(addRunElement(first, following, "t"), text.substring(start, end));
            }
            if (!more) {
                return;
            }
        } while (true);
    }

    private static Element addRunElement(Element first, Node following, String localName) {
        String prefix = first.getPrefix();
        String qualified = prefix == null ? localName : prefix + ":" + localName;
        var element = first.getOwnerDocument().createElementNS(first.getNamespaceURI(), qualified);
        first.getParentNode().insertBefore(element, following);
        return element;
    }

    private static void setText(Element element, String text) {
        element.setTextContent(text);
        if (!text.equals(text.strip())) {
            element.setAttributeNS(XMLConstants.XML_NS_URI, "xml:space", "preserve");
        }
    }
}
