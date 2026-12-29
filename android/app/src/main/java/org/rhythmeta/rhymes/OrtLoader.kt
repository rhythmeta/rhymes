package org.rhythmeta.rhymes

import java.io.File
import org.rhythmeta.rhymes.core.ml.ScanFiles

object OrtLoader {
    private lateinit var directory: File

    @Synchronized
    internal fun prepare(files: ScanFiles) {
        directory = files.file("libonnxruntime.so").parentFile!!
        loadLibrary("onnxruntime")
        loadLibrary("onnxruntime4j_jni")
    }

    @JvmStatic fun loadLibrary(name: String) {
        require(name == "onnxruntime" || name == "onnxruntime4j_jni")
        System.load(directory.resolve(System.mapLibraryName(name)).absolutePath)
    }
}
