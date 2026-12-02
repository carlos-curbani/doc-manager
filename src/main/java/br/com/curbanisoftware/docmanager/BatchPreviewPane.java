package br.com.curbanisoftware.docmanager;

import javafx.animation.PauseTransition;
import javafx.beans.property.ReadOnlyIntegerProperty;
import javafx.beans.property.ReadOnlyIntegerWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.concurrent.Task;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.Tooltip;
import javafx.scene.control.cell.CheckBoxTableCell;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

final class BatchPreviewPane extends SplitPane {
    private static final class Row {
        final ExcelRows.Entry entry;
        final SimpleBooleanProperty included = new SimpleBooleanProperty(true);
        final SimpleStringProperty filename = new SimpleStringProperty("—");

        Row(ExcelRows.Entry entry) {
            this.entry = entry;
        }
    }

    private record Naming(DocumentBatch.Filename filename, String extension, Path output) {}

    private final TableView<Row> table = new TableView<>();
    private final CheckBox selectAll = new CheckBox();
    private final DocumentPreviewPane document = new DocumentPreviewPane();
    private final ReadOnlyIntegerWrapper selectedCount = new ReadOnlyIntegerWrapper();
    private final ReadOnlyIntegerWrapper recordCount = new ReadOnlyIntegerWrapper();
    private final PauseTransition namesDelay = new PauseTransition(Duration.millis(120));
    private List<Row> rows = List.of();
    private String sheetPath;
    private ExcelRows.Sheet sheet;
    private DocumentBatch.Template model;
    private String feedback = "Selecione a planilha e o modelo Word em Configuração.";
    private boolean active;
    private boolean changingAll;
    private Naming names;
    private Task<Map<Integer, String>> namesTask;

    BatchPreviewPane() {
        getStyleClass().add("batch-preview");
        selectAll.setAccessibleText("Marcar todos os registros");
        selectAll.setDisable(true);
        selectAll.setOnAction(event -> {
            changingAll = true;
            rows.forEach(row -> row.included.set(selectAll.isSelected()));
            changingAll = false;
            updateSelection();
        });

        var checked = new TableColumn<Row, Boolean>();
        checked.setGraphic(selectAll);
        checked.setMinWidth(48);
        checked.setMaxWidth(48);
        checked.setSortable(false);
        checked.setCellValueFactory(cell -> cell.getValue().included);
        checked.setCellFactory(CheckBoxTableCell.forTableColumn(checked));

        var line = new TableColumn<Row, Number>("Linha");
        line.setMinWidth(58);
        line.setMaxWidth(72);
        line.setSortable(false);
        line.setCellValueFactory(cell -> new ReadOnlyIntegerWrapper(cell.getValue().entry.line()));

        var filename = new TableColumn<Row, String>("Arquivo previsto");
        filename.setSortable(false);
        filename.setCellValueFactory(cell -> cell.getValue().filename);
        filename.setCellFactory(ignored -> new TableCell<>() {
            private final Tooltip fullName = new Tooltip();

            @Override
            protected void updateItem(String name, boolean empty) {
                super.updateItem(name, empty);
                setText(empty ? null : name);
                fullName.setText(name);
                setTooltip(empty ? null : fullName);
            }
        });
        table.getColumns().add(checked);
        table.getColumns().add(line);
        table.getColumns().add(filename);
        table.setEditable(true);
        table.setFixedCellSize(34);
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.getSelectionModel().selectedItemProperty().addListener((property, old, current) -> showSelected());
        table.setPlaceholder(new Label("Nenhum registro para exibir."));
        VBox.setVgrow(table, Priority.ALWAYS);

        var title = new Label("Registros do lote");
        title.getStyleClass().add("panel-title");
        var list = new VBox(10, title, table);
        list.getStyleClass().add("batch-list");
        list.setMinWidth(250);
        document.setMinWidth(220);
        getItems().addAll(list, document);
        setDividerPositions(0.54);
        namesDelay.setOnFinished(event -> loadNames());
    }

    void inputs(String source, ExcelRows.Sheet data, DocumentBatch.Template template, String message) {
        model = template;
        feedback = message;
        if (!Objects.equals(sheetPath, source) || !Objects.equals(sheet, data)) {
            sheetPath = source;
            sheet = data;
            rows = data == null ? List.of() : data.entries().stream().map(Row::new).toList();
            for (Row row : rows) {
                row.included.addListener((property, previous, selected) -> {
                    if (!changingAll) {
                        updateSelection();
                    }
                });
            }
            table.getItems().setAll(rows);
            table.getSelectionModel().selectFirst();
            recordCount.set(rows.size());
            updateSelection();
        }
        showSelected();
    }

    void waiting(String message) {
        model = null;
        feedback = message;
        showSelected();
    }

    void naming(DocumentBatch.Filename filename, String extension, Path output) {
        names = filename == null ? null : new Naming(filename, extension, output);
        refreshNames();
    }

    void setActive(boolean value) {
        active = value;
        document.setActive(value);
        refreshNames();
    }

    ReadOnlyIntegerProperty selectedCountProperty() {
        return selectedCount.getReadOnlyProperty();
    }

    ReadOnlyIntegerProperty recordCountProperty() {
        return recordCount.getReadOnlyProperty();
    }

    Set<Integer> selectedLines() {
        return rows.stream().filter(row -> row.included.get()).map(row -> row.entry.line())
                .collect(Collectors.toUnmodifiableSet());
    }

    private void showSelected() {
        var row = table.getSelectionModel().getSelectedItem();
        document.show(model, row == null ? null : row.entry,
                row == null && model != null ? "Selecione uma linha para ver o documento." : feedback);
    }

    private void updateSelection() {
        int count = (int) rows.stream().filter(row -> row.included.get()).count();
        selectedCount.set(count);
        selectAll.setDisable(rows.isEmpty());
        selectAll.setIndeterminate(count > 0 && count < rows.size());
        selectAll.setSelected(count > 0 && count == rows.size());
        refreshNames();
    }

    private void refreshNames() {
        namesDelay.stop();
        if (namesTask != null) {
            namesTask.cancel();
            namesTask = null;
        }
        if (names == null) {
            rows.forEach(row -> row.filename.set("—"));
        } else if (active && !rows.isEmpty()) {
            namesDelay.playFromStart();
        }
    }

    private void loadNames() {
        var current = names;
        var snapshot = rows;
        var entries = snapshot.stream().map(row -> row.entry).toList();
        var selected = selectedLines();
        var worker = new Task<Map<Integer, String>>() {
            @Override
            protected Map<Integer, String> call() throws IOException {
                return DocumentBatch.plannedNames(entries, current.filename(), current.extension(), current.output(), selected);
            }
        };
        namesTask = worker;
        worker.setOnSucceeded(event -> {
            if (namesTask == worker) {
                namesTask = null;
                var values = worker.getValue();
                snapshot.forEach(row -> row.filename.set(values.get(row.entry.line())));
            }
        });
        worker.setOnFailed(event -> {
            if (namesTask == worker) {
                namesTask = null;
                snapshot.forEach(row -> row.filename.set("—"));
            }
        });
        Thread.ofVirtual().name("doc-manager-preview-names").start(worker);
    }
}
