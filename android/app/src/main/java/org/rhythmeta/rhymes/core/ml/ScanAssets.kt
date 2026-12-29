package org.rhythmeta.rhymes.core.ml

import org.rhythmeta.rhymes.*

// Pinned to the Java bindings in app/build.gradle.kts. Offsets refer to raw
// DEFLATE streams in the published 1.32.0 AAR. Verify the expanded files.
internal val ortLibraries = mapOf(
    "arm64-v8a" to listOf(
        ScanAsset("libonnxruntime.so", "cdb41e8b7d0e3cb5e000c705e9904979c3b11de6e4614d2e4398e04ae8dcb1bb", 36307784, 367196, 13739663),
        ScanAsset("libonnxruntime4j_jni.so", "9fcb6da1a9f6e76949a3a4e5902010d67c3db359b6b3e319b7c3b92c5db2e86e", 122192, 14106946, 35850),
    ),
    "armeabi-v7a" to listOf(
        ScanAsset("libonnxruntime.so", "082422326f55cf41b97818a319175489cff44aadbc745d629ad30098079c8b55", 25791836, 14142879, 12461538),
        ScanAsset("libonnxruntime4j_jni.so", "62d0904ed2d3f8e3875542a71ead1018c3f82471ac3ae60eaf5d14162bde61f1", 89588, 26604506, 32013),
    ),
    "x86" to listOf(
        ScanAsset("libonnxruntime.so", "ace22f5a3294db59a74ef684444af208159dc154a3cb922c1ca8d25fb62709dd", 43328156, 26636594, 16133006),
        ScanAsset("libonnxruntime4j_jni.so", "14a6771f45228b0830d16361f481144e03ce086e625e5c1df3dbe57ea0f72c92", 102684, 42769681, 31837),
    ),
    "x86_64" to listOf(
        ScanAsset("libonnxruntime.so", "d2f52d67e8c27c999d13ada4f2edd9b7d8aab5e8cf0afe59c825f01b990ea767", 44970184, 42801596, 16496788),
        ScanAsset("libonnxruntime4j_jni.so", "24c31eeee2d8dc5abb470f032e53ea3c53fc2657dfc2fdfd5f5984a35ea61028", 109432, 59298468, 33628),
    ),
)

internal val sharedOcr = listOf(
    ScanAsset("ppocr-v6-small-rec.onnx", "5435fd747c9e0efe15a96d0b378d5bd157e9492ed8fd80edf08f30d02fa24634", 21159378),
)

internal val maiModels = listOf(
    ScanAsset("maimaidetector-v12n.onnx", "9049e7d3460af4990155322c674cffee4913c1e3479166992d102d563f4646d1", 10604077),
    ScanAsset("maimaidistinguish-v12n.onnx", "73db321205b3ea09ee357bfb0f81cc53f818126e7f549a9f21a948fededf627a", 6161089),
    ScanAsset("maimaid-v141n.onnx", "d208bb3d19ea7559d8e5f323cc2d84fe174f7fe63f08aad1aef88ee2f7749741", 10617535),
    ScanAsset("ppocr-v6-small-chars.json", "d0f188dc99b79444bb4f11747e76197ce43a54e332cf10c0cb6da32415361dae", 112367),
)

internal val chuniModels = listOf(
    ScanAsset("ScoreDetector.onnx", "44b8ae29c2e7afa3a0e1bf028f5e25980b7aa3ed58330398172f1f704470ce73", 10013436),
    ScanAsset("PaddleOCRv6SmallVocab.json", "9a6f23b8c76457890a5e95976d440c468211068fb06a0c224cf828e6a95d9eff", 131088),
    ScanAsset("SongDetector.onnx", "93740b266dd7850833bbdc91115bc4f348520fe217eec429e223f189a9b7f43f", 10009476),
)
