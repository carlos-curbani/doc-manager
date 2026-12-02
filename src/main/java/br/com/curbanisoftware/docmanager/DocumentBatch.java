package br.com.curbanisoftware.docmanager;

import org.apache.poi.hwpf.HWPFDocument;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

final class DocumentBatch {
    private static final Pattern INVALID_FILENAME = Pattern.compile("[\\x00-\\x1f<>:\"/\\\\|?*]+");
    private static final Pattern RESERVED_FILENAME = Pattern.compile(
            "(?:CON|PRN|AUX|NUL|COM[1-9¹²³]|LPT[1-9¹²³]|CONIN\\$|CONOUT\\$)(?: *\\..*)?",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern TRAILING_FILENAME = Pattern.compile("[ .]+$");
    private static final Pattern INVALID_WORD_TEXT = Pattern.compile("[\\x00-\\x08\\x0c\\x0e-\\x1f\\ufffe\\uffff]");
    private static final int MAX_STEM_LENGTH = 220;

    enum Format {
        WORD("Word"), PDF("PDF");

        private final String label;

        Format(String label) {
            this.label = label;
        }

        String extension(String wordExtension) {
            return this == PDF ? ".pdf" : wordExtension;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    record Request(Path workbook, Path template, Path output, String filenamePattern, Format format,
                   Selection selection) {
        Request(Path workbook, Path template, Path output, String filenamePattern, Format format) {
            this(workbook, template, output, filenamePattern, format, null);
        }
    }

    record Selection(ExcelRows.Sheet sheet, Template template, Set<Integer> lines) {
        Selection {
            lines = Set.copyOf(lines);
        }
    }
    record RowFailure(int line, String reason) {}
    record Result(int written, List<RowFailure> failures) {}
    record Template(byte[] contents, String extension, List<Markers.Match> body, List<Markers.Match> outside) {}

    record Filename(String pattern, List<Markers.Match> matches) {
        private static final Pattern EXTENSION = Pattern.compile("(?i)\\.(docx?|pdf)$");

        static Filename parse(String text) {
            String trimmed = text.strip();
            String pattern = trimmed.substring(0, endOfStem(trimmed));
            return new Filename(pattern, Markers.findIn(pattern));
        }

        static int endOfStem(String pattern) {
            var extension = EXTENSION.matcher(pattern);
            return extension.find() ? extension.start() : pattern.length();
        }

        String problem(ExcelRows.Sheet sheet) {
            if (pattern.isBlank()) {
                return "Informe um padrão para o nome dos arquivos.";
            }
            if (sheet != null) {
                var keys = sheet.headers().stream().map(ExcelRows.Header::key).collect(Collectors.toSet());
                var missing = matches.stream().filter(match -> !keys.contains(match.key()))
                        .map(Markers.Match::text).distinct().toList();
                if (!missing.isEmpty()) {
                    return "Variáveis sem cabeçalho no padrão de nome. " + VariableCheck.shown(missing);
                }
            }
            return null;
        }

        String stemFor(ExcelRows.Entry entry) {
            var name = new StringBuilder(pattern);
            for (var match : matches.reversed()) {
                name.replace(match.start(), match.end(), entry.value(match.key()));
            }
            return cleanFilename(name.toString(), entry.line());
        }
    }

    Result generate(Request request, BiConsumer<Integer, Integer> progress) throws IOException {
        if (!Files.isDirectory(request.output())) {
            throw new IOException("Selecione uma pasta de destino existente.");
        }
        var sheet = readSheet(request.workbook());
        String dataProblem = sheet.dataProblem();
        if (dataProblem != null) {
            throw new IOException(dataProblem);
        }
        var template = readTemplate(request.template());
        var entries = selectedEntries(sheet, template, request.selection());
        var filename = Filename.parse(request.filenamePattern());
        String templateProblem = VariableCheck.templateProblem(VariableCheck.compare(sheet, template));
        if (templateProblem != null) {
            throw new IOException(templateProblem);
        }
        String filenameProblem = filename.problem(sheet);
        if (filenameProblem != null) {
            throw new IOException(filenameProblem);
        }

        List<RowFailure> failures = new ArrayList<>();
        Map<String, Integer> nextSuffix = new HashMap<>();
        int written = 0;
        Path converter = request.format() == Format.PDF ? PdfExporter.executable() : null;
        String outputExtension = request.format().extension(template.extension());
        int groupSize = converter == null ? 1 : PdfExporter.BATCH_SIZE;
        int total = entries.size();
        progress.accept(0, total);
        Path work = Files.createTempDirectory(request.output(), ".doc-manager-").toAbsolutePath();
        try {
            for (int start = 0; start < total; start += groupSize) {
                int end = Math.min(start + groupSize, total);
                Map<ExcelRows.Entry, Path> documents = new LinkedHashMap<>();
                for (var entry : entries.subList(start, end)) {
                    Path doc = work.resolve("linha-" + entry.line() + template.extension());
                    try {
                        fillDocument(template, entry, doc);
                        documents.put(entry, doc);
                    } catch (IOException | RuntimeException error) {
                        failures.add(failure(entry.line(), "Não foi possível preencher o modelo com os valores desta linha.", error));
                    }
                }
                if (converter != null && !documents.isEmpty()) {
                    try {
                        PdfExporter.convert(converter, work, documents.values());
                    } catch (IOException error) {
                        log("Falha no conversor PDF", error);
                    }
                }
                for (var document : documents.entrySet()) {
                    var entry = document.getKey();
                    Path doc = document.getValue();
                    Path staged = doc;
                    try {
                        if (converter != null) {
                            staged = PdfExporter.result(doc);
                        }
                        publish(staged, request.output(), filename.stemFor(entry), outputExtension, nextSuffix);
                        written++;
                    } catch (IOException | RuntimeException error) {
                        String reason = converter != null && staged.equals(doc)
                                ? "Não foi possível converter o documento para PDF."
                                : "Não foi possível gravar o arquivo. Verifique a pasta e o nome.";
                        failures.add(failure(entry.line(), reason, error));
                    } finally {
                        removeTemporary(doc);
                        if (!staged.equals(doc)) {
                            removeTemporary(staged);
                        }
                    }
                }
                progress.accept(end, total);
            }
        } finally {
            removeWorkDirectory(work);
        }
        failures.sort(Comparator.comparingInt(RowFailure::line));
        return new Result(written, List.copyOf(failures));
    }

    private static List<ExcelRows.Entry> selectedEntries(ExcelRows.Sheet sheet, Template template, Selection selection)
            throws IOException {
        if (selection == null) {
            return sheet.entries();
        }
        if (!sheet.equals(selection.sheet()) || !template.extension().equals(selection.template().extension())
                || !Arrays.equals(template.contents(), selection.template().contents())) {
            throw new IOException("A planilha ou o modelo mudou. Use Atualizar na aba Configuração e confira o lote.");
        }
        var entries = sheet.entries().stream().filter(entry -> selection.lines().contains(entry.line())).toList();
        if (entries.size() != selection.lines().size()) {
            throw new IOException("A seleção mudou. Confira as linhas marcadas na prévia.");
        }
        if (entries.isEmpty()) {
            throw new IOException("Marque pelo menos uma linha na prévia para gerar.");
        }
        return entries;
    }

    static Map<Integer, String> plannedNames(List<ExcelRows.Entry> entries, Filename filename, String extension,
                                             Path output, Set<Integer> selected) throws IOException {
        Set<String> used = new HashSet<>();
        if (output != null && Files.isDirectory(output)) {
            try (var files = Files.list(output)) {
                files.map(file -> nameKey(file.getFileName().toString())).forEach(used::add);
            }
        }
        Map<String, Integer> nextSuffix = new HashMap<>();
        Map<Integer, String> names = new HashMap<>();
        for (var entry : entries) {
            String stem = filename.stemFor(entry);
            String key = nameKey(stem);
            int suffix = nextSuffix.getOrDefault(key, 1);
            String name = numberedFilename(stem, extension, suffix);
            while (used.contains(nameKey(name))) {
                name = numberedFilename(stem, extension, ++suffix);
            }
            names.put(entry.line(), name);
            if (selected.contains(entry.line())) {
                used.add(nameKey(name));
                nextSuffix.put(key, suffix + 1);
            } else {
                nextSuffix.put(key, suffix);
            }
        }
        return names;
    }

    static ExcelRows.Sheet readSheet(Path path) throws IOException {
        requireFile(path, "a planilha (.xls ou .xlsx)", ".xls", ".xlsx");
        return ExcelRows.read(path);
    }

    static Template readTemplate(Path path) throws IOException {
        requireFile(path, "o modelo Word (.doc ou .docx)", ".doc", ".docx");
        byte[] template = Files.readAllBytes(path);
        if (path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".docx")) {
            return DocxTemplate.read(template);
        }
        try (var doc = openWord(template)) {
            var body = doc.getRange();
            var bodyMatches = Markers.findIn(body.text());
            var outside = Markers.findIn(doc.getOverallRange().text().substring(body.getEndOffset()));
            return new Template(template, ".doc", bodyMatches, outside);
        }
    }

    private static void requireFile(Path path, String description, String legacy, String modern) throws IOException {
        if (!Files.isRegularFile(path)) {
            throw new IOException("Selecione " + description + ".");
        }
        String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
        if (!name.endsWith(legacy) && !name.endsWith(modern)) {
            throw new IOException("Selecione " + description + ".");
        }
    }

    private static HWPFDocument openWord(byte[] template) throws IOException {
        try {
            return new HWPFDocument(new ByteArrayInputStream(template));
        } catch (IOException | RuntimeException error) {
            throw new IOException("Não foi possível abrir o modelo. Use um documento do Word 97–2003 "
                    + "(.doc) sem senha.", error);
        }
    }

    private static String cleanFilename(String name, int line) {
        String stem = INVALID_FILENAME.matcher(name.strip()).replaceAll("-");
        if (stem.length() > MAX_STEM_LENGTH) {
            int end = MAX_STEM_LENGTH;
            if (Character.isHighSurrogate(stem.charAt(end - 1))) {
                end--;
            }
            stem = stem.substring(0, end);
        }
        stem = TRAILING_FILENAME.matcher(stem).replaceFirst("");
        if (stem.isEmpty()) {
            return "documento-linha-" + line;
        }
        return RESERVED_FILENAME.matcher(stem).matches() ? "_" + stem : stem;
    }

    static void fillDocument(Template template, ExcelRows.Entry entry, Path output) throws IOException {
        if (template.body().isEmpty()) {
            Files.write(output, template.contents());
            return;
        }
        if (template.extension().equals(".docx")) {
            try (var stream = Files.newOutputStream(output)) {
                DocxTemplate.fill(template.contents(), entry, stream);
            }
            return;
        }
        try (var document = openWord(template.contents()); var stream = Files.newOutputStream(output)) {
            var body = document.getRange();
            for (var match : template.body().reversed()) {
                String value = wordValue(entry.value(match.key())).replace('\n', '\u000b');
                // HWPF inserts at the first character of the marker, retaining that Word run's formatting.
                body.replaceText(match.text(), value, match.start());
            }
            document.write(stream);
        }
    }

    static String wordValue(String value) {
        String lines = value.replace("\r\n", "\n").replace('\r', '\n').replace('\u000b', '\n');
        return INVALID_WORD_TEXT.matcher(lines).replaceAll("");
    }

    private static void publish(Path staged, Path output, String stem, String extension, Map<String, Integer> nextSuffix)
            throws IOException {
        String key = nameKey(stem);
        for (int suffix = nextSuffix.getOrDefault(key, 1); ; suffix++) {
            try {
                Files.move(staged, output.resolve(numberedFilename(stem, extension, suffix)));
                nextSuffix.put(key, suffix + 1);
                return;
            } catch (FileAlreadyExistsException duplicate) {
                // Another document already uses this name.
            }
        }
    }

    private static String numberedFilename(String stem, String extension, int suffix) {
        return (suffix == 1 ? stem : stem + " (" + suffix + ")") + extension;
    }

    private static String nameKey(String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    private static RowFailure failure(int line, String reason, Exception error) {
        log("Falha ao gerar o documento da linha " + line, error);
        return new RowFailure(line, reason);
    }

    static void removeWorkDirectory(Path work) {
        List<Path> paths;
        try (var children = Files.walk(work)) {
            paths = children.sorted(Comparator.reverseOrder()).toList();
        } catch (IOException error) {
            log("Falha ao localizar arquivos temporários", error);
            return;
        }
        paths.forEach(DocumentBatch::removeTemporary);
    }

    private static void removeTemporary(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException error) {
            log("Falha ao remover arquivo temporário", error);
        }
    }

    private static void log(String message, Throwable error) {
        System.getLogger(DocumentBatch.class.getName()).log(System.Logger.Level.WARNING, message, error);
    }
}
