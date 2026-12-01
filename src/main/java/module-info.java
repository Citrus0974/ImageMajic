module edu.image.majic {
    requires javafx.controls;
    requires javafx.fxml;
    requires java.desktop;
    requires jdk.jshell;
    requires javafx.base;
    requires org.bytedeco.javacv;
    requires org.bytedeco.javacpp;
    requires org.bytedeco.opencv;
    requires org.bytedeco.openblas;
    requires org.bytedeco.ffmpeg;


    opens edu.image.majic to javafx.fxml;
    exports edu.image.majic;
    exports edu.image.majic.controller;
    opens edu.image.majic.controller to javafx.fxml;
    exports edu.image.majic.view;
    opens edu.image.majic.view to javafx.fxml;
}