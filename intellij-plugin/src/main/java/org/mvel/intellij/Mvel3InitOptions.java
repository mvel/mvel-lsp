package org.mvel.intellij;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.util.List;

public final class Mvel3InitOptions {

    private Mvel3InitOptions() {}

    public static JsonObject build(String javaHome, boolean projectDetect,
                                   List<String> classPath,
                                   List<String> sourcePath) {
        JsonObject java = new JsonObject();
        java.addProperty("home", javaHome);

        JsonObject project = new JsonObject();
        project.addProperty("detect", projectDetect);
        project.add("classPath", toArray(classPath));
        project.add("sourcePath", toArray(sourcePath));

        JsonObject mvel3 = new JsonObject();
        mvel3.add("java", java);
        mvel3.add("project", project);

        JsonObject root = new JsonObject();
        root.add("mvel3", mvel3);
        return root;
    }

    private static JsonArray toArray(List<String> items) {
        JsonArray array = new JsonArray();
        items.forEach(array::add);
        return array;
    }
}
