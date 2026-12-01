package edu.image.majic.controller;

import edu.image.majic.model.ImageModel;
import edu.image.majic.processor.VideoProcessor;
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
import javafx.util.converter.IntegerStringConverter;
import org.opencv.core.Mat;
import org.opencv.core.MatOfByte;
import org.opencv.core.MatOfInt;
import org.opencv.imgcodecs.Imgcodecs;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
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


    private final VideoProcessor videoProcessor = new VideoProcessor();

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
        videoProcessor.clear();;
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
                if (value >= 1 && value <= maxValue) {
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


    public void onRegisterFace() {

    }

    public void onOpenVideo() {

    }

    public void onOpenCamera( ) {
        videoProcessor.loadCamera(Integer.parseInt(cameraIdTextField.getText()));
    }

    public void onListSavedFaces() {

    }
}
