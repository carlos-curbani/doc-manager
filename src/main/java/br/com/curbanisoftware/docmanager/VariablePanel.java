package br.com.curbanisoftware.docmanager;

import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

final class VariablePanel extends VBox {
    private final TableView<VariableCheck.Variable> table = new TableView<>();
    private final Label summary = new Label();
    private final Label message = new Label();
    private final Button refresh = new Button("Atualizar");
    private boolean hasExcel;
    private boolean hasWord;

    VariablePanel(Runnable refreshFiles, Consumer<String> insertMarker) {
        super(10);
        getStyleClass().add("variables-panel");
        setMinWidth(399);
        setPrefWidth(500);

        var title = new Label("Variáveis");
        title.getStyleClass().add("panel-title");
        HBox.setHgrow(title, Priority.ALWAYS);
        title.setMaxWidth(Double.MAX_VALUE);
        refresh.setOnAction(event -> refreshFiles.run());
        var heading = new HBox(10, title, refresh);
        heading.setAlignment(Pos.CENTER_LEFT);

        summary.getStyleClass().add("help");
        summary.setWrapText(true);
        summary.visibleProperty().bind(summary.textProperty().isNotEmpty());
        summary.managedProperty().bind(summary.visibleProperty());
        message.setWrapText(true);
        table.setPlaceholder(new Label("Nenhuma variável para exibir."));
        table.setAccessibleText("Variáveis da planilha e do modelo Word");
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setFixedCellSize(32);
        table.setMinHeight(135);
        VBox.setVgrow(table, Priority.ALWAYS);
        var markers = column("Variável", 110, 174, VariableCheck.Variable::marker);
        markers.setCellFactory(ignored -> new TableCell<>() {
            private final Tooltip fullMarker = new Tooltip();

            @Override
            protected void updateItem(String value, boolean empty) {
                super.updateItem(value, empty);
                setText(empty ? null : value);
                fullMarker.setText(value);
                setTooltip(empty ? null : fullMarker);
            }
        });
        table.getColumns().add(markers);
        table.getColumns().add(column("Excel", 48, 52, variable -> variable.inExcel() ? variable.excelColumn() : "—"));
        table.getColumns().add(column("No Word", 72, 88, this::wordCount));
        table.getColumns().add(column("Situação", 105, 136, this::situation));

        var insert = new Button("Inserir no nome");
        insert.setDisable(true);
        table.getSelectionModel().selectedItemProperty().addListener((observable, oldValue, item) ->
                insert.setDisable(item == null || !item.inExcel()));
        insert.setOnAction(event -> {
            var selected = table.getSelectionModel().getSelectedItem();
            if (selected != null && selected.inExcel()) {
                insertMarker.accept(selected.marker());
            }
        });
        var actions = new HBox(insert);
        actions.setAlignment(Pos.CENTER_RIGHT);
        getChildren().addAll(heading, summary, table, message, actions);
    }

    void show(List<VariableCheck.Variable> rows, boolean hasExcel, boolean hasWord,
              String feedback, String tone, boolean canRefresh) {
        this.hasExcel = hasExcel;
        this.hasWord = hasWord;
        table.getSelectionModel().clearSelection();
        table.getItems().setAll(rows);
        table.refresh();
        int excelCount = (int) rows.stream().filter(VariableCheck.Variable::inExcel).count();
        int wordCount = rows.stream().mapToInt(VariableCheck.Variable::wordCount).sum();
        String excelSummary = excelCount == 1 ? "1 variável no Excel" : excelCount + " variáveis no Excel";
        String wordSummary = wordCount == 1 ? "1 ocorrência no Word" : wordCount + " ocorrências no Word";
        summary.setText(hasExcel && hasWord ? excelSummary + " · " + wordSummary
                : hasExcel ? excelSummary : hasWord ? wordSummary : "");
        message.getStyleClass().setAll("label", "status", tone);
        message.setText(feedback);
        refresh.setDisable(!canRefresh);
    }

    private static TableColumn<VariableCheck.Variable, String> column(
            String title, int minimum, int preferred, Function<VariableCheck.Variable, String> value) {
        var column = new TableColumn<VariableCheck.Variable, String>(title);
        column.setMinWidth(minimum);
        column.setPrefWidth(preferred);
        column.setCellValueFactory(cell -> new ReadOnlyStringWrapper(value.apply(cell.getValue())));
        return column;
    }

    private String wordCount(VariableCheck.Variable variable) {
        if (!hasWord) {
            return "—";
        }
        return variable.outsideCount() == 0 ? Integer.toString(variable.wordCount())
                : variable.wordCount() + " (" + variable.outsideCount() + " fora)";
    }

    private String situation(VariableCheck.Variable variable) {
        if (!hasExcel) {
            return "Aguardando Excel";
        }
        if (!variable.inExcel()) {
            return "Falta no Excel";
        }
        if (!hasWord) {
            return "Aguardando Word";
        }
        if (variable.outsideCount() > 0) {
            return "Fora do corpo";
        }
        return variable.wordCount() > 0 ? "Correspondente" : "Só no Excel";
    }
}
