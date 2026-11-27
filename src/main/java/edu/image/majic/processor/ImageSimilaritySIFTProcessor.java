package edu.image.majic.processor;

import edu.image.majic.model.ImageWithFeatures;
import org.opencv.core.*;
import org.opencv.features2d.DescriptorMatcher;
import org.opencv.features2d.SIFT;
import org.opencv.imgcodecs.Imgcodecs;

import java.awt.event.WindowFocusListener;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import org.opencv.core.Mat;

public class ImageSimilaritySIFTProcessor {
    private List<File> imageFiles = new ArrayList<>();
    private List<ImageWithFeatures> imageFeatures = new ArrayList<>();
    private List<ImageWithFeatures> mostSimilar = new ArrayList<>();

    private final static SIFT sift = SIFT.create();
    private final static DescriptorMatcher matcher = DescriptorMatcher.create(DescriptorMatcher.FLANNBASED);

    public ImageSimilaritySIFTProcessor() {
    }



    public ImageSimilaritySIFTProcessor(List<File> images) {
        this();
        this.addImages(images);
    }

    public void addImages(List<File> images) {
        imageFiles.addAll(images);

        List<File> notAvailable = new ArrayList<>();
        for (File file : imageFiles) {
            if (file == null || !file.exists()) {
                notAvailable.add(file);
                continue;
            }
            try {
                byte[] imageBytes = Files.readAllBytes(file.toPath());
                MatOfByte matOfByte = new MatOfByte(imageBytes);
                Mat image = Imgcodecs.imdecode(matOfByte, Imgcodecs.IMREAD_UNCHANGED);
                System.out.println("Loaded file " + file.getAbsolutePath());

                MatOfKeyPoint keypoints = new MatOfKeyPoint();
                Mat descriptors = new Mat();
                sift.detectAndCompute(image, new Mat(), keypoints, descriptors);
                imageFeatures.add(new ImageWithFeatures(file.getName(), keypoints, descriptors, image));


            } catch (IOException e) {
                System.out.println("Error reading file " + file.toPath());
                notAvailable.add(file);
                continue;
            }

        }
        imageFiles.removeAll(notAvailable);
    }

    public void findMostSimilar(){
        double maxSimilarityScore = -1.0;
        for (int i = 0; i < imageFeatures.size(); i++) {
            for (int j = i + 1; j < imageFeatures.size(); j++) {
                ImageWithFeatures imgA = imageFeatures.get(i);
                ImageWithFeatures imgB = imageFeatures.get(j);

                double score = calculateSimilarity(imgA, imgB);
                System.out.printf("Сходство %s и %s: %.2f%%%n", imgA.name(), imgB.name(), score * 100);

                if (score > maxSimilarityScore) {
                    maxSimilarityScore = score;
                    mostSimilar.clear();
                    mostSimilar.add(imgA);
                    mostSimilar.add(imgB);
                }
            }
        }
    }

    public Mat getMostSimilarImages(){
        if (mostSimilar.isEmpty()) return null;
        Mat combined = new Mat();
        List<Mat> images = mostSimilar.stream().map(ImageWithFeatures::image).toList();
        Core.hconcat(images, combined);
        return combined;
    }


    public int imagesCount(){
        return imageFiles.size();
    }

    public void clear() {
        imageFiles = new ArrayList<>();
        imageFeatures = new ArrayList<>();
        mostSimilar = new ArrayList<>();
    }



    private static double calculateSimilarity(ImageWithFeatures imgA, ImageWithFeatures imgB) {
        if (imgA.descriptors().empty() || imgB.descriptors().empty()) {
            return 0.0;
        }

        // Ищем 2 ближайших соседа для каждой точки (k = 2)
        List<MatOfDMatch> knnMatches = new ArrayList<>();
        matcher.knnMatch(imgA.descriptors(), imgB.descriptors(), knnMatches, 2);

        // Фильтрация по тесту Лоу (Lowe's ratio test)
        float ratioThresh = 0.75f;
        int goodMatchesCount = 0;

        for (MatOfDMatch matOfDMatch : knnMatches) {
            DMatch[] matches = matOfDMatch.toArray();
            if (matches.length >= 2) {
                if (matches[0].distance < ratioThresh * matches[1].distance) {
                    goodMatchesCount++;
                }
            }
        }

        // Нормализуем результат по минимальному количеству ключевых точек из двух картинок
        int minKeypoints = Math.min(imgA.descriptors().rows(), imgB.descriptors().rows());
        return (double) goodMatchesCount / minKeypoints;
    }
}
