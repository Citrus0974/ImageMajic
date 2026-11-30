package edu.image.majic.processor;

import javafx.application.Platform;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.scene.image.Image;
import javafx.scene.image.PixelBuffer;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;
import org.opencv.core.*;
import org.opencv.imgcodecs.Imgcodecs;
import org.opencv.imgproc.Imgproc;
import org.opencv.video.BackgroundSubtractor;
import org.opencv.video.BackgroundSubtractorMOG2;
import org.opencv.video.Video;
import org.opencv.videoio.VideoCapture;
import org.opencv.videoio.Videoio;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

public class VideoBackgroundProcessor {
    private File videoFile;
    private final VideoCapture videoCapture = new VideoCapture();
    private Thread worker;

    private final ObjectProperty<Image> currentFrameProperty = new SimpleObjectProperty<>();

    private final AtomicBoolean isRunning = new AtomicBoolean(false);
    private final AtomicBoolean isPaused = new AtomicBoolean(false);
    private final AtomicBoolean isDrawOpticalFlowEnabled = new AtomicBoolean(false);
    private final AtomicBoolean isReplaceBackgroundEnabled = new AtomicBoolean(false);
    private final AtomicBoolean isRendering = new AtomicBoolean(false);

    private final AtomicBoolean isBlurEnabled = new AtomicBoolean(false);
    private final AtomicInteger blurStrength = new AtomicInteger(2);

    private PixelBuffer<ByteBuffer> pixelBuffer;
    private ByteBuffer byteBuffer;
    private Mat bgraMat;
    private volatile Mat background;
    private Mat scaledBackground;
    private volatile boolean backgroundDirty = false;

    public VideoBackgroundProcessor() {
    }

    public ReadOnlyObjectProperty<Image> currentFrameProperty() {
        return currentFrameProperty;
    }

    public void clear() {
        stop();
        if (videoCapture.isOpened()) {
            videoCapture.release();
        }
        isRunning.set(false);
        isPaused.set(false);
        isRendering.set(false);

        byteBuffer = null;
        if (bgraMat!=null && !bgraMat.empty()) {
            bgraMat.release();
        }
        bgraMat = null;
        if (background!=null && !background.empty()) {
            background.release();
        }
        background = null;
    }

    public void loadFile(File file) {
        if (isRunning.get()) stop();
        videoFile = file;
        this.pixelBuffer = null;
        if (videoCapture.isOpened()) videoCapture.release();
        videoCapture.open(file.getAbsolutePath());
//        System.out.println(Core.getBuildInformation());
        System.out.println("Loaded file " + file.getAbsolutePath());
    }

    public void loadBackground(File file) {
        if (isRunning.get()) stop();
        try {
            byte[] imageBytes = Files.readAllBytes(file.toPath());
            MatOfByte matOfByte = new MatOfByte(imageBytes);
            background = Imgcodecs.imdecode(matOfByte, Imgcodecs.IMREAD_COLOR);
            System.out.println("Loaded file " + file.getAbsolutePath());
            backgroundDirty = true;
        } catch (IOException e) {
            System.out.println("Error reading file " + file.toPath());
        }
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

        Mat prevGray = new Mat(); // Предыдущий кадр
        Mat currGray = new Mat(); // Текущий кадр
        Mat flow = new Mat();     // Матрица векторов смещения (для Farneback)

        BackgroundSubtractorMOG2 bgSubtractor = Video.createBackgroundSubtractorMOG2(700, 35, false);
//        BackgroundSubtractorKNN bgSubtractor = Video.createBackgroundSubtractorKNN(700, 600, false);
        Mat fgMask = new Mat();   // Маска объектов без фона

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
                // сброс видео на начало и сброс всего осотального
                prevGray.release();
                prevGray = new Mat();
                bgSubtractor = Video.createBackgroundSubtractorMOG2(700, 35, false);
//                bgSubtractor = Video.createBackgroundSubtractorKNN(700, 600, false);
            }

            if (pixelBuffer == null) {
                initImageBuffers(rawFrame.cols(), rawFrame.rows());
            }

// --- БЛОК ЭФФЕКТОВ ---
            boolean flowOn = isDrawOpticalFlowEnabled.get();
            boolean bgOn = isReplaceBackgroundEnabled.get();
            boolean blurOn = isBlurEnabled.get();

            // копия кадра
            Mat frameToOutput;
            if (flowOn || bgOn || blurOn) {
                rawFrame.copyTo(processedFrame);
                frameToOutput = processedFrame;


                if (bgOn || blurOn) {
                    //1 если эффект только что включен, заново создать модель выделения объекта
                    if (!wasBgSubtractorActive) {
                        bgSubtractor = Video.createBackgroundSubtractorMOG2(700, 35, false);
//                        bgSubtractor = Video.createBackgroundSubtractorKNN(700, 600, false);
                    }
                    computeForegroundMask(rawFrame, bgSubtractor, fgMask);
                }
                //2 - РАЗМЫТИЕ
                if (blurOn) {
                    applyBlur(rawFrame, processedFrame, fgMask, blurStrength.get());
                }
                //3 - УБРАТЬ ФОН
                if (bgOn) {
                    applyBackgroundReplacementWithReadyMask(processedFrame, fgMask);
                }

                // 4. Визуализация оптического потока
                if (flowOn) {
                    Imgproc.cvtColor(rawFrame, currGray, Imgproc.COLOR_BGR2GRAY);
                    // только если есть валидный предыдущий кадр
                    if (!prevGray.empty() && wasFlowEnabled) {
                        applyOpticalDenseFlowFarneback(prevGray, currGray, processedFrame, flow);
//                        applySparseOpticalFlowLK(prevGray, currGray, processedFrame, flow);
                    }
                    currGray.copyTo(prevGray); // сохранение кадра в предыдущий
                } else if (!prevGray.empty()) {
                    prevGray.release();
                    prevGray = new Mat();
                }
            } else {
                frameToOutput = rawFrame;
                if (!prevGray.empty()) {
                    prevGray.release();
                    prevGray = new Mat();
                }
            }

            wasFlowEnabled = flowOn;
            wasBgSubtractorActive = (bgOn || blurOn);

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

        // Очистка
        prevGray.release();
        currGray.release();
        flow.release();
        fgMask.release();
        if (scaledBackground != null) scaledBackground.release();
        rawFrame.release();
        processedFrame.release();
        if (bgraMat != null) bgraMat.release();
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

    //old
    private void applyBackgroundReplacement(Mat src, Mat dst, BackgroundSubtractor subtractor, Mat mask) {
        // 1. Получаем маску переднего плана (255 - объект, 0 - фон)
        subtractor.apply(src, mask);
//        subtractor.apply(src, mask, 0.001);

        // Небольшая морфологическая очистка маски от мелкого шума
        Mat kernel = Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, new Size(5, 5));
        Imgproc.morphologyEx(mask, mask, Imgproc.MORPH_OPEN, kernel);
        Imgproc.morphologyEx(mask, mask, Imgproc.MORPH_CLOSE, kernel);
        kernel.release();

        // 2. Подготавливаем фон (черный или масштабированное изображение)
        Mat bg = background;
        if (bg != null && !bg.empty()) {
            if (scaledBackground == null || backgroundDirty ||
                    scaledBackground.cols() != src.cols() || scaledBackground.rows() != src.rows()) {
                if (scaledBackground == null) scaledBackground = new Mat();
                Imgproc.resize(bg, scaledBackground, src.size());
                backgroundDirty = false;
            }
            // Копируем новый фон в выходной кадр
            scaledBackground.copyTo(dst);
        } else {
            // Если фон не загружен — заливаем черным цветом (проще и быстрее, чем альфа-канал)
            dst.setTo(new Scalar(0, 0, 0));
        }

        // 3. Копируем только движущиеся объекты (по маске) поверх нового фона
        src.copyTo(dst, mask);
    }

    private void applyBackgroundReplacementWithReadyMask(Mat frameWithObjects, Mat readyMask) {
        Mat tempForeground = new Mat();
        frameWithObjects.copyTo(tempForeground); // копия кадра

        Mat bg = background;
        if (bg != null && !bg.empty()) {
            if (scaledBackground == null || backgroundDirty ||
                    scaledBackground.cols() != frameWithObjects.cols() || scaledBackground.rows() != frameWithObjects.rows()) {
                if (scaledBackground == null) scaledBackground = new Mat();
                Imgproc.resize(bg, scaledBackground, frameWithObjects.size());
                backgroundDirty = false;
            }
            scaledBackground.copyTo(frameWithObjects);
        } else {
            frameWithObjects.setTo(new Scalar(0, 0, 0));
        }

        // объекты поверх нового фона
        tempForeground.copyTo(frameWithObjects, readyMask);
        tempForeground.release();
    }


    private void applyOpticalDenseFlowFarneback(Mat prevGray, Mat currGray, Mat dst, Mat flow) {
        // Расчет плотного оптического потока (метод Гуннара Фарнебака)
        Video.calcOpticalFlowFarneback(
                prevGray, currGray, flow,
                0.5,  // pyr_scale
                3,    // pyramid levels
                15,   // averaging window size
                3,    // iterations on each pyramid level
                5,    // size of the pixel neighborhood used to find polynomial expansion in each pixel
                1.1,  // sigma - standard deviation of the Gaussian that is used to smooth derivatives used as a basis for the polynomial expansion
                0     // flags
        );

        int step = 16; // Шаг сетки
        Scalar lineColor = new Scalar(0, 255, 0); // зелёный

        for (int y = 0; y < dst.rows(); y += step) {
            for (int x = 0; x < dst.cols(); x += step) {
                double[] vec = flow.get(y, x);
                if (vec == null) continue;

                double dx = vec[0];
                double dy = vec[1];

                // отсечение шумов (при смещении меньше 1.5 пикселя)
                if (dx * dx + dy * dy > 2.25) {
                    Point p1 = new Point(x, y);
                    Point p2 = new Point(x + dx, y + dy);
                    Imgproc.line(dst, p1, p2, lineColor, 1, Imgproc.LINE_AA);
                    Imgproc.circle(dst, p2, 1, new Scalar(0, 0, 255), -1);
                }
            }
        }
    }

    private void applySparseOpticalFlowLK(Mat prevGray, Mat currGray, Mat dst, Mat flow) {
        // 1. стартовые точки
//        MatOfPoint2f prevPts = getGridPoints(prevGray.cols(), prevGray.rows(), 16);
        MatOfPoint2f prevPts = getCornerPointsTomasi(prevGray);

        if (prevPts.empty()) return;

        MatOfPoint2f nextPts = new MatOfPoint2f();
        MatOfByte status = new MatOfByte();
        MatOfFloat err = new MatOfFloat();

        // 2. разреженный оптический поток методом Лукаса-Канаде
        Video.calcOpticalFlowPyrLK(
                prevGray,
                currGray,
                prevPts,
                nextPts,
                status,
                err,
                new Size(21, 21), // Размер окна поиска
                3                 // Количество уровней пирамиды
        );

        // 3. выгрузка координат точек
        Point[] p0 = prevPts.toArray();
        Point[] p1 = nextPts.toArray();
        byte[] st = status.toArray();

        Scalar lineColor = new Scalar(0, 255, 0);
        Scalar dotColor = new Scalar(0, 0, 255);

        for (int i = 0; i < st.length; i++) {
            // Отрисовка отслеженных точек (status == 1)
            if (st[i] == 1) {
                double dx = p1[i].x - p0[i].x;
                double dy = p1[i].y - p0[i].y;

                // отсечение шумов (при смещении меньше 1.5 пикселя)
                if (dx * dx + dy * dy > 2.25) {
                    Point endPoint = new Point(p0[i].x + dx, p0[i].y + dy);
                    Imgproc.line(dst, p0[i], endPoint, lineColor, 1, Imgproc.LINE_AA);
                    Imgproc.circle(dst, endPoint, 2, dotColor, -1);
                }
            }
        }
        nextPts.release();
        status.release();
        err.release();
    }

    private static MatOfPoint2f getCornerPointsTomasi(Mat prevGray) {
        MatOfPoint corners = new MatOfPoint();
        Imgproc.goodFeaturesToTrack(
                prevGray,
                corners,
                300,   // Максимум 300 самых заметных точек на кадре
                0.01,  // Минимальное качество угла
                10.0   // Минимальное расстояние между точками в пикселях
        );
        MatOfPoint2f prevPts = new MatOfPoint2f(corners.toArray());
        corners.release();
        return prevPts;
    }

    private MatOfPoint2f getGridPoints(int width, int height, int step) {

        List<Point> points = new ArrayList<>();
        for (int y = step; y < height; y += step) {
            for (int x = step; x < width; x += step) {
                points.add(new Point(x, y));
            }
        }
        MatOfPoint2f mat = new MatOfPoint2f();
        mat.fromList(points);
        return mat;
    }

    // получение и очистка маски объекта
    private void computeForegroundMask(Mat src, BackgroundSubtractor subtractor, Mat mask) {
        subtractor.apply(src, mask);

        // чистка морфологией
        Mat kernel = Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, new Size(5, 5));
        Imgproc.morphologyEx(mask, mask, Imgproc.MORPH_OPEN, kernel);
        Imgproc.morphologyEx(mask, mask, Imgproc.MORPH_CLOSE, kernel);
        kernel.release();
    }

    // размытие по маске
    private void applyBlur(Mat src, Mat dst, Mat mask, int strength) {
        if (strength <= 0) return;

        // нечетный размер для размытия
        int ksize = strength * 2 + 1;

        // размытие копии кадра
        Mat blurred = new Mat();
        Imgproc.GaussianBlur(src, blurred, new Size(ksize, ksize), 0);

        //копирование по маске
        blurred.copyTo(dst, mask);
        blurred.release();
    }


    public void setIsDrawOpticalFlowEnabled(boolean enabled) {
        this.isDrawOpticalFlowEnabled.set(enabled);
    }

    public void setIsReplaceBackgroundEnabled(boolean enabled) {
        this.isReplaceBackgroundEnabled.set(enabled);
    }

    public void setBlurEnabled(boolean enabled) {
        this.isBlurEnabled.set(enabled);
    }

    public void setBlurStrength(int strength) {
        this.blurStrength.set(Math.max(0, strength));
    }
}
