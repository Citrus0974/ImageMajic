package edu.image.majic.model;

import org.opencv.core.Mat;
import org.opencv.core.MatOfKeyPoint;

public record ImageWithFeatures(String name,
                                MatOfKeyPoint keypoints,
                                Mat descriptors,
                                Mat image) {

    public ImageWithFeatures(String name,
                             MatOfKeyPoint keypoints,
                             Mat descriptors,
                             Mat image) {
        this.descriptors = descriptors;
        this.keypoints = keypoints;
        this.image = image;
        this.name = name;

    }

    public ImageWithFeatures(
            MatOfKeyPoint keypoints,
            Mat descriptors,
            Mat image) {
        this(null, keypoints, descriptors, image);


    }
}
