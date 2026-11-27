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
import org.opencv.highgui.HighGui;
import org.opencv.imgproc.Imgproc;
import org.opencv.videoio.VideoCapture;
import org.opencv.videoio.Videoio;

import java.io.File;
import java.nio.ByteBuffer;
import java.util.concurrent.atomic.AtomicBoolean;

public class VideoBackgroundProcessor {
    private File videoFile;
    private VideoCapture videoCapture;
    private Thread worker;

    private final ObjectProperty<Image> currentFrameProperty = new SimpleObjectProperty<>();

    private final AtomicBoolean isRunning = new AtomicBoolean(false);
    private final AtomicBoolean isPaused = new AtomicBoolean(false);
    private final AtomicBoolean isEffectEnabled = new AtomicBoolean(false);
    private final AtomicBoolean isRendering = new AtomicBoolean(false);

    private PixelBuffer<ByteBuffer> pixelBuffer;
    private ByteBuffer byteBuffer;
    private Mat bgraMat;

    public VideoBackgroundProcessor() {
    }

    public ReadOnlyObjectProperty<Image> currentFrameProperty() {
        return currentFrameProperty;
    }

    public void loadFile(File file) {
        if (isRunning.get()) stop();
        videoFile = file;
        this.pixelBuffer = null;
        if (videoCapture != null) videoCapture.release();
        videoCapture = new VideoCapture(file.getAbsolutePath());
    }

    public void play() {
        if (videoFile == null || !videoFile.exists()) return;

        // Если видео на паузе — просто снимаем с паузы
        if (isRunning.get() && isPaused.get()) {
            isPaused.set(false);
            return;
        }

        // Если уже играет — ничего не делаем
        if (isRunning.get()) return;

        isRunning.set(true);
        isPaused.set(false);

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
        videoCapture.open(videoFile.getAbsolutePath());
    }


    private void processLoop() {
        if (!videoCapture.isOpened()) {
            isRunning.set(false);
            return;
        }

        // Вычисляем задержку между кадрами согласно FPS видеофайла
        double fps = videoCapture.get(Videoio.CAP_PROP_FPS);
        long frameDelayMs = (fps > 0) ? (long) (1000.0 / fps) : 33;

        Mat rawFrame = new Mat();
        Mat processedFrame = new Mat();

        while (isRunning.get()) {
            // Обработка паузы без закрытия файла и потери позиции БЕСКОНЕЧНЫМ СНОМ ПОТОКА
            if (isPaused.get()) {
                try {
                    Thread.sleep(50);
                } catch (InterruptedException e) {
                    break;
                }
                continue;
            }

            long startTime = System.currentTimeMillis();

            if (!videoCapture.read(rawFrame) || rawFrame.empty()) {
                // Конец видеофайла
                videoCapture.open(videoFile.getAbsolutePath()); // перезапуск видеофайл
                videoCapture.read(rawFrame);
            }

            if (pixelBuffer == null) {
                initZeroCopyBuffer(rawFrame.cols(), rawFrame.rows());
            }

            // Применяем эффект только если включен соответствующий флаг
            Mat frameToOutput;
//            if (isEffectEnabled.get()) {
//                applyEffect(rawFrame, processedFrame);
//                frameToOutput = processedFrame;
//            } else {
                frameToOutput = rawFrame;
//            }

            // Ждем завершения отрисовки предыдущего кадра в JavaFX
            while (isRendering.get() && isRunning.get()) {
                Thread.onSpinWait();
            }

            // Пишем кадр напрямую в общую память (без создания новых объектов)
            Imgproc.cvtColor(frameToOutput, bgraMat, Imgproc.COLOR_BGR2BGRA);

            isRendering.set(true);
            Platform.runLater(() -> {
                try {
                    pixelBuffer.updateBuffer(pb -> null);
                } finally {
                    isRendering.set(false);
                }
            });

            // Выдерживаем оригинальный темп воспроизведения файла (синхронизация FPS)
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

        // Очистка нативной памяти
        rawFrame.release();
        processedFrame.release();
        if (bgraMat != null) bgraMat.release();
    }

    private void initZeroCopyBuffer(int width, int height) {
        PixelFormat<ByteBuffer> format = PixelFormat.getByteBgraPreInstance();
        byteBuffer = ByteBuffer.allocateDirect(width * height * 4);
        pixelBuffer = new PixelBuffer<>(width, height, byteBuffer, format);
        bgraMat = new Mat(height, width, CvType.CV_8UC4, byteBuffer);

        WritableImage image = new WritableImage(pixelBuffer);
        // Передаем ссылку на WritableImage в свойство один раз при старте видео
        Platform.runLater(() -> currentFrameProperty.set(image));
    }

}
