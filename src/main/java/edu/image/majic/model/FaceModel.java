package edu.image.majic.model;

import edu.image.majic.processor.FaceDetectionProcessor;
import edu.image.majic.processor.FaceDetectionProcessor.DetectedFace;
import org.opencv.core.Mat;
import org.opencv.core.MatOfByte;
import org.opencv.imgcodecs.Imgcodecs;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

// База лиц: профили хранятся в faces/faces.csv, миниатюры - в faces/<id>.png
public class FaceModel {
    public static final Path FACES_DIR = Path.of("faces");
    private static final Path DB_FILE = FACES_DIR.resolve("faces.csv");
    private static final long MAX_FILE_SIZE = 20L * 1024 * 1024;

    public record FaceProfile(long id, String name, String source, float[] feature) {
        public Path thumbnail() {
            return FACES_DIR.resolve(id + ".png");
        }
    }

    public record Match(FaceProfile profile, double similarity) {
        public boolean isKnown() {
            return profile != null && similarity >= FaceDetectionProcessor.COSINE_THRESHOLD;
        }
    }

    private final List<FaceProfile> profiles = new CopyOnWriteArrayList<>();
    private final FaceDetectionProcessor processor = new FaceDetectionProcessor();

    public FaceModel() {
        load();
    }

    public List<FaceProfile> getProfiles() {
        return List.copyOf(profiles);
    }

    // регистрация лица с фото; при ошибке валидации - IllegalArgumentException с описанием
    public FaceProfile register(String name, File file) throws IOException {
        name = name == null ? "" : name.trim();
        if (name.isEmpty()) throw new IllegalArgumentException("Name is empty");
        if (!name.matches("[\\p{L}\\p{N} _.-]{1,40}"))
            throw new IllegalArgumentException("Name may contain only letters, digits, space, '_', '.', '-' (max 40)");
        if (file == null || !file.isFile()) throw new IllegalArgumentException("File not found");
        if (file.length() > MAX_FILE_SIZE) throw new IllegalArgumentException("File is larger than 20 MB");

        Mat image = Imgcodecs.imdecode(new MatOfByte(Files.readAllBytes(file.toPath())), Imgcodecs.IMREAD_COLOR);
        if (image.empty()) throw new IllegalArgumentException("File is not a supported image");
        if (image.cols() < 64 || image.rows() < 64) throw new IllegalArgumentException("Image is too small");

        List<DetectedFace> faces = processor.detect(image);
        if (faces.isEmpty()) throw new IllegalArgumentException("No face found in the image");
        if (faces.size() > 1)
            throw new IllegalArgumentException("Found " + faces.size() + " faces, the photo must contain exactly one");

        DetectedFace face = faces.getFirst();
        float[] feature = processor.extractFeature(image, face);
        Mat aligned = processor.alignCrop(image, face);

        long id = System.currentTimeMillis();
        Files.createDirectories(FACES_DIR);
        MatOfByte png = new MatOfByte();
        Imgcodecs.imencode(".png", aligned, png);
        FaceProfile profile = new FaceProfile(id, name, file.getName(), feature);
        Files.write(profile.thumbnail(), png.toArray());

        profiles.add(profile);
        save();
        image.release();
        aligned.release();
        System.out.println("Registered face " + name + " from " + file.getAbsolutePath());
        return profile;
    }

    public void delete(FaceProfile profile) throws IOException {
        profiles.removeIf(p -> p.id() == profile.id());
        Files.deleteIfExists(profile.thumbnail());
        save();
    }

    // поиск наиболее похожего профиля
    public Match findBestMatch(float[] feature) {
        FaceProfile best = null;
        double bestSimilarity = -1;
        for (FaceProfile p : profiles) {
            double s = FaceDetectionProcessor.cosine(feature, p.feature());
            if (s > bestSimilarity) {
                bestSimilarity = s;
                best = p;
            }
        }
        return new Match(best, bestSimilarity);
    }

    // формат строки: id;name;source;f1 f2 ... f128
    private void load() {
        if (!Files.exists(DB_FILE)) return;
        try {
            for (String line : Files.readAllLines(DB_FILE, StandardCharsets.UTF_8)) {
                String[] parts = line.split(";", 4);
                if (parts.length < 4) continue;
                String[] values = parts[3].trim().split(" ");
                float[] feature = new float[values.length];
                for (int i = 0; i < values.length; i++) feature[i] = Float.parseFloat(values[i]);
                profiles.add(new FaceProfile(Long.parseLong(parts[0]), parts[1], parts[2], feature));
            }
            System.out.println("Loaded " + profiles.size() + " face profiles");
        } catch (IOException | RuntimeException e) {
            System.out.println("Error reading face database: " + e.getMessage());
        }
    }

    private void save() throws IOException {
        Files.createDirectories(FACES_DIR);
        List<String> lines = new ArrayList<>();
        for (FaceProfile p : profiles) {
            StringBuilder sb = new StringBuilder();
            sb.append(p.id()).append(';').append(p.name()).append(';').append(p.source().replace(";", "_")).append(';');
            for (float v : p.feature()) sb.append(v).append(' ');
            lines.add(sb.toString().trim());
        }
        Files.write(DB_FILE, lines, StandardCharsets.UTF_8);
    }
}
