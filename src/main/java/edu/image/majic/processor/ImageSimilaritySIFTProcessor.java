package edu.image.majic.processor;

import edu.image.majic.model.ImageWithFeatures;
import org.opencv.core.*;
import org.opencv.features2d.DescriptorMatcher;
import org.opencv.features2d.SIFT;
import org.opencv.imgcodecs.Imgcodecs;
import org.opencv.imgproc.Imgproc;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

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

        for (File file : images) {
            if (file == null || !file.exists()) {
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
                imageFiles.add(file);
                imageFeatures.add(new ImageWithFeatures(file.getName(), keypoints, descriptors, image));
            } catch (IOException e) {
                System.out.println("Error reading file " + file.toPath());
            }
        }
    }

    public void findMostSimilar() {
        if (imageFeatures.size() < 3) {
            return;
        }
        double maxSimilarityScore = -1.0;
        for (int i = 0; i < imageFeatures.size(); i++) {
            for (int j = i + 1; j < imageFeatures.size(); j++) {
                ImageWithFeatures imgA = imageFeatures.get(i);
                ImageWithFeatures imgB = imageFeatures.get(j);

                double score = calculateSimilarity(imgA, imgB);
                System.out.printf("Similarity of \"%s\" and \"%s\":  %.2f%%%n", imgA.name(), imgB.name(), score * 100);

                if (score > maxSimilarityScore) {
                    maxSimilarityScore = score;
                    mostSimilar.clear();
                    mostSimilar.add(imgA);
                    mostSimilar.add(imgB);
                }
            }
        }
    }

    public Mat getMostSimilarImages() {
        if (mostSimilar.isEmpty()) return null;
        Mat combined = new Mat();
        List<Mat> images = standardizeMats(mostSimilar);
        Core.hconcat(images, combined);
        return combined;
    }

    public Mat getAllImages() {
        if (imageFeatures.isEmpty()) return null;
        Mat combined = new Mat();
        List<Mat> images = standardizeMats(imageFeatures);
        Core.hconcat(images, combined);
        return combined;
    }

    private List<Mat> standardizeMats(List<ImageWithFeatures> imagesWithFeatures) {
        List<Mat> images = new ArrayList<>();
        int targetHeight = imagesWithFeatures.stream().map(ImageWithFeatures::image)
                .mapToInt(Mat::rows)
                .max()
                .orElse(100);

        for (ImageWithFeatures imF : imagesWithFeatures) {
            Mat src = imF.image();
            Mat processed = new Mat();
            if (src.channels() == 1) {
                Imgproc.cvtColor(src, processed, Imgproc.COLOR_GRAY2BGR);
            } else if (src.channels() == 4) {
                Imgproc.cvtColor(src, processed, Imgproc.COLOR_BGRA2BGR);
            } else {
                src.copyTo(processed);
            }

            if (processed.depth() != CvType.CV_8U) {
                processed.convertTo(processed, CvType.CV_8U);
            }

            if (processed.rows() != targetHeight) {
                double scale = (double) targetHeight / processed.rows();
                int newWidth = (int) Math.round(processed.cols() * scale);
                Mat resized = new Mat();
                Imgproc.resize(processed, resized, new Size(newWidth, targetHeight), 0, 0, Imgproc.INTER_AREA);

                processed.release();
                processed = resized;
            }

            images.add(processed);
        }
        return images;
    }


    public int imagesCount() {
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
