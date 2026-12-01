package edu.image.majic.processor;

import edu.image.majic.model.FaceModel;
import edu.image.majic.processor.FaceDetectionProcessor.DetectedFace;
import javafx.application.Platform;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.scene.image.Image;
import javafx.scene.image.PixelBuffer;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;
import org.bytedeco.ffmpeg.global.avutil;
import org.bytedeco.javacv.FFmpegFrameGrabber;
import org.bytedeco.javacv.Frame;
import org.bytedeco.javacv.OpenCVFrameConverter;
import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.core.Point;
import org.opencv.core.Rect;
import org.opencv.core.Scalar;
import org.opencv.core.Size;
import org.opencv.imgproc.Imgproc;
import org.opencv.videoio.VideoCapture;
import org.opencv.videoio.Videoio;

import java.io.File;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

public class VideoProcessor {
    private static final Scalar KNOWN_COLOR = new Scalar(0, 200, 0);
    private static final Scalar UNKNOWN_COLOR = new Scalar(0, 0, 230);
    private static final Scalar TEXT_COLOR = new Scalar(255, 255, 255);
    // распознавание выполняется на каждом N-м кадре, на остальных рисуется последний результат
    private static final int RECOGNIZE_EVERY = 2;

    private record Result(Rect box, String label, Scalar color) {
    }

    private List<Result> lastResults = List.of();
    private long frameCounter = 0;

    private final ObjectProperty<Image> currentFrameProperty = new SimpleObjectProperty<>();

    private final FaceModel faceModel;
    private final FaceDetectionProcessor faceProcessor = new FaceDetectionProcessor();

    private File videoFile;
    private int cameraId = -1;

    // источники кадров: файл через FFmpeg (JavaCV), камера через OpenCV videoio (V4L2)
    private FFmpegFrameGrabber grabber;
    private VideoCapture camera;
    private final OpenCVFrameConverter.ToOrgOpenCvCoreMat converter = new OpenCVFrameConverter.ToOrgOpenCvCoreMat();

    private Thread worker;

    private PixelBuffer<ByteBuffer> pixelBuffer;
    private ByteBuffer byteBuffer;
    private Mat bgraMat;

    private final AtomicBoolean isRunning = new AtomicBoolean(false);
    private final AtomicBoolean isPaused = new AtomicBoolean(false);
    private final AtomicBoolean isRendering = new AtomicBoolean(false);
    private final AtomicBoolean isRecognitionEnabled = new AtomicBoolean(true);

    public VideoProcessor(FaceModel faceModel) {
        this.faceModel = faceModel;
        avutil.av_log_set_level(avutil.AV_LOG_ERROR);
    }

    public ReadOnlyObjectProperty<Image> currentFrameProperty() {
        return currentFrameProperty;
    }

    public void loadFile(File file) {
        stop();
        videoFile = file;
        cameraId = -1;
        System.out.println("Loaded file " + file.getAbsolutePath());
    }

    public void loadCamera(int id) {
        stop();
        videoFile = null;
        cameraId = id;
        System.out.println("Selected camera " + id);
    }

    public void clear() {
        stop();
        videoFile = null;
        cameraId = -1;
        Platform.runLater(() -> currentFrameProperty.set(null));
    }

    public boolean isPaused() {
        return isPaused.get();
    }

    public void play() {
        if ((videoFile == null || !videoFile.exists()) && cameraId < 0) return;

        // снять с паузы
        if (isRunning.get() && isPaused.get()) {
            isPaused.set(false);
            return;
        }

        // пусть играет
        if (isRunning.get() && worker != null && worker.isAlive()) return;

        isRunning.set(true);
        isPaused.set(false);
        isRendering.set(false);

        worker = new Thread(this::processLoop, "OpenCV-Video-Thread");
        worker.setDaemon(true);
        worker.start();
    }

    public void pause() {
        if (isRunning.get()) {
            isPaused.set(true);
        }
    }

    public void stop() {
        isRunning.set(false);
        isPaused.set(false);
        if (worker != null && worker.isAlive()) {
            try {
                worker.join(2000); // Ждем корректного завершения потока
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        pixelBuffer = null;
    }

    private boolean openSource() {
        try {
            if (videoFile != null) {
                grabber = new FFmpegFrameGrabber(videoFile);
                grabber.start();
            } else {
                camera = new VideoCapture(cameraId, Videoio.CAP_V4L2);
                if (!camera.isOpened()) {
                    System.out.println("Cannot open camera " + cameraId);
                    return false;
                }
            }
            return true;
        } catch (Exception e) {
            System.out.println("Cannot open video: " + e.getMessage());
            return false;
        }
    }

    private void closeSource() {
        try {
            if (grabber != null) grabber.close();
        } catch (Exception ignored) {
        }
        if (camera != null) camera.release();
        grabber = null;
        camera = null;
    }

    // чтение очередного кадра (BGR), видеофайл зацикливается
    private Mat readFrame(Mat cameraFrame) throws Exception {
        if (camera != null) {
            return camera.read(cameraFrame) && !cameraFrame.empty() ? cameraFrame : null;
        }
        Frame frame = grabber.grabImage();
        if (frame == null) { // Конец видеофайла
            grabber.setTimestamp(0);
            frame = grabber.grabImage();
        }
        return frame == null ? null : converter.convert(frame);
    }

    private double getFps() {
        if (grabber != null) return grabber.getFrameRate();
        return camera.get(Videoio.CAP_PROP_FPS);
    }

    private void processLoop() {
        if (!openSource()) {
            isRunning.set(false);
            closeSource();
            return;
        }

        // задержка между кадрами из FPS
        double fps = getFps();
        long frameDelayMs = (fps > 0) ? (long) (1000.0 / fps) : 33;

        Mat cameraFrame = new Mat();
        lastResults = List.of();
        frameCounter = 0;

        try {
            while (isRunning.get()) {
                // бесконечный сон потока на паузе
                if (isPaused.get()) {
                    Thread.sleep(50);
                    continue;
                }

                long startTime = System.currentTimeMillis();

                Mat rawFrame = readFrame(cameraFrame);
                if (rawFrame == null) break;

                if (pixelBuffer == null) {
                    initImageBuffers(rawFrame.cols(), rawFrame.rows());
                }

                if (isRecognitionEnabled.get()) {
                    if (frameCounter++ % RECOGNIZE_EVERY == 0) lastResults = recognizeFaces(rawFrame);
                    drawResults(rawFrame, lastResults);
                }

                // ожидание отрисовки
                while (isRendering.get() && isRunning.get()) {
                    Thread.onSpinWait();
                }

                // запись в буфер
                Imgproc.cvtColor(rawFrame, bgraMat, Imgproc.COLOR_BGR2BGRA);

                isRendering.set(true);
                PixelBuffer<ByteBuffer> pb = pixelBuffer;
                Platform.runLater(() -> {
                    try {
                        pb.updateBuffer(b -> null);
                    } finally {
                        isRendering.set(false);
                    }
                });

                // ожидание до синхронизации с FPS (для камеры не нужно - read() блокирующий)
                long elapsed = System.currentTimeMillis() - startTime;
                long sleepTime = frameDelayMs - elapsed;
                if (grabber != null && sleepTime > 0) {
                    Thread.sleep(sleepTime);
                }
            }
        } catch (InterruptedException ignored) {
        } catch (Exception e) {
            System.out.println("Video processing error: " + e.getMessage());
        } finally {
            isRunning.set(false);
            cameraFrame.release();
            closeSource();
        }
    }

    // обнаружение, извлечение признаков, сравнение с базой и принятие решения
    private List<Result> recognizeFaces(Mat frame) {
        List<Result> results = new ArrayList<>();
        for (DetectedFace face : faceProcessor.detect(frame)) {
            float[] feature = faceProcessor.extractFeature(frame, face);
            face.row().release();
            FaceModel.Match match = faceModel.findBestMatch(feature);

            String name = match.isKnown() ? match.profile().name() : "Unknown";
            double percent = Math.max(0, match.similarity()) * 100;
            String label = match.profile() == null ? name : String.format(Locale.US, "%s, %.0f%%", name, percent);
            results.add(new Result(face.box(), label, match.isKnown() ? KNOWN_COLOR : UNKNOWN_COLOR));
        }
        return results;
    }

    // рамка и подпись на плашке над рамкой
    private void drawResults(Mat frame, List<Result> results) {
        double fontScale = Math.max(0.5, frame.cols() / 1280.0);
        int thickness = Math.max(1, (int) Math.round(fontScale * 2));

        for (Result r : results) {
            Rect box = r.box();
            Imgproc.rectangle(frame, box, r.color(), thickness + 1);

            int[] baseline = new int[1];
            Size textSize = Imgproc.getTextSize(r.label(), Imgproc.FONT_HERSHEY_SIMPLEX, fontScale, thickness, baseline);
            int x = Math.max(0, box.x);
            int y = Math.max((int) textSize.height + 10, box.y);
            Imgproc.rectangle(frame, new Point(x, y - textSize.height - 10), new Point(x + textSize.width + 10, y),
                    r.color(), Imgproc.FILLED);
            Imgproc.putText(frame, r.label(), new Point(x + 5, y - 5), Imgproc.FONT_HERSHEY_SIMPLEX, fontScale,
                    TEXT_COLOR, thickness, Imgproc.LINE_AA);
        }
    }

    private void initImageBuffers(int width, int height) {
        PixelFormat<ByteBuffer> format = PixelFormat.getByteBgraPreInstance();
        byteBuffer = ByteBuffer.allocateDirect(width * height * 4);
        pixelBuffer = new PixelBuffer<>(width, height, byteBuffer, format);
        bgraMat = new Mat(height, width, CvType.CV_8UC4, byteBuffer);

        WritableImage image = new WritableImage(pixelBuffer);
        // Передаем ссылку на WritableImage в свойство один раз при старте видео
        Platform.runLater(() -> currentFrameProperty.set(image));
    }
}
