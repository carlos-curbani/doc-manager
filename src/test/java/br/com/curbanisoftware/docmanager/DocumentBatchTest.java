package br.com.curbanisoftware.docmanager;

import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.hwpf.HWPFDocument;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.wp.usermodel.HeaderFooterType;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DocumentBatchTest {
    @TempDir
    Path directory;

    @Test
    void writesOneLegacyDocumentPerFilledRowAndKeepsFormattingAndExistingFiles() throws IOException {
        Path workbook = directory.resolve("dados.xls");
        Path template = copyTemplate();
        Path output = Files.createDirectory(directory.resolve("Documentos gerados"));
        Path existing = output.resolve("escala5por2-joão da silva.doc");
        Files.writeString(existing, "arquivo existente");

        try (var excel = new HSSFWorkbook(); var stream = Files.newOutputStream(workbook)) {
            var sheet = excel.createSheet();
            strings(sheet.createRow(0), "nome-funcionario", "setor", "matricula", "obs");
            var first = sheet.createRow(1);
            strings(first, "joão da silva", "Produção");
            var registration = first.createCell(2);
            registration.setCellValue(7);
            var registrationStyle = excel.createCellStyle();
            registrationStyle.setDataFormat(excel.createDataFormat().getFormat("0000"));
            registration.setCellStyle(registrationStyle);
            first.createCell(3).setCellValue("texto [setor]\nsegunda linha");
            sheet.createRow(2).createCell(0).setBlank();
            var second = sheet.createRow(3);
            strings(second, "joão da silva", "Compras");
            var formula = second.createCell(2);
            formula.setCellFormula("40+2");
            excel.getCreationHelper().createFormulaEvaluator().evaluateFormulaCell(formula);
            strings(sheet.createRow(4), "Lara/Teste", "Operação");
            excel.write(stream);
        }

        List<Integer> progress = new ArrayList<>();
        var batch = new DocumentBatch();
        var result = batch.generate(new DocumentBatch.Request(
                workbook, template, output, "escala5por2-[nome-funcionario].doc", DocumentBatch.Format.WORD),
                (done, total) -> {
                    assertEquals(3, total);
                    progress.add(done);
                });

        assertEquals(3, result.written());
        assertTrue(result.failures().isEmpty());
        assertEquals(List.of(0, 1, 2, 3), progress);
        assertEquals("arquivo existente", Files.readString(existing));

        try (var file = Files.newInputStream(output.resolve("escala5por2-joão da silva (2).doc"));
             var word = new HWPFDocument(file)) {
            var body = word.getRange();
            assertTrue(body.text().contains("O funcionário joão da silva da empresa solicita."));
            assertTrue(body.text().contains("Setor: Produção"));
            assertTrue(body.text().contains("Responsável: joão da silva. Matrícula: 0007."));
            assertTrue(body.text().contains("texto [setor]\u000bsegunda linha"));
            assertTrue(word.getHeaderStoryRange().text().contains("Controle de escalas"));
            assertTrue(body.getParagraph(1).isInTable());
            var firstParagraph = body.getParagraph(0);
            int formattedRuns = 0;
            for (int run = 0; run < firstParagraph.numCharacterRuns(); run++) {
                var text = firstParagraph.getCharacterRun(run);
                if (text.text().contains("joão da silva")) {
                    assertEquals("Georgia", text.getFontName());
                    assertEquals(36, text.getFontSize());
                    assertEquals(0x80591b, text.getIco24());
                    assertTrue(text.isBold());
                    assertTrue(text.isItalic());
                    formattedRuns++;
                }
            }
            assertEquals(1, formattedRuns);
        }
        try (var file = Files.newInputStream(output.resolve("escala5por2-joão da silva (3).doc"));
             var word = new HWPFDocument(file)) {
            assertTrue(word.getRange().text().contains("Matrícula: 42. Observação: ."));
        }
        assertTrue(Files.isRegularFile(output.resolve("escala5por2-Lara-Teste.doc")));
        try (var items = Files.list(output)) {
            assertEquals(4, items.count());
        }
    }

    @Test
    void rejectsUnknownVariablesBeforeCreatingDocuments() throws IOException {
        Path workbook = directory.resolve("dados.xls");
        Path template = copyTemplate();
        Path output = Files.createDirectory(directory.resolve("resultado"));
        try (var excel = new HSSFWorkbook(); var stream = Files.newOutputStream(workbook)) {
            var sheet = excel.createSheet();
            strings(sheet.createRow(0), "nome-funcionario", "setor", "matricula", "obs");
            strings(sheet.createRow(1), "João");
            excel.write(stream);
        }

        var request = new DocumentBatch.Request(workbook, template, output,
                "[variavel-inexistente]", DocumentBatch.Format.WORD);
        var failure = assertThrows(IOException.class, () -> new DocumentBatch().generate(request, (done, total) -> {}));
        assertTrue(failure.getMessage().contains("[variavel-inexistente]"));
        try (var items = Files.list(output)) {
            assertEquals(0, items.count());
        }
    }

    @Test
    void comparesAllMarkersAgainstExcelColumnsAndPreviewsTheFilename() throws IOException {
        Path workbook = directory.resolve("dados.xls");
        Path template = copyTemplate();
        try (var excel = new HSSFWorkbook(); var stream = Files.newOutputStream(workbook)) {
            var sheet = excel.createSheet();
            strings(sheet.createRow(0), "Nome-Funcionario", "setor", "obs", "codigo");
            strings(sheet.createRow(1), "João/Filho", "Produção", "", "007");
            excel.write(stream);
        }

        var sheet = DocumentBatch.readSheet(workbook);
        var model = DocumentBatch.readTemplate(template);
        assertEquals(List.of(
                new VariableCheck.Variable("[Nome-Funcionario]", "A", 2, 0),
                new VariableCheck.Variable("[setor]", "B", 1, 0),
                new VariableCheck.Variable("[obs]", "C", 1, 0),
                new VariableCheck.Variable("[codigo]", "D", 0, 0),
                new VariableCheck.Variable("[matricula]", null, 1, 0)
        ), VariableCheck.compare(sheet, model));
        assertTrue(VariableCheck.templateProblem(VariableCheck.compare(sheet, model)).contains("[matricula]"));

        var withOutside = new DocumentBatch.Template(model.contents(), model.extension(), model.body(),
                Markers.findIn("[obs] [OBS]"));
        var outsideRow = VariableCheck.compare(sheet, withOutside).get(2);
        assertEquals(3, outsideRow.wordCount());
        assertEquals(2, outsideRow.outsideCount());
        assertTrue(VariableCheck.templateProblem(List.of(outsideRow)).contains("fora do corpo"));

        var name = DocumentBatch.Filename.parse("escala-[nome-funcionario]-[codigo].doc");
        assertEquals(null, name.problem(sheet));
        assertEquals("escala-João-Filho-007", name.stemFor(sheet.entries().getFirst()));
        assertTrue(DocumentBatch.Filename.parse("[sem-coluna]").problem(sheet).contains("[sem-coluna]"));
    }

    @Test
    void fillsModernWordFromModernExcelAndKeepsTheFirstRunsFormatting() throws IOException {
        Path workbook = directory.resolve("dados.xlsx");
        Path template = directory.resolve("modelo.DOCX");
        Path output = Files.createDirectory(directory.resolve("resultado"));
        try (var excel = new XSSFWorkbook(); var stream = Files.newOutputStream(workbook)) {
            var sheet = excel.createSheet();
            strings(sheet.createRow(0), "nome-funcionario", "setor", "obs");
            strings(sheet.createRow(1), "João da Silva", "Produção", "Linha 1\nLinha 2\tFim");
            excel.write(stream);
        }
        try (var word = new XWPFDocument(); var stream = Files.newOutputStream(template)) {
            var paragraph = word.createParagraph();
            paragraph.createRun().setText("O funcionário ");
            var styled = paragraph.createRun();
            styled.setBold(true);
            styled.setItalic(true);
            styled.setColor("1B5980");
            styled.setFontFamily("Georgia");
            styled.setFontSize(18);
            styled.setText("[nome-");
            styled.setText("func");
            paragraph.createRun().setText("ionario] solicita. [obs]");
            word.createTable(1, 1).getRow(0).getCell(0).setText("[setor]");
            word.createHeader(HeaderFooterType.DEFAULT).createParagraph().createRun().setText("Setor [setor]");
            word.write(stream);
        }

        var sheet = DocumentBatch.readSheet(workbook);
        var model = DocumentBatch.readTemplate(template);
        assertEquals(".docx", model.extension());
        assertEquals(4, model.body().size());
        assertEquals(2, VariableCheck.compare(sheet, model).get(1).wordCount());
        var result = new DocumentBatch().generate(new DocumentBatch.Request(
                workbook, template, output, "escala-[nome-funcionario].docx", DocumentBatch.Format.WORD),
                (done, total) -> {});
        assertEquals(1, result.written());
        assertTrue(result.failures().isEmpty());
        try (var stream = Files.newInputStream(output.resolve("escala-João da Silva.docx"));
             var word = new XWPFDocument(stream)) {
            var paragraph = word.getParagraphArray(0);
            assertEquals("O funcionário João da Silva solicita. Linha 1\nLinha 2\tFim", paragraph.getText());
            var replacement = paragraph.getRuns().get(1);
            assertEquals("João da Silva", replacement.text());
            assertEquals("Georgia", replacement.getFontFamily());
            assertEquals(18.0, replacement.getFontSizeAsDouble());
            assertEquals("1B5980", replacement.getColor());
            assertTrue(replacement.isBold());
            assertTrue(replacement.isItalic());
            assertEquals("Produção", word.getTables().getFirst().getRow(0).getCell(0).getText());
            assertTrue(word.getHeaderList().getFirst().getText().contains("Setor Produção"));
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void writesExcelDatesWithTheBrazilianDefaultAndPreservesExplicitFormats(boolean xlsx) throws IOException {
        Path workbook = directory.resolve(xlsx ? "datas.xlsx" : "datas.xls");
        Path template = directory.resolve("modelo.docx");
        Path output = Files.createDirectory(directory.resolve("resultado"));
        try (Workbook excel = xlsx ? new XSSFWorkbook() : new HSSFWorkbook();
             var stream = Files.newOutputStream(workbook)) {
            if (excel instanceof XSSFWorkbook modern) {
                modern.getCTWorkbook().getWorkbookPr().setDate1904(true);
            }
            var sheet = excel.createSheet();
            strings(sheet.createRow(0), "data", "data-formula", "data-personalizada", "data-texto");
            var row = sheet.createRow(1);
            var shortDate = excel.createCellStyle();
            shortDate.setDataFormat((short) 14);
            var date = row.createCell(0);
            date.setCellStyle(shortDate);
            date.setCellValue(LocalDate.of(2026, 1, 1));
            var formula = row.createCell(1);
            formula.setCellStyle(shortDate);
            formula.setCellFormula("A2+33");
            excel.getCreationHelper().createFormulaEvaluator().evaluateFormulaCell(formula);
            var customStyle = excel.createCellStyle();
            customStyle.setDataFormat(excel.createDataFormat().getFormat("d/m/yy"));
            var customDate = row.createCell(2);
            customDate.setCellStyle(customStyle);
            customDate.setCellValue(LocalDate.of(2026, 1, 1));
            row.createCell(3).setCellValue("01/01/2026");
            excel.write(stream);
        }
        try (var word = new XWPFDocument(); var stream = Files.newOutputStream(template)) {
            word.createParagraph().createRun().setText("[data] | [data-formula] | [data-personalizada] | [data-texto]");
            word.write(stream);
        }

        var result = new DocumentBatch().generate(new DocumentBatch.Request(
                workbook, template, output, "registro-[data]", DocumentBatch.Format.WORD), (done, total) -> {});
        assertEquals(1, result.written());
        assertTrue(result.failures().isEmpty());
        try (var stream = Files.newInputStream(output.resolve("registro-01-01-2026.docx"));
             var word = new XWPFDocument(stream)) {
            assertEquals("01/01/2026 | 03/02/2026 | 1/1/26 | 01/01/2026", word.getParagraphArray(0).getText());
        }
    }

    @Test
    void generatesOnlyMarkedRowsAndUsesTheNamesShownInThePreview() throws IOException {
        Path workbook = directory.resolve("dados.xls");
        Path template = directory.resolve("modelo.docx");
        Path output = Files.createDirectory(directory.resolve("resultado"));
        Files.writeString(output.resolve("escala-Ana.docx"), "arquivo existente");
        try (var excel = new HSSFWorkbook(); var stream = Files.newOutputStream(workbook)) {
            var sheet = excel.createSheet();
            strings(sheet.createRow(0), "nome", "setor");
            strings(sheet.createRow(1), "Ana", "Linha fora do lote");
            sheet.createRow(2);
            strings(sheet.createRow(3), "Ana", "Produção");
            strings(sheet.createRow(4), "Ana", "Logística");
            excel.write(stream);
        }
        try (var word = new XWPFDocument(); var stream = Files.newOutputStream(template)) {
            word.createParagraph().createRun().setText("[nome] trabalha em [setor].");
            word.write(stream);
        }

        var sheet = DocumentBatch.readSheet(workbook);
        var model = DocumentBatch.readTemplate(template);
        var lines = Set.of(4, 5);
        var selection = new DocumentBatch.Selection(sheet, model, lines);
        var names = DocumentBatch.plannedNames(sheet.entries(), DocumentBatch.Filename.parse("escala-[nome]"),
                ".docx", output, lines);
        assertEquals("escala-Ana (2).docx", names.get(4));
        assertEquals("escala-Ana (3).docx", names.get(5));
        var batch = new DocumentBatch();
        var request = new DocumentBatch.Request(workbook, template, output, "escala-[nome]",
                DocumentBatch.Format.WORD, selection);
        var result = batch.generate(request, (done, total) -> assertEquals(2, total));
        assertEquals(2, result.written());
        assertTrue(result.failures().isEmpty());
        assertEquals("arquivo existente", Files.readString(output.resolve("escala-Ana.docx")));
        try (var stream = Files.newInputStream(output.resolve(names.get(4))); var word = new XWPFDocument(stream)) {
            assertEquals("Ana trabalha em Produção.", word.getParagraphArray(0).getText());
        }
        try (var stream = Files.newInputStream(output.resolve(names.get(5))); var word = new XWPFDocument(stream)) {
            assertEquals("Ana trabalha em Logística.", word.getParagraphArray(0).getText());
        }

        Path changed = directory.resolve("modelo-alterado.docx");
        try (var word = new XWPFDocument(); var stream = Files.newOutputStream(changed)) {
            word.createParagraph().createRun().setText("Novo modelo para [nome].");
            word.write(stream);
        }
        var outdated = new DocumentBatch.Request(workbook, changed, output, "escala-[nome]",
                DocumentBatch.Format.WORD, selection);
        assertTrue(assertThrows(IOException.class, () -> batch.generate(outdated, (done, total) -> {}))
                .getMessage().contains("Use Atualizar"));
        try (var files = Files.list(output)) {
            assertEquals(3, files.count());
        }
    }

    private Path copyTemplate() throws IOException {
        var path = directory.resolve("modelo.doc");
        try (var source = Objects.requireNonNull(getClass().getResourceAsStream("/modelo.doc"))) {
            Files.copy(source, path);
        }
        return path;
    }

    private static void strings(Row row, String... values) {
        for (int column = 0; column < values.length; column++) {
            row.createCell(column).setCellValue(values[column]);
        }
    }
}
