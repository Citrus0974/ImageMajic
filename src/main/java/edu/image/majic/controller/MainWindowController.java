package edu.image.majic.controller;

import edu.image.majic.model.ImageModel;
import edu.image.majic.processor.ImageSimilaritySIFTProcessor;
import edu.image.majic.processor.VideoBackgroundProcessor;
import edu.image.majic.util.ImageUtils;
import javafx.beans.binding.Bindings;
import javafx.beans.property.DoubleProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import org.opencv.core.Mat;
import org.opencv.core.MatOfByte;
import org.opencv.core.MatOfInt;
import org.opencv.imgcodecs.Imgcodecs;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;

public class MainWindowController {


    @FXML
    private Label scaleLabel;
    @FXML
    private Button grayscaleButton;

    @FXML
    private CheckBox opticalFlowCheckbox;
    @FXML
    private CheckBox replaceBackgroundCHeckbox;
    @FXML
    private CheckBox blurCheckbox;
    @FXML
    private Slider blurStrengthSlider;

    @FXML
    private ImageView imageView;
    @FXML
    private ScrollPane imageScrollPane;

    @FXML
    private ImageView imageViewVideo;

    private final ImageSimilaritySIFTProcessor siftProcessor = new ImageSimilaritySIFTProcessor();
    private final VideoBackgroundProcessor videoProcessor = new VideoBackgroundProcessor();
    private final ImageModel imageModel = new ImageModel();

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

        imageViewVideo.imageProperty().bind(videoProcessor.currentFrameProperty());
        opticalFlowCheckbox.selectedProperty().addListener((obs, oldVal, newVal) -> {
            videoProcessor.setIsDrawOpticalFlowEnabled(newVal);
        });
        replaceBackgroundCHeckbox.selectedProperty().addListener((obs, oldVal, newVal) ->{
            videoProcessor.setIsReplaceBackgroundEnabled(newVal);
        });
        blurCheckbox.selectedProperty().addListener((obs, oldVal, newVal) -> {
            videoProcessor.setBlurEnabled(newVal);
//            blurStrengthSlider.setDisable(!newVal);
        });
        blurStrengthSlider.valueProperty().addListener((obs, oldval, newVal) ->{
            videoProcessor.setBlurStrength(newVal.intValue());
        });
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
        imageModel.reset();
        resetUiControls();

        siftProcessor.clear();
        videoProcessor.clear();

        reloadImage();
        fitImageToViewport();
        centerImageToViewport();
    }

    @FXML
    public void onRotateLeft() {
        imageModel.rotateLeft();
        reloadImage();
        fitImageToViewport();
        centerImageToViewport();
    }

    @FXML
    public void onRotateRight() {
        imageModel.rotateRight();
        reloadImage();
        fitImageToViewport();
        centerImageToViewport();
    }


    @FXML
    public void onOpenImage() {
        FileChooser fileChooser = new FileChooser();
        fileChooser.setTitle("Open image");
        fileChooser.getExtensionFilters().addAll(new FileChooser.ExtensionFilter("Image files",
                "*.jpg", "*.jpeg", "*.png", "*.bmp", "*.webp"));

        Stage stage = (Stage) imageView.getScene().getWindow();
        File selectedFile = fileChooser.showOpenDialog(stage);
        if (selectedFile != null) {
            boolean success = imageModel.loadImage(selectedFile);
            if (success) {
                displayMatImage(imageModel.getCurrentMat());
                fitImageToViewport();
                centerImageToViewport();
                resetUiControls();
            }
        }
    }

    @FXML
    public void onSaveImage() {
        if (imageModel.getCurrentMat() == null) return;
        FileChooser fileChooser = new FileChooser();
        fileChooser.setTitle("Save image");
        fileChooser.setInitialFileName(imageModel.getCurrentFile().getName());
        fileChooser.getExtensionFilters().addAll(
                new FileChooser.ExtensionFilter("JPEG Image (*.jpg)", "*.jpg"),
                new FileChooser.ExtensionFilter("PNG Image (*.png)", "*.png")
        );

        Stage stage = (Stage) imageView.getScene().getWindow();
        File saveFile = fileChooser.showSaveDialog(stage);

        MatOfInt params;
        String ext;
        if (saveFile != null) {
            String path = saveFile.getAbsolutePath();
            Mat matToSave = imageModel.getCurrentMat();
            if (path.endsWith(".jpg") || path.endsWith(".jpeg")) {
                int quality = showCompressionDialog("jpg");
                if (quality == -1) return;
                params = new MatOfInt(Imgcodecs.IMWRITE_JPEG_QUALITY, quality);
                ext = ".jpg";
//                boolean success = Imgcodecs.imwrite(path, matToSave, params);
//                System.out.println("Saved JPG with quality: " + quality + " " + success);
            } else if (path.endsWith(".png")) {
                int quality = showCompressionDialog("png");
                if (quality == -1) return;
                params = new MatOfInt(Imgcodecs.IMWRITE_PNG_COMPRESSION, quality);
                ext = ".png";
//                boolean success = Imgcodecs.imwrite(path, matToSave, params);
//                System.out.println("Saved PNG with quality: " + quality + " " + success);
            } else {
                System.out.println("Error saving file: " + path);
                return;
            }

            MatOfByte buffer = new MatOfByte();
            boolean encoded = Imgcodecs.imencode(ext, matToSave, buffer, params);
            if (!encoded) {
                System.out.println("Failed to encode to " + ext);
                buffer.release();
                return;
            }

            try {
                Files.write(saveFile.toPath(), buffer.toArray());
                System.out.println("Saved " + ext + ": " + path);
            } catch (IOException e) {
                System.err.println("Error writing file: " + path + " : " + e.getMessage());
            } finally {
                buffer.release();
                params.release();
            }
        }
    }

    private int showCompressionDialog(String filetype) {
        Dialog<Integer> dialog = new Dialog<>();
        dialog.setTitle("Compression options");
        dialog.setHeaderText("Compression setting for " + filetype.toUpperCase());
        ButtonType okButtonType = new ButtonType("Save", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(okButtonType, ButtonType.CANCEL);
        Slider slider = new Slider();
        Label valueLabel = new Label();
        Label descriptionLabel = new Label();
        switch (filetype) {
            case "jpg", "jpeg" -> {
                slider.setMin(1);
                slider.setMax(100);
                slider.setValue(80);
                slider.setBlockIncrement(1);
                descriptionLabel.setText("JPEG quality:");
                valueLabel.setText("80%");
                slider.valueProperty().addListener((obs, oldVal, newVal) ->
                        valueLabel.setText(newVal.intValue() + "%"));
            }
            case "png" -> {
                slider.setMin(0);
                slider.setMax(9);
                slider.setValue(3);
                slider.setMajorTickUnit(1);
                slider.setMinorTickCount(0);
                slider.setSnapToTicks(true);
                descriptionLabel.setText("Lossless compression level: ");
                valueLabel.setText("3");
                slider.valueProperty().addListener((obs, oldVal, newVal) ->
                        valueLabel.setText(String.valueOf(newVal.intValue()))
                );
            }
            default -> {
                descriptionLabel.setText("Other formats settings are not supported");
            }
        }
        VBox vBox = new VBox(10);
//        vBox.setPadding(new Insets(20, 20, 20, 20));
        vBox.setAlignment(Pos.CENTER);
        slider.setMaxWidth(Double.MAX_VALUE);
        vBox.getChildren().addAll(descriptionLabel, slider, valueLabel);
        dialog.getDialogPane().setContent(vBox);

        dialog.setResultConverter(dialogButton -> {
            if (dialogButton == okButtonType) {
                return (int) slider.getValue();
            }
            return null;
        });
        var result = dialog.showAndWait();
        return result.orElse(-1);
    }


    private void displayMatImage(Mat mat) {
        Image displayImage = ImageUtils.matToJavaFXImage(mat);
        imageView.setImage(displayImage);

        imageOriginalWidth = displayImage.getWidth();
        imageOriginalHeight = displayImage.getHeight();

//        imageView.setTranslateX(0);
//        imageView.setTranslateY(0);
//        imageScrollPane.setHvalue(0.5);
//        imageScrollPane.setVvalue(0.5);
//
//        fitImageToViewport();
//        centerImageToViewport();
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

    private void reloadImage() {
        Mat mat = imageModel.getCurrentMat();
        if (mat == null) return;
        displayMatImage(mat);
    }


    private void resetUiControls() {
        grayscaleButton.setDisable(false);
    }

    public void onGrayscaleButton() {
        imageModel.convertToGrayscale();
        reloadImage();
        grayscaleButton.setDisable(true);
    }

    @FXML
    public void addImageToProcessSimilarity() {
        FileChooser fileChooser = new FileChooser();
        fileChooser.setTitle("Select image files to process similarity via SIFT descriptors");
        fileChooser.getExtensionFilters().addAll(new FileChooser.ExtensionFilter("Image files",
                "*.jpg", "*.jpeg", "*.png", "*.bmp", "*.webp"));

        Stage stage = (Stage) imageView.getScene().getWindow();
        List<File> selectedFiles = fileChooser.showOpenMultipleDialog(stage);

        if (selectedFiles == null || selectedFiles.isEmpty()) {
            return;
        }

        siftProcessor.addImages(selectedFiles);
//        siftProcessor.findMostSimilar();
        imageModel.setCurrentMat(siftProcessor.getAllImages());
        reloadImage();
        onScaleFit();
    }

    @FXML
    public void processFindSimilarImages() {
        siftProcessor.findMostSimilar();
        imageModel.setCurrentMat(siftProcessor.getMostSimilarImages());
        reloadImage();
        onScaleFit();
    }

    @FXML
    public void displayAllImagesToProcessSimilarity() {
        imageModel.setCurrentMat(siftProcessor.getAllImages());
        reloadImage();
        onScaleFit();
    }

    @FXML
    public void onOpenVideoFile(){
        FileChooser fileChooser = new FileChooser();
        fileChooser.setTitle("Select a video file");
        fileChooser.getExtensionFilters().add(
                new FileChooser.ExtensionFilter("Video file", "*.mp4", "*.avi", "*.mkv", "*.mov")
        );

        File selectedFile = fileChooser.showOpenDialog(imageViewVideo.getScene().getWindow());
        if (selectedFile != null) {
            videoProcessor.loadFile(selectedFile);
            videoProcessor.play(); // Автозапуск после открытия (по желанию)
        }
    }

    @FXML
    private void onPlayClicked() {
        videoProcessor.play();
    }

    @FXML
    private void onPauseClicked() {
        videoProcessor.pause();
    }

    @FXML
    private void onStopClicked() {
        videoProcessor.stop();
    }

    public void onOpenBackgroundFile() {
        FileChooser fileChooser = new FileChooser();
        fileChooser.setTitle("Select a background image file");
        fileChooser.getExtensionFilters().add(
                new FileChooser.ExtensionFilter("Image file", "*.jpg", "*.jpeg", "*.png", "*.webp")
        );

        File selectedFile = fileChooser.showOpenDialog(imageViewVideo.getScene().getWindow());
        if (selectedFile != null) {
            videoProcessor.loadBackground(selectedFile);
        }
    }
}
