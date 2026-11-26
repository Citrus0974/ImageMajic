package edu.image.majic.util;

import javafx.scene.image.Image;
import org.opencv.core.Mat;
import org.opencv.core.MatOfByte;
import org.opencv.imgcodecs.Imgcodecs;

import java.io.ByteArrayInputStream;
import java.util.HashMap;

public class ImageUtils {
    public static Image matToJavaFXImage(Mat mat) {
        if (mat == null || mat.empty()) return null;
        MatOfByte buffer = new MatOfByte();
        Imgcodecs.imencode(".png", mat, buffer);
        return new Image(new ByteArrayInputStream(buffer.toArray()));
    }
    public static HashMap<String, String> addImageParamsToMetadata( HashMap<String, String> metadata, Mat image){
        metadata.put("Width", image.width() + " px");
        metadata.put("Height", image.height() + " px");
        int depthConstant = image.depth();
        switch (depthConstant) {
            case 0, 1 -> metadata.put("Color depth",  "8 bit per channel");
            case 2, 3 -> metadata.put("Color depth", "16 bit per channel");
            case 4 -> metadata.put("Color depth", "32 bit per channel");
            case 5 -> metadata.put("Color depth", "32-bit float per channel");
            case 6 -> metadata.put("Color depth", "64-bit float per channel");
        }
        return metadata;
    }

}
