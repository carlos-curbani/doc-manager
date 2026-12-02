package br.com.curbanisoftware.docmanager;

import javafx.animation.PauseTransition;
import javafx.beans.binding.Bindings;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.util.Duration;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Objects;

final class DocumentPreviewPane extends VBox {
    private final Label title = new Label("Prévia do documento");
    private final Label message = new Label();
    private final Label pages = new Label();
    private final ImageView image = new ImageView();
    private final Button previous = new Button("‹");
    private final Button next = new Button("›");
    private final Button enlarge = new Button("Ampliar");
    private final PauseTransition delay = new PauseTransition(Duration.millis(180));
    private DocumentBatch.Template model;
    private ExcelRows.Entry entry;
    private String unavailable = "";
    private boolean active;
    private Task<Rendered> task;
    private byte[] pdf;
    private int pageIndex;
    private int pageCount;

    private record Rendered(byte[] pdf, DocumentPreview.Page page) {}

    DocumentPreviewPane() {
        title.getStyleClass().add("field-label");
        title.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(title, Priority.ALWAYS);
        var header = new HBox(10, title, enlarge);
        header.setAlignment(Pos.CENTER_LEFT);
        header.getStyleClass().add("preview-toolbar");

        message.setWrapText(true);
        message.getStyleClass().add("help");
        var view = pageView(image, message);
        VBox.setVgrow(view, Priority.ALWAYS);
        previous.setAccessibleText("Página anterior");
        next.setAccessibleText("Próxima página");
        var navigation = new HBox(10, previous, pages, next);
        navigation.setAlignment(Pos.CENTER);
        navigation.getStyleClass().add("preview-toolbar");
        navigation.visibleProperty().bind(pages.textProperty().isNotEmpty());
        navigation.managedProperty().bind(navigation.visibleProperty());
        previous.setOnAction(event -> requestPage(pageIndex - 1));
        next.setOnAction(event -> requestPage(pageIndex + 1));
        enlarge.setOnAction(event -> openLargerPage());
        delay.setOnFinished(event -> loadPage());
        getChildren().addAll(header, view, navigation);
        updateActions(false);
    }

    void show(DocumentBatch.Template template, ExcelRows.Entry record, String feedback) {
        if (model == template && Objects.equals(entry, record) && unavailable.equals(feedback)) {
            return;
        }
        cancelPending();
        model = template;
        entry = record;
        unavailable = feedback;
        pdf = null;
        pageIndex = 0;
        pageCount = 0;
        image.setImage(null);
        title.setText(record == null ? "Prévia do documento" : "Prévia da linha " + record.line());
        if (active && canPreview()) {
            requestPage(0);
        } else {
            message.setText(feedback);
            updateActions(false);
        }
    }

    void setActive(boolean value) {
        if (active == value) {
            return;
        }
        active = value;
        if (!active) {
            cancelPending();
        } else if (canPreview() && image.getImage() == null) {
            requestPage(pageIndex);
        }
    }

    private boolean canPreview() {
        return model != null && entry != null;
    }

    private void requestPage(int index) {
        cancelPending();
        pageIndex = index;
        image.setImage(null);
        message.setText("Preparando a prévia…");
        updateActions(true);
        delay.playFromStart();
    }

    private void loadPage() {
        final var source = model;
        final var record = entry;
        final var cached = pdf;
        final int index = pageIndex;
        var worker = new Task<Rendered>() {
            @Override
            protected Rendered call() throws IOException {
                byte[] contents = cached == null ? DocumentPreview.createPdf(source, record) : cached;
                return new Rendered(contents, DocumentPreview.render(contents, index));
            }
        };
        task = worker;
        worker.setOnSucceeded(event -> {
            if (task != worker) {
                return;
            }
            task = null;
            var result = worker.getValue();
            pdf = result.pdf();
            pageCount = result.page().total();
            image.setImage(new Image(new ByteArrayInputStream(result.page().png())));
            message.setText("");
            updateActions(false);
        });
        worker.setOnFailed(event -> {
            if (task == worker) {
                task = null;
                var error = worker.getException();
                System.getLogger(getClass().getName()).log(System.Logger.Level.WARNING, "Falha ao gerar prévia", error);
                message.setText(error instanceof IOException
                        ? "Não foi possível abrir a prévia. " + error.getMessage()
                        : "Não foi possível abrir a prévia deste registro.");
                updateActions(false);
            }
        });
        new Thread(worker, "doc-manager-preview").start();
    }

    private void updateActions(boolean loading) {
        enlarge.setDisable(image.getImage() == null);
        pages.setText(pageCount > 1 ? (pageIndex + 1) + " de " + pageCount : "");
        previous.setDisable(loading || pageIndex <= 0);
        next.setDisable(loading || pageIndex + 1 >= pageCount);
    }

    private void cancelPending() {
        delay.stop();
        if (task != null) {
            task.cancel();
            task = null;
        }
    }

    private void openLargerPage() {
        var dialog = new Dialog<Void>();
        dialog.initOwner(getScene().getWindow());
        dialog.initModality(Modality.WINDOW_MODAL);
        dialog.setTitle(title.getText());
        dialog.setResizable(true);
        var pane = dialog.getDialogPane();
        pane.getStylesheets().addAll(getScene().getStylesheets());
        var enlarged = pageView(new ImageView(image.getImage()), new Label());
        enlarged.setPrefViewportWidth(Math.min(690, getScene().getWidth() - 70));
        enlarged.setPrefViewportHeight(Math.max(310, getScene().getHeight() - 55));
        pane.setContent(enlarged);
        pane.getButtonTypes().add(new ButtonType("Fechar", ButtonBar.ButtonData.CANCEL_CLOSE));
        dialog.show();
    }

    private static ScrollPane pageView(ImageView image, Label message) {
        var surface = new StackPane(image, message);
        surface.setPadding(new Insets(12));
        surface.setMinSize(0, 0);
        var view = new ScrollPane(surface);
        view.setMinSize(0, 0);
        view.setFitToWidth(true);
        view.setFitToHeight(true);
        view.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        view.getStyleClass().add("preview-page");
        image.setPreserveRatio(true);
        image.setSmooth(true);
        image.fitWidthProperty().bind(Bindings.createDoubleBinding(
                () -> Math.max(1, view.getViewportBounds().getWidth() - 24), view.viewportBoundsProperty()));
        image.fitHeightProperty().bind(Bindings.createDoubleBinding(
                () -> Math.max(1, view.getViewportBounds().getHeight() - 24), view.viewportBoundsProperty()));
        message.visibleProperty().bind(message.textProperty().isNotEmpty());
        message.managedProperty().bind(message.visibleProperty());
        return view;
    }
}
