package edu.image.majic.processor;

import javafx.application.Platform;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.scene.image.Image;
import javafx.scene.image.PixelBuffer;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;
import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.imgproc.Imgproc;
import org.opencv.video.Video;
import org.opencv.videoio.VideoCapture;
import org.opencv.videoio.Videoio;

import java.io.File;
import java.nio.ByteBuffer;
import java.util.concurrent.atomic.AtomicBoolean;

public class VideoProcessor {

    private final ObjectProperty<Image> currentFrameProperty = new SimpleObjectProperty<>();

    private final VideoCapture videoCapture = new VideoCapture();
    private File videoFile;
    private int cameraId;

    private Thread worker;


    private PixelBuffer<ByteBuffer> pixelBuffer;
    private ByteBuffer byteBuffer;
    private Mat bgraMat;

    private final AtomicBoolean isRunning = new AtomicBoolean(false);
    private final AtomicBoolean isPaused = new AtomicBoolean(false);
    private final AtomicBoolean isRendering = new AtomicBoolean(false);

    public VideoProcessor() {
    }

    public ReadOnlyObjectProperty<Image> currentFrameProperty() {
        return currentFrameProperty;
    }

    public void loadFile(File file) {
        if (isRunning.get()) stop();
        videoFile = file;
        cameraId = 0;
        this.pixelBuffer = null;
        if (videoCapture.isOpened()) videoCapture.release();
        videoCapture.open(file.getAbsolutePath());
        System.out.println("Loaded file " + file.getAbsolutePath());
    }

    public void loadCamera(int id) {
        if (isRunning.get()) stop();
        videoFile = null;
        cameraId = id;
        this.pixelBuffer = null;
        if (videoCapture.isOpened()) videoCapture.release();
        videoCapture.open(cameraId);
        System.out.println("Opened camera  " + id);
    }

    public void clear() {
        stop();
        videoFile = null;
        cameraId = 0;
    }

    public void play() {
        if (videoFile == null || !videoFile.exists()) return;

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
                worker.join(500); // Ждем корректного завершения потока
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        pixelBuffer = null;
        if (videoFile != null) {
            videoCapture.open(videoFile.getAbsolutePath());
        }
    }


    private void processLoop() {
        if (!videoCapture.isOpened()) {
            isRunning.set(false);
            return;
        }

        // задержка между кадрами из FPS
        double fps = videoCapture.get(Videoio.CAP_PROP_FPS);
        long frameDelayMs = (fps > 0) ? (long) (1000.0 / fps) : 33;

        Mat rawFrame = new Mat();
        Mat processedFrame = new Mat();


        boolean wasFlowEnabled = false;
        boolean wasBgSubtractorActive = false;

        while (isRunning.get()) {
            // бесконечный сон потока на паузе
            if (isPaused.get()) {
                try {
                    Thread.sleep(50);
                } catch (InterruptedException e) {
                    break;
                }
                continue;
            }

            long startTime = System.currentTimeMillis();

            // Конец видеофайла
            if (!videoCapture.read(rawFrame) || rawFrame.empty()) {
                videoCapture.open(videoFile.getAbsolutePath()); // перезапуск видеофайл
                videoCapture.read(rawFrame);
            }

            if (pixelBuffer == null) {
                initImageBuffers(rawFrame.cols(), rawFrame.rows());
            }

            Mat frameToOutput = new Mat();
            rawFrame.copyTo(frameToOutput);

            // ожидание отрисовки
            while (isRendering.get() && isRunning.get()) {
                Thread.onSpinWait();
            }

            // запись в буфер
            Imgproc.cvtColor(frameToOutput, bgraMat, Imgproc.COLOR_BGR2BGRA);

            isRendering.set(true);
            Platform.runLater(() -> {
                try {
                    pixelBuffer.updateBuffer(pb -> null);
                } finally {
                    isRendering.set(false);
                }
            });

            // ожидание до синхронизации с FPS
            long elapsed = System.currentTimeMillis() - startTime;
            long sleepTime = frameDelayMs - elapsed;
            if (sleepTime > 0) {
                try {
                    Thread.sleep(sleepTime);
                } catch (InterruptedException e) {
                    break;
                }
            }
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
