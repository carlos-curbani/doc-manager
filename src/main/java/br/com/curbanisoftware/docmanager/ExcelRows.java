package br.com.curbanisoftware.docmanager;

import org.apache.poi.ss.usermodel.BuiltinFormats;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.apache.poi.ss.util.CellAddress;

import java.io.IOException;
import java.nio.file.Path;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

final class ExcelRows {
    private static final Locale BRAZILIAN_PORTUGUESE = Locale.forLanguageTag("pt-BR");
    private static final int EXCEL_SHORT_DATE = 14;
    private static final DateTimeFormatter SHORT_DATE = DateTimeFormatter.ofPattern("dd/MM/uuuu", BRAZILIAN_PORTUGUESE);

    record Header(String name, String key, int column) {}
    record Sheet(List<Header> headers, List<Entry> entries, String dataError) {
        String dataProblem() {
            if (dataError != null) {
                return dataError;
            }
            return entries.isEmpty() ? "Preencha pelo menos uma linha de dados abaixo do cabeçalho." : null;
        }
    }
    record Entry(int line, Map<String, String> values) {
        String value(String key) {
            return values.getOrDefault(key, "");
        }
    }

    static Sheet read(Path path) throws IOException {
        try (var workbook = openWorkbook(path)) {
            return read(workbook);
        }
    }

    private static Workbook openWorkbook(Path path) throws IOException {
        try {
            return WorkbookFactory.create(path.toFile(), null, true);
        } catch (IOException | RuntimeException error) {
            throw new IOException("Não foi possível ler a planilha. Abra-a no Excel ou no LibreOffice "
                    + "e confirme se ela está salva como .xls ou .xlsx.", error);
        }
    }

    private static Sheet read(Workbook workbook) throws IOException {
        if (workbook.getNumberOfSheets() == 0) {
            throw new IOException("A planilha precisa ter pelo menos uma aba.");
        }
        var formatter = new DataFormatter(BRAZILIAN_PORTUGUESE);
        formatter.setUseCachedValuesForFormulaCells(true);
        var sheet = workbook.getSheetAt(0);
        var header = sheet.getRow(0);
        if (header == null || cellValue(header.getCell(0), formatter).isBlank()) {
            throw new IOException("Preencha o primeiro cabeçalho na célula A1 da primeira aba.");
        }

        Map<Integer, Header> columns = new LinkedHashMap<>();
        Set<String> keys = new HashSet<>();
        for (Cell cell : header) {
            String name = cellValue(cell, formatter).strip();
            if (name.isEmpty()) {
                continue;
            }
            if (!Markers.isName(name)) {
                throw new IOException("O cabeçalho em " + cell.getAddress()
                        + " deve conter apenas letras, números, hífen, ponto ou sublinhado.");
            }
            String key = Markers.key(name);
            var field = new Header(name, key, cell.getColumnIndex());
            if (!keys.add(key)) {
                throw new IOException("Cabeçalho duplicado em " + cell.getAddress() + " (" + name + ").");
            }
            columns.put(field.column(), field);
        }

        var headers = List.copyOf(columns.values());
        try {
            return new Sheet(headers, readEntries(sheet, columns, formatter), null);
        } catch (IOException error) {
            return new Sheet(headers, List.of(), error.getMessage());
        }
    }

    private static List<Entry> readEntries(org.apache.poi.ss.usermodel.Sheet sheet, Map<Integer, Header> columns,
                                           DataFormatter formatter) throws IOException {
        List<Entry> entries = new ArrayList<>();
        for (var row : sheet) {
            if (row.getRowNum() == 0) {
                continue;
            }
            Map<String, String> values = new HashMap<>();
            for (Cell cell : row) {
                String value = cellValue(cell, formatter);
                if (value.isBlank()) {
                    continue;
                }
                int column = cell.getColumnIndex();
                Header field = columns.get(column);
                if (field == null) {
                    throw new IOException("A célula " + cell.getAddress() + " tem um valor. "
                            + "Preencha o cabeçalho em " + new CellAddress(0, column) + ".");
                }
                values.put(field.key(), value);
            }
            if (!values.isEmpty()) {
                entries.add(new Entry(row.getRowNum() + 1, Map.copyOf(values)));
            }
        }
        return List.copyOf(entries);
    }

    private static String cellValue(Cell cell, DataFormatter formatter) throws IOException {
        if (cell == null) {
            return "";
        }
        CellType type = cell.getCellType();
        if (type == CellType.FORMULA) {
            type = cell.getCachedFormulaResultType();
        }
        if (type == CellType.ERROR) {
            throw new IOException("Corrija o erro na célula " + cell.getAddress() + " da primeira aba.");
        }
        if (type == CellType.NUMERIC) {
            var style = cell.getCellStyle();
            // Excel localizes its built-in short date, but POI resolves it to m/d/yy.
            if (style.getDataFormat() == EXCEL_SHORT_DATE
                    && BuiltinFormats.getBuiltinFormat(EXCEL_SHORT_DATE).equals(style.getDataFormatString())) {
                var date = cell.getLocalDateTimeCellValue();
                if (date != null) {
                    return SHORT_DATE.format(date);
                }
            }
        }
        return formatter.formatCellValue(cell);
    }
}
