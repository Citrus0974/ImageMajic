package edu.image.majic;

import edu.image.majic.view.ImageMajicApplication;
import javafx.application.Application;
import org.bytedeco.ffmpeg.global.avutil;
import org.bytedeco.javacpp.Loader;
import org.bytedeco.opencv.global.opencv_core;
import org.opencv.core.Core;

public class Launcher {
    public static void main(String[] args) {
//        OpenCV.loadLocally();
//        Loader.load(opencv_core.class);
//        Loader.load(avutil.class);
//        System.out.println("Initialized OpenCV version " + Core.getVersionString());
        Application.launch(ImageMajicApplication.class, args);
    }
}
