package br.com.curbanisoftware.docmanager;

import javafx.animation.PauseTransition;
import javafx.application.Application;
import javafx.beans.binding.Bindings;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.concurrent.Task;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ChoiceBox;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.DirectoryChooser;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import javafx.util.Duration;

import java.awt.Desktop;
import java.io.File;
import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public final class DocManagerApp extends Application {
    private final TextField workbook = new TextField();
    private final TextField template = new TextField();
    private final TextField output = new TextField();
    private final TextField filenamePattern = new TextField("documento");
    private final ChoiceBox<DocumentBatch.Format> outputFormat = new ChoiceBox<>();
    private final Label status = new Label();
    private final Label filenameFeedback = new Label();
    private final ProgressBar progress = new ProgressBar(0);
    private final Button generate = new Button("Gerar documentos");
    private final Button openOutput = new Button("Abrir pasta");
    private final VBox form = new VBox(18);
    private final PauseTransition reviewDelay = new PauseTransition(Duration.millis(300));
    private final SimpleBooleanProperty canGenerate = new SimpleBooleanProperty();
    private final VariablePanel variables = new VariablePanel(this::scheduleReview,
            marker -> addToFilename(marker, true), marker -> addToFilename(marker, false));
    private final BatchPreviewPane batchPreview = new BatchPreviewPane();
    private final Tab previewTab = new Tab("Prévia do lote", batchPreview);
    private final TabPane tabs = new TabPane();
    private Stage stage;
    private Task<DocumentBatch.Result> activeTask;
    private Task<Review> reviewTask;
    private Review review = Review.EMPTY;

    private record Review(ExcelRows.Sheet sheet, DocumentBatch.Template model, List<VariableCheck.Variable> rows,
                          String feedback, String tone, boolean compatible) {
        private static final Review EMPTY = new Review(null, null, List.of(), "", "neutral", false);

        String wordExtension() {
            return model == null ? null : model.extension();
        }
    }

    @Override
    public void start(Stage window) {
        stage = window;
        var header = new VBox(5,
                label("Doc Manager", "app-title"),
                label("Preencha um modelo Word a partir de uma planilha Excel.", "app-subtitle"));
        header.getStyleClass().add("header");

        form.getStyleClass().add("form");
        form.getChildren().addAll(
                pathRow("Planilha Excel (.xls ou .xlsx)", "Selecione uma planilha", workbook,
                        () -> chooseFile(workbook, "Selecionar planilha", "Planilha Excel", "*.xls", "*.xlsx")),
                pathRow("Modelo Word (.doc ou .docx)", "Selecione um documento", template,
                        () -> chooseFile(template, "Selecionar modelo", "Documento Word", "*.doc", "*.docx")),
                pathRow("Pasta de destino", "Selecione uma pasta", output, this::chooseOutput),
                filenameRow());

        status.getStyleClass().add("status");
        status.setWrapText(true);
        status.setMaxWidth(Double.MAX_VALUE);
        status.visibleProperty().bind(status.textProperty().isNotEmpty());
        status.managedProperty().bind(status.visibleProperty());
        progress.setMaxWidth(Double.MAX_VALUE);
        progress.setVisible(false);
        progress.managedProperty().bind(progress.visibleProperty());
        var actions = new HBox(10, openOutput, generate);
        actions.setAlignment(Pos.CENTER_RIGHT);
        var selected = batchPreview.selectedCountProperty();
        var records = batchPreview.recordCountProperty();
        var batchCount = label("", "help");
        batchCount.textProperty().bind(Bindings.createStringBinding(
                () -> selected.get() + " de " + records.get() + (records.get() == 1 ? " registro selecionado"
                        : " registros selecionados"), selected, records));
        batchCount.visibleProperty().bind(previewTab.selectedProperty().and(records.greaterThan(0)));
        batchCount.managedProperty().bind(batchCount.visibleProperty());
        HBox.setHgrow(actions, Priority.ALWAYS);
        var footerRow = new HBox(10, batchCount, actions);
        footerRow.setAlignment(Pos.CENTER_LEFT);
        var footer = new VBox(12, progress, status, footerRow);
        footer.getStyleClass().add("footer");

        generate.getStyleClass().add("primary");
        generate.setDefaultButton(true);
        generate.textProperty().bind(Bindings.createStringBinding(() -> switch (selected.get()) {
            case 0 -> "Gerar documentos";
            case 1 -> "Gerar 1 documento";
            default -> "Gerar " + selected.get() + " documentos";
        }, selected));
        generate.disableProperty().bind(Bindings.createBooleanBinding(
                () -> tabs.isDisabled() || output.getText().isBlank() || !canGenerate.get() || selected.get() == 0,
                tabs.disabledProperty(), output.textProperty(), canGenerate, selected));
        generate.setOnAction(event -> startGeneration());
        openOutput.setDisable(true);

        workbook.textProperty().addListener((observable, before, after) -> scheduleReview());
        template.textProperty().addListener((observable, before, after) -> scheduleReview());
        filenamePattern.textProperty().addListener((observable, before, after) -> updateFilename());
        outputFormat.valueProperty().addListener((observable, before, after) -> updateFilename());
        output.textProperty().addListener((observable, before, after) -> updateFilename());
        reviewDelay.setOnFinished(event -> reviewFiles());
        scheduleReview();

        var formScroll = new ScrollPane(form);
        formScroll.setFitToWidth(true);
        formScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        formScroll.getStyleClass().add("form-scroll");
        formScroll.setMinWidth(351);
        formScroll.setPrefWidth(462);
        var workspace = new HBox(formScroll, variables);
        HBox.setHgrow(formScroll, Priority.ALWAYS);
        HBox.setHgrow(variables, Priority.ALWAYS);
        tabs.getTabs().addAll(new Tab("Configuração", workspace), previewTab);
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        previewTab.selectedProperty().addListener((observation, previous, selectedTab) ->
                batchPreview.setActive(selectedTab && activeTask == null));
        var scene = new Scene(new BorderPane(tabs, header, null, footer, null), 970, 612);
        scene.getStylesheets().add(Objects.requireNonNull(getClass().getResource("app.css")).toExternalForm());
        stage.setTitle("Doc Manager");
        stage.setMinWidth(770);
        stage.setMinHeight(535);
        stage.setScene(scene);
        stage.setOnCloseRequest(event -> {
            if (activeTask != null) {
                event.consume();
            }
        });
        stage.show();
    }

    @Override
    public void stop() {
        batchPreview.setActive(false);
        reviewDelay.stop();
        if (reviewTask != null) {
            reviewTask.cancel();
        }
    }

    private VBox pathRow(String title, String prompt, TextField field, Runnable choose) {
        Label name = label(title, "field-label");
        name.setLabelFor(field);
        field.setPromptText(prompt);
        HBox.setHgrow(field, Priority.ALWAYS);
        var browse = new Button("Selecionar…");
        browse.setAccessibleText("Selecionar " + title);
        browse.setMinWidth(112);
        browse.setOnAction(event -> choose.run());
        var input = new HBox(10, field, browse);
        input.setAlignment(Pos.CENTER_LEFT);
        return new VBox(6, name, input);
    }

    private VBox filenameRow() {
        Label name = label("Padrão de nome", "field-label");
        name.setLabelFor(filenamePattern);
        Label formatLabel = label("Formato de saída", "field-label");
        formatLabel.setLabelFor(outputFormat);
        outputFormat.getItems().setAll(DocumentBatch.Format.values());
        outputFormat.setValue(DocumentBatch.Format.WORD);
        outputFormat.setMaxWidth(Double.MAX_VALUE);
        outputFormat.getStyleClass().add("format-picker");
        var pattern = new VBox(6, name, filenamePattern);
        HBox.setHgrow(pattern, Priority.ALWAYS);
        var options = new HBox(10, pattern, new VBox(6, formatLabel, outputFormat));
        filenamePattern.positionCaret(filenamePattern.getLength());
        filenameFeedback.setWrapText(true);
        return new VBox(6, options, filenameFeedback);
    }

    private static Label label(String text, String style) {
        var label = new Label(text);
        label.getStyleClass().add(style);
        return label;
    }

    private void chooseFile(TextField field, String title, String description, String... extensions) {
        var chooser = new FileChooser();
        chooser.setTitle(title);
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter(description, extensions));
        File selected = chooser.showOpenDialog(stage);
        if (selected != null) {
            field.setText(selected.getAbsolutePath());
        }
    }

    private void chooseOutput() {
        var chooser = new DirectoryChooser();
        chooser.setTitle("Selecionar pasta de destino");
        File selected = chooser.showDialog(stage);
        if (selected != null) {
            output.setText(selected.getAbsolutePath());
        }
    }

    private void scheduleReview() {
        reviewDelay.stop();
        if (reviewTask != null) {
            reviewTask.cancel();
            reviewTask = null;
        }
        review = Review.EMPTY;
        updateFilename();
        boolean hasPaths = !workbook.getText().isBlank() || !template.getText().isBlank();
        batchPreview.waiting(hasPaths ? "Lendo os arquivos…"
                : "Selecione a planilha e o modelo Word em Configuração.");
        variables.show(List.of(), null, false, hasPaths ? "Lendo os arquivos…"
                : "Selecione uma planilha e um modelo para conferir as variáveis.", "neutral", false);
        if (hasPaths) {
            reviewDelay.playFromStart();
        }
    }

    private void reviewFiles() {
        String excelPath = workbook.getText();
        String wordPath = template.getText();
        var task = new Task<Review>() {
            @Override
            protected Review call() {
                return inspect(excelPath, wordPath);
            }
        };
        reviewTask = task;
        task.setOnSucceeded(event -> {
            if (reviewTask == task) {
                showReview(task.getValue());
            }
        });
        task.setOnFailed(event -> {
            if (reviewTask == task) {
                System.getLogger(getClass().getName()).log(System.Logger.Level.ERROR,
                        "Falha ao conferir variáveis", task.getException());
                showReview(new Review(null, null, List.of(), "Não foi possível conferir os arquivos.", "error", false));
            }
        });
        Thread.ofVirtual().name("doc-manager-review").start(task);
    }

    private static Review inspect(String excelPath, String wordPath) {
        ExcelRows.Sheet sheet = null;
        DocumentBatch.Template model = null;
        List<String> errors = new ArrayList<>();
        if (!excelPath.isBlank()) {
            try {
                sheet = DocumentBatch.readSheet(path(excelPath));
            } catch (IOException error) {
                errors.add(error.getMessage());
            } catch (InvalidPathException error) {
                errors.add("Confira o caminho da planilha.");
            }
        }
        if (!wordPath.isBlank()) {
            try {
                model = DocumentBatch.readTemplate(path(wordPath));
            } catch (IOException error) {
                errors.add(error.getMessage());
            } catch (InvalidPathException error) {
                errors.add("Confira o caminho do modelo Word.");
            }
        }
        var rows = VariableCheck.compare(sheet, model);
        if (!errors.isEmpty()) {
            return new Review(sheet, model, rows, String.join("\n", errors), "error", false);
        }
        if (sheet == null || model == null) {
            return new Review(sheet, model, rows, sheet == null
                    ? "Selecione a planilha para comparar com o Word."
                    : "Selecione o modelo Word para comparar com a planilha.", "neutral", false);
        }
        String problem = VariableCheck.templateProblem(rows);
        if (problem != null) {
            return new Review(sheet, model, rows, problem, "error", false);
        }
        String dataProblem = sheet.dataProblem();
        if (dataProblem != null) {
            return new Review(sheet, model, rows, dataProblem, "error", false);
        }
        String feedback = model.body().isEmpty() ? "O Word não tem marcadores. As variáveis estão disponíveis para o nome."
                : "Todos os marcadores do Word têm correspondência.";
        return new Review(sheet, model, rows, feedback, "success", true);
    }

    private void showReview(Review result) {
        reviewTask = null;
        review = result;
        variables.show(review.rows(), review.sheet(), review.wordExtension() != null,
                review.feedback(), review.tone(), true);
        batchPreview.inputs(workbook.getText(), review.sheet(), review.compatible() ? review.model() : null,
                review.compatible() ? "" : review.feedback());
        updateFilename();
    }

    private void addToFilename(String marker, boolean atStart) {
        int position = atStart ? 0 : DocumentBatch.Filename.endOfStem(filenamePattern.getText().stripTrailing());
        filenamePattern.insertText(position, marker);
        filenamePattern.requestFocus();
        filenamePattern.positionCaret(position + marker.length());
    }

    private void updateFilename() {
        var filename = DocumentBatch.Filename.parse(filenamePattern.getText());
        var sheet = review.sheet();
        String problem = filename.problem(sheet);
        filenameFeedback.getStyleClass().setAll("label", "status", problem == null ? "neutral" : "error");
        if (problem != null) {
            filenameFeedback.setText(problem);
        } else if (sheet != null && !sheet.entries().isEmpty()) {
            var first = sheet.entries().getFirst();
            String extension = outputFormat.getValue().extension(Objects.requireNonNullElse(review.wordExtension(), ".doc"));
            filenameFeedback.setText("Exemplo da linha " + first.line() + " · " + filename.stemFor(first) + extension);
        } else {
            filenameFeedback.setText("Exemplo de padrão · escala5por2-[nome-funcionario]");
        }
        canGenerate.set(review.compatible() && problem == null);
        if (review.model() == null || problem != null) {
            batchPreview.naming(null, null, null);
        } else {
            Path destination;
            try {
                destination = path(output.getText());
            } catch (InvalidPathException error) {
                destination = null;
            }
            batchPreview.naming(filename, outputFormat.getValue().extension(review.wordExtension()), destination);
        }
    }

    private void startGeneration() {
        final DocumentBatch.Request request;
        try {
            var selected = batchPreview.selectedLines();
            var source = review.sheet();
            var selection = previewTab.isSelected() || selected.size() != source.entries().size()
                    ? new DocumentBatch.Selection(source, review.model(), selected) : null;
            request = new DocumentBatch.Request(path(workbook.getText()), path(template.getText()),
                    path(output.getText()), filenamePattern.getText(), outputFormat.getValue(), selection);
        } catch (InvalidPathException error) {
            setStatus("Verifique os caminhos da planilha, do modelo e da pasta de destino.", "error");
            return;
        }

        var task = new Task<DocumentBatch.Result>() {
            @Override
            protected DocumentBatch.Result call() throws IOException {
                return new DocumentBatch().generate(request, (done, total) -> {
                    updateProgress(done, total);
                    updateMessage("Processando " + done + " de " + total + " linhas…");
                });
            }
        };
        activeTask = task;
        tabs.setDisable(true);
        batchPreview.setActive(false);
        openOutput.setDisable(true);
        setStatus("Lendo a planilha e o modelo…", "neutral");
        task.messageProperty().addListener((observable, previous, message) -> status.setText(message));
        progress.setVisible(true);
        progress.progressProperty().bind(task.progressProperty());
        task.setOnSucceeded(event -> {
            finishGeneration();
            showResult(task.getValue(), request.output());
        });
        task.setOnFailed(event -> {
            finishGeneration();
            Throwable error = task.getException();
            if (error instanceof IOException) {
                setStatus(error.getMessage(), "error");
            } else {
                System.getLogger(getClass().getName()).log(System.Logger.Level.ERROR, "Falha na geração", error);
                setStatus("Não foi possível ler os arquivos selecionados. Confira a planilha e o modelo.", "error");
            }
        });
        var worker = new Thread(task, "doc-manager-generation");
        worker.setDaemon(true);
        worker.start();
    }

    private void finishGeneration() {
        activeTask = null;
        progress.progressProperty().unbind();
        progress.setVisible(false);
        tabs.setDisable(false);
        batchPreview.setActive(previewTab.isSelected());
    }

    private void showResult(DocumentBatch.Result result, Path folder) {
        String summary = result.written() == 1 ? "1 documento gerado." : result.written() + " documentos gerados.";
        if (result.written() > 0) {
            openOutput.setDisable(false);
            openOutput.setOnAction(event -> showInExplorer(folder));
        }
        int failures = result.failures().size();
        if (failures == 0) {
            setStatus(summary, "success");
            return;
        }

        setStatus(summary + (failures == 1 ? " 1 linha com falha." : " " + failures + " linhas com falha."), "error");
        var details = new StringBuilder();
        for (var failure : result.failures().subList(0, Math.min(failures, 6))) {
            details.append("Linha ").append(failure.line()).append(" — ").append(failure.reason()).append('\n');
        }
        if (failures > 6) {
            details.append("Total de outras linhas com falha — ").append(failures - 6);
        }
        var dialog = new Alert(Alert.AlertType.WARNING, details.toString());
        dialog.initOwner(stage);
        dialog.setTitle("Resultado da geração");
        dialog.setHeaderText(status.getText());
        dialog.show();
    }

    private void showInExplorer(Path folder) {
        try {
            Desktop.getDesktop().open(folder.toFile());
        } catch (IOException | UnsupportedOperationException error) {
            setStatus("Não foi possível abrir a pasta " + folder + ".", "error");
        }
    }

    private void setStatus(String text, String style) {
        status.getStyleClass().setAll("label", "status", style);
        status.setText(text);
    }

    private static Path path(String text) {
        String value = text.strip();
        if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
            value = value.substring(1, value.length() - 1);
        }
        if (value.isBlank()) {
            throw new InvalidPathException(value, "Caminho vazio");
        }
        return Path.of(value).toAbsolutePath().normalize();
    }
}
