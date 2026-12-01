package edu.image.majic;

import edu.image.majic.view.ImageMajicApplication;
import javafx.application.Application;
import org.bytedeco.javacpp.Loader;
import org.bytedeco.opencv.opencv_java;
import org.opencv.core.Core;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

public class Launcher {
    public static final Path MODELS_DIR = Path.of("models");
    public static final String DETECTOR_MODEL = "face_detection_yunet_2023mar.onnx";
    public static final String RECOGNIZER_MODEL = "face_recognition_sface_2021dec.onnx";
    private static final String ZOO_URL = "https://github.com/opencv/opencv_zoo/raw/main/models/";

    public static void main(String[] args) {
        Application.launch(ImageMajicApplication.class, args);
    }

    // вызывается из Application.init(): OpenCV тянет GTK2 (highgui), поэтому грузится после старта JavaFX (GTK3)
    public static void prepare() throws IOException, InterruptedException {
        Loader.load(opencv_java.class);
        System.out.println("Initialized OpenCV version " + Core.getVersionString());
        ensureModel(DETECTOR_MODEL, ZOO_URL + "face_detection_yunet/" + DETECTOR_MODEL);
        ensureModel(RECOGNIZER_MODEL, ZOO_URL + "face_recognition_sface/" + RECOGNIZER_MODEL);
    }

    // скачивание модели, если её нет в папке models
    private static void ensureModel(String name, String url) throws IOException, InterruptedException {
        Path target = MODELS_DIR.resolve(name);
        if (Files.exists(target) && Files.size(target) > 0) return;
        Files.createDirectories(MODELS_DIR);
        System.out.println("Downloading " + url);
        HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.ALWAYS).build();
        HttpResponse<InputStream> response = client.send(HttpRequest.newBuilder(URI.create(url)).build(),
                HttpResponse.BodyHandlers.ofInputStream());
        if (response.statusCode() != 200) throw new IOException("HTTP " + response.statusCode() + " for " + url);
        Path tmp = MODELS_DIR.resolve(name + ".part");
        try (InputStream in = response.body()) {
            Files.copy(in, tmp, StandardCopyOption.REPLACE_EXISTING);
        }
        Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
        System.out.println("Saved " + target.toAbsolutePath() + " (" + Files.size(target) + " bytes)");
    }
}
