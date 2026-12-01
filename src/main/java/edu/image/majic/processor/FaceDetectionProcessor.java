package edu.image.majic.processor;

import edu.image.majic.Launcher;
import org.opencv.core.Core;
import org.opencv.core.Mat;
import org.opencv.core.Rect;
import org.opencv.core.Size;
import org.opencv.imgproc.Imgproc;
import org.opencv.objdetect.FaceDetectorYN;
import org.opencv.objdetect.FaceRecognizerSF;

import java.util.ArrayList;
import java.util.List;

// Обнаружение лиц (YuNet) и извлечение признаков (SFace)
public class FaceDetectionProcessor {
    // рекомендуемый порог косинусного сходства для SFace
    public static final double COSINE_THRESHOLD = 0.363;
    // максимальная ширина кадра, подаваемого в детектор
    private static final int DETECT_MAX_WIDTH = 640;

    private final FaceDetectorYN detector;
    private final FaceRecognizerSF recognizer;

    public record DetectedFace(Mat row, Rect box, float score) {
    }

    public FaceDetectionProcessor() {
        String det = Launcher.MODELS_DIR.resolve(Launcher.DETECTOR_MODEL).toAbsolutePath().toString();
        String rec = Launcher.MODELS_DIR.resolve(Launcher.RECOGNIZER_MODEL).toAbsolutePath().toString();
        detector = FaceDetectorYN.create(det, "", new Size(320, 320), 0.8f, 0.3f, 5000);
        recognizer = FaceRecognizerSF.create(rec, "");
    }

    // поиск лиц, координаты возвращаются в масштабе исходного изображения
    public List<DetectedFace> detect(Mat bgr) {
        double scale = Math.min(1.0, (double) DETECT_MAX_WIDTH / bgr.cols());
        Mat input = bgr;
        if (scale < 1.0) {
            input = new Mat();
            Imgproc.resize(bgr, input, new Size(), scale, scale, Imgproc.INTER_AREA);
        }
        detector.setInputSize(input.size());
        Mat faces = new Mat();
        detector.detect(input, faces);
        if (input != bgr) input.release();

        List<DetectedFace> result = new ArrayList<>();
        for (int i = 0; i < faces.rows(); i++) {
            Mat row = faces.row(i).clone();
            // столбцы 0..13 - рамка и 5 точек лица, 14 - уверенность
            Mat coords = row.colRange(0, 14);
            Core.multiply(coords, new org.opencv.core.Scalar(1.0 / scale), coords);
            float[] v = new float[15];
            row.get(0, 0, v);
            Rect box = new Rect((int) v[0], (int) v[1], (int) v[2], (int) v[3]);
            result.add(new DetectedFace(row, box, v[14]));
        }
        faces.release();
        return result;
    }

    // выравнивание лица и вектор признаков (128 значений, нормализованный)
    public float[] extractFeature(Mat bgr, DetectedFace face) {
        Mat aligned = new Mat();
        Mat feature = new Mat();
        recognizer.alignCrop(bgr, face.row(), aligned);
        recognizer.feature(aligned, feature);
        Core.normalize(feature, feature);
        float[] result = new float[(int) feature.total()];
        feature.get(0, 0, result);
        aligned.release();
        feature.release();
        return result;
    }

    // выровненное лицо 112x112 (для миниатюры профиля)
    public Mat alignCrop(Mat bgr, DetectedFace face) {
        Mat aligned = new Mat();
        recognizer.alignCrop(bgr, face.row(), aligned);
        return aligned;
    }

    // косинусное сходство нормализованных векторов
    public static double cosine(float[] a, float[] b) {
        double sum = 0;
        for (int i = 0; i < a.length; i++) sum += a[i] * b[i];
        return sum;
    }
}
