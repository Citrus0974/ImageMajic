package edu.image.majic.controller;

import edu.image.majic.model.FaceModel;
import edu.image.majic.model.FaceModel.FaceProfile;
import edu.image.majic.processor.VideoProcessor;
import javafx.beans.binding.Bindings;
import javafx.beans.property.DoubleProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.geometry.Insets;
import javafx.scene.control.*;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Window;
import javafx.util.converter.IntegerStringConverter;

import java.io.File;
import java.io.IOException;
import java.util.Optional;
import java.util.function.UnaryOperator;

public class MainWindowController {


    @FXML
    private Label scaleLabel;

    @FXML
    private TextField cameraIdTextField;

    @FXML
    private ImageView imageView;
    @FXML
    private ScrollPane imageScrollPane;


    private final FaceModel faceModel = new FaceModel();
    private final VideoProcessor videoProcessor = new VideoProcessor(faceModel);

    private final DoubleProperty currentImageZoomProperty = new SimpleDoubleProperty(1.0);
    private double imageOriginalWidth = 0;
    private double imageOriginalHeight = 0;

    @FXML
    public void initialize() {
        scaleLabel.textProperty().bind(Bindings.createStringBinding(() -> {
            int scale = (int) Math.round(currentImageZoomProperty.get() * 100);
            return "Scale: " + scale + "%";
        }, currentImageZoomProperty));

        imageScrollPane.viewportBoundsProperty().addListener((obs, oldVal, newVal) -> {
            if (imageView.getImage() != null) {
                adjustAfterResize();
            }
        });

        imageScrollPane.addEventFilter(ScrollEvent.SCROLL, event -> {
            if (event.isControlDown()) {
                event.consume();
                double delta = event.getDeltaY() > 0 ? 0.1 : -0.1;
                zoomImage(delta);
            }
        });

        imageView.imageProperty().bind(videoProcessor.currentFrameProperty());
        // новый источник видео - запомнить размер кадра и вписать в окно
        videoProcessor.currentFrameProperty().addListener((obs, oldImg, img) -> {
            if (img == null) return;
            imageOriginalWidth = img.getWidth();
            imageOriginalHeight = img.getHeight();
            fitImageToViewport();
            centerImageToViewport();
        });
        // пауза/продолжение по клику на кадре
        imageView.setOnMouseClicked(e -> {
            if (!e.isStillSincePress()) return;
            if (videoProcessor.isPaused()) videoProcessor.play();
            else videoProcessor.pause();
        });
        cameraIdTextField.setTextFormatter(getDefaultNumberTextFormatter(10, 0));
    }

    @FXML
    public void onScalePlus() {
        zoomImage(0.1);
    }

    @FXML
    public void onScaleMinus() {
        zoomImage(-0.1);
    }

    @FXML
    public void onScaleFit() {
        fitImageToViewport();
        centerImageToViewport();
    }

    @FXML
    public void onScale100() {
        if (imageView.getImage() == null) return;
        currentImageZoomProperty.set(1.0);
        imageView.setFitWidth(imageOriginalWidth);
        imageView.setFitHeight(imageOriginalHeight);
        centerImageToViewport();
    }


    @FXML
    public void onResetAll() {

        resetUiControls();
        videoProcessor.clear();
        fitImageToViewport();
        centerImageToViewport();
    }

    private TextFormatter<Integer> getOddNumberTextFormatter(int maxValue, int defaultValue) {
        return new TextFormatter<>(new IntegerStringConverter(), defaultValue, change -> {
            String newText = change.getControlNewText();
            if (newText.isEmpty()) {
                return change;
            }
            if (!newText.matches("\\d+")) {
                return null;
            }
            try {
                long value = Long.parseLong(newText);
                if (value >= 1 && value <= maxValue && value % 2 != 0) {
                    return change;
                }
            } catch (NumberFormatException e) {
                return null;
            }
            return null;
        });
    }

    private TextFormatter<Integer> getDefaultNumberTextFormatter(int maxValue, int defaultValue) {
        UnaryOperator<TextFormatter.Change> filter = change -> {
            String newText = change.getControlNewText();
            if (newText.isEmpty()) {
                return change;
            }
            if (newText.matches("\\d+")) {
                int value = Integer.parseInt(newText);
                if (value >= 0 && value <= maxValue) {
                    return change;
                }
            }
            return null;
        };
        return new TextFormatter<>(new IntegerStringConverter(), defaultValue, filter);
    }

    @FXML
    private void fitImageToViewport() {
        if (imageView.getImage() == null) return;

        double viewportWidth = imageScrollPane.getViewportBounds().getWidth();
        double viewportHeight = imageScrollPane.getViewportBounds().getHeight();

        double scaleX = viewportWidth / imageOriginalWidth;
        double scaleY = viewportHeight / imageOriginalHeight;
        currentImageZoomProperty.set(Math.min(scaleX, scaleY));

        imageView.setFitWidth(imageOriginalWidth * currentImageZoomProperty.get());
        imageView.setFitHeight(imageOriginalHeight * currentImageZoomProperty.get());

        imageView.setTranslateX(0);
        imageView.setTranslateY(0);
    }

    public void centerImageToViewport() {
        if (imageView.getImage() == null) return;

        double scaledWidth = imageView.getFitWidth();
        double scaledHeight = imageView.getFitHeight();

        double viewportWidth = imageScrollPane.getViewportBounds().getWidth();
        double viewportHeight = imageScrollPane.getViewportBounds().getHeight();

        boolean needCenterX = scaledWidth <= viewportWidth;
        boolean needCenterY = scaledHeight <= viewportHeight;

        if (needCenterX && needCenterY) {
            // Если изображение меньше viewport по обеим осям - центрируем через Pane
            imageView.setTranslateX((viewportWidth - scaledWidth) / 2);
            imageView.setTranslateY((viewportHeight - scaledHeight) / 2);

            // Отключаем скроллинг
            imageScrollPane.setHvalue(0.5);
            imageScrollPane.setVvalue(0.5);
        } else if (needCenterX) {
            // Только по горизонтали
            imageView.setTranslateX((viewportWidth - scaledWidth) / 2);
            imageView.setTranslateY(0);
            imageScrollPane.setHvalue(0.5);
        } else if (needCenterY) {
            // Только по вертикали
            imageView.setTranslateX(0);
            imageView.setTranslateY((viewportHeight - scaledHeight) / 2);
            imageScrollPane.setVvalue(0.5);
        } else {
            // Изображение больше viewport - сбрасываем translate
            imageView.setTranslateX(0);
            imageView.setTranslateY(0);
        }
    }

    private void adjustAfterResize() {
        if (imageView.getImage() == null) return;

        double viewportWidth = imageScrollPane.getViewportBounds().getWidth();
        double viewportHeight = imageScrollPane.getViewportBounds().getHeight();

        double scaledWidth = imageView.getFitWidth();
        double scaledHeight = imageView.getFitHeight();

        boolean isSmallerThanViewport = scaledWidth < viewportWidth && scaledHeight < viewportHeight;

        if (isSmallerThanViewport) {
            centerImageToViewport();
        } else {
            double hValue = imageScrollPane.getHvalue();
            double vValue = imageScrollPane.getVvalue();

            // Сбрасываем translate, если они мешают
            if (scaledWidth < viewportWidth) {
                imageView.setTranslateX((viewportWidth - scaledWidth) / 2);
            } else {
                imageView.setTranslateX(0);
            }

            if (scaledHeight < viewportHeight) {
                imageView.setTranslateY((viewportHeight - scaledHeight) / 2);
            } else {
                imageView.setTranslateY(0);
            }

            // Восстанавливаем позиции скролла
            imageScrollPane.setHvalue(hValue);
            imageScrollPane.setVvalue(vValue);
        }
    }

    private void zoomImage(double delta) {
        if (imageView.getImage() == null) return;

        double viewportWidth = imageScrollPane.getViewportBounds().getWidth();
        double viewportHeight = imageScrollPane.getViewportBounds().getHeight();
        double scaledWidth = imageView.getFitWidth();
        double scaledHeight = imageView.getFitHeight();

        double centerX = (scaledWidth * imageScrollPane.getHvalue()) + viewportWidth / 2;
        double centerY = (scaledHeight * imageScrollPane.getVvalue()) + viewportHeight / 2;

        double newZoom = currentImageZoomProperty.get() + delta;
        if (newZoom < 0.01 || newZoom > 20) return;
        System.out.println("new scale " + currentImageZoomProperty.get());
        currentImageZoomProperty.set(newZoom);
        imageView.setFitWidth(imageOriginalWidth * currentImageZoomProperty.get());
        imageView.setFitHeight(imageOriginalHeight * currentImageZoomProperty.get());

        double newScaledWidth = imageView.getFitWidth();
        double newScaledHeight = imageView.getFitHeight();

        if (newScaledWidth <= viewportWidth && newScaledHeight <= viewportHeight) {
            centerImageToViewport();
        } else {
            // Восстанавливаем позицию скролла относительно центра
            double newHValue = (centerX - viewportWidth / 2) / newScaledWidth;
            double newVValue = (centerY - viewportHeight / 2) / newScaledHeight;

            // Ограничиваем значения
            newHValue = Math.max(0, Math.min(1, newHValue));
            newVValue = Math.max(0, Math.min(1, newVValue));

            imageScrollPane.setHvalue(newHValue);
            imageScrollPane.setVvalue(newVValue);

            imageView.setTranslateX(0);
            imageView.setTranslateY(0);
        }
    }



    private void resetUiControls() {

    }


    @FXML
    public void onRegisterFace() {
        FileChooser chooser = createFileChooser("Select photo with one face", "../Photo",
                new FileChooser.ExtensionFilter("Images", "*.png", "*.jpg", "*.jpeg", "*.bmp", "*.webp",
                        "*.PNG", "*.JPG", "*.JPEG"));
        File file = chooser.showOpenDialog(getWindow());
        if (file == null) return;

        String defaultName = file.getName().replaceFirst("\\.[^.]+$", "");
        TextInputDialog nameDialog = new TextInputDialog(defaultName);
        nameDialog.initOwner(getWindow());
        nameDialog.setTitle("Register face");
        nameDialog.setHeaderText("Enter the name for " + file.getName());
        nameDialog.setContentText("Name:");
        Optional<String> name = nameDialog.showAndWait();
        if (name.isEmpty()) return;

        try {
            FaceProfile profile = faceModel.register(name.get(), file);
            Alert alert = new Alert(Alert.AlertType.INFORMATION, "Face \"" + profile.name() + "\" saved to database");
            alert.initOwner(getWindow());
            alert.setHeaderText("Face registered");
            alert.setGraphic(createThumbnail(profile, 112));
            alert.showAndWait();
        } catch (IllegalArgumentException e) {
            showError("Invalid input", e.getMessage());
        } catch (IOException e) {
            showError("File error", e.getMessage());
        }
    }

    @FXML
    public void onListSavedFaces() {
        ListView<FaceProfile> listView = new ListView<>(FXCollections.observableArrayList(faceModel.getProfiles()));
        listView.setPrefSize(420, 500);
        listView.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(FaceProfile item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setGraphic(null);
                } else {
                    setText(item.name() + "\n(" + item.source() + ")");
                    setGraphic(createThumbnail(item, 64));
                }
            }
        });

        Button deleteButton = new Button("Delete selected");
        deleteButton.disableProperty().bind(listView.getSelectionModel().selectedItemProperty().isNull());
        deleteButton.setOnAction(e -> {
            FaceProfile selected = listView.getSelectionModel().getSelectedItem();
            try {
                faceModel.delete(selected);
                listView.getItems().remove(selected);
            } catch (IOException ex) {
                showError("File error", ex.getMessage());
            }
        });

        VBox content = new VBox(10, new Label("Saved faces: "), listView, deleteButton);
        ((Label) content.getChildren().getFirst()).textProperty().bind(
                Bindings.size(listView.getItems()).asString("Saved faces: %d"));
        content.setPadding(new Insets(10));

        Dialog<Void> dialog = new Dialog<>();
        dialog.initOwner(getWindow());
        dialog.setTitle("Face database");
        dialog.getDialogPane().setContent(content);
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
        dialog.showAndWait();
    }

    @FXML
    public void onOpenVideo() {
        FileChooser chooser = createFileChooser("Open video", "../Video",
                new FileChooser.ExtensionFilter("Video", "*.mp4", "*.MP4", "*.avi", "*.mkv", "*.mov", "*.MOV", "*.webm"));
        File file = chooser.showOpenDialog(getWindow());
        if (file == null) return;
        videoProcessor.loadFile(file);
        videoProcessor.play();
    }

    @FXML
    public void onOpenCamera() {
        String text = cameraIdTextField.getText();
        videoProcessor.loadCamera(text == null || text.isEmpty() ? 0 : Integer.parseInt(text));
        videoProcessor.play();
    }

    private FileChooser createFileChooser(String title, String initialDir, FileChooser.ExtensionFilter filter) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(title);
        chooser.getExtensionFilters().addAll(filter, new FileChooser.ExtensionFilter("All files", "*.*"));
        File dir = new File(initialDir);
        if (dir.isDirectory()) chooser.setInitialDirectory(dir.getAbsoluteFile());
        return chooser;
    }

    private ImageView createThumbnail(FaceProfile profile, int size) {
        ImageView view = new ImageView();
        File file = profile.thumbnail().toFile();
        if (file.exists()) view.setImage(new Image(file.toURI().toString(), size, size, true, true));
        view.setFitWidth(size);
        view.setFitHeight(size);
        return view;
    }

    private void showError(String header, String message) {
        Alert alert = new Alert(Alert.AlertType.ERROR, message);
        alert.initOwner(getWindow());
        alert.setHeaderText(header);
        alert.showAndWait();
    }

    private Window getWindow() {
        return imageView.getScene().getWindow();
    }
}
