package br.com.curbanisoftware.docmanager;

import org.apache.poi.ss.util.CellReference;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class VariableCheck {
    record Variable(String marker, String excelColumn, int bodyCount, int outsideCount) {
        boolean inExcel() {
            return excelColumn != null;
        }

        int wordCount() {
            return bodyCount + outsideCount;
        }
    }

    static List<Variable> compare(ExcelRows.Sheet sheet, DocumentBatch.Template template) {
        Map<String, String> names = new LinkedHashMap<>();
        Map<String, String> columns = new HashMap<>();
        Map<String, Integer> body = new HashMap<>();
        Map<String, Integer> outside = new HashMap<>();
        if (sheet != null) {
            for (var header : sheet.headers()) {
                names.put(header.key(), "[" + header.name() + "]");
                columns.put(header.key(), CellReference.convertNumToColString(header.column()));
            }
        }
        if (template != null) {
            count(template.body(), names, body);
            count(template.outside(), names, outside);
        }
        return names.entrySet().stream()
                .map(item -> new Variable(item.getValue(), columns.get(item.getKey()),
                        body.getOrDefault(item.getKey(), 0), outside.getOrDefault(item.getKey(), 0)))
                .toList();
    }

    static String templateProblem(List<Variable> variables) {
        var missing = variables.stream().filter(value -> !value.inExcel() && value.wordCount() > 0)
                .map(Variable::marker).toList();
        var outside = variables.stream().filter(value -> value.outsideCount() > 0)
                .map(Variable::marker).toList();
        if (!missing.isEmpty()) {
            return "Marcadores do Word sem cabeçalho no Excel. " + shown(missing);
        }
        if (!outside.isEmpty()) {
            return "Marcadores fora do corpo do Word. " + shown(outside);
        }
        return null;
    }

    private static void count(List<Markers.Match> matches, Map<String, String> names, Map<String, Integer> counts) {
        for (var match : matches) {
            names.putIfAbsent(match.key(), match.text());
            counts.merge(match.key(), 1, Integer::sum);
        }
    }

    static String shown(List<String> markers) {
        return String.join(", ", markers.subList(0, Math.min(markers.size(), 4)))
                + (markers.size() > 4 ? " e mais " + (markers.size() - 4) + "." : "");
    }
}
